/*
 * 
 * This is Jemula.
 *
 *    Copyright (c) 2019 Stefan Mangold
 *    All rights reserved. Urheberrechtlich geschuetzt.
 *    
 *    Redistribution and use in source and binary forms, with or without modification,
 *    are permitted provided that the following conditions are met:
 *    
 *      Redistributions of source code must retain the above copyright notice,
 *      this list of conditions and the following disclaimer. 
 *    
 *      Redistributions in binary form must reproduce the above copyright notice,
 *      this list of conditions and the following disclaimer in the documentation and/or
 *      other materials provided with the distribution. 
 *    
 *      Neither the name of any affiliation of Stefan Mangold nor the names of its contributors
 *      may be used to endorse or promote products derived from this software without
 *      specific prior written permission. 
 *    
 *    THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY
 *    EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES
 *    OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED.
 *    IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT,
 *    INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING,
 *    BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA,
 *    OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
 *    WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 *    ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY
 *    OF SUCH DAMAGE.
 *    
 */

package layer2_80211Mac;

import gui.JE802TimelineSink;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;
import kernel.JEEvent;
import kernel.JEEventHandler;
import kernel.JEEventScheduler;
import kernel.JETime;
import kernel.JETimer;
import layer1_802Phy.JE802PhyMode;
import layer2_80211Mac.JE802_11Mpdu.JE80211MpduType;
import layer3_network.JE802IPPacket;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * The CSMA/CA backoff state machine for one (station, access-category) pair:
 * generates RTS/CTS/DATA/ACK frames, tracks retry counts and the contention
 * window, and drives the NAV/backoff/interframe-space timers that decide
 * when this station is allowed to transmit.
 *
 * <p>This is the largest and most tightly-coupled class in the codebase:
 * almost every method reads and writes the same handful of fields
 * ({@link #theMpduData}, {@link #theMpduRts}, {@link #theMpduCtrl},
 * {@link #theTxState}, {@link #theCW}, the retry counters, and the three
 * timers) because they together represent one coherent state machine, not
 * several independent concerns. Splitting this into separate collaborator
 * classes was considered and deliberately deferred - see
 * {@code _project/notes/inventory.md} and {@code _project/PLAN.md} (Phase 2,
 * Module 2) in the modernization repo: doing so honestly would mean passing
 * most of this state across new class boundaries anyway, and with no unit
 * test coverage of this class's individual branches (only whole-simulation
 * golden-master output), a wrong-but-plausible move during such a refactor
 * could ship silently broken. Real decomposition is gated on adding
 * characterization tests for the retry and hidden-station branches first.
 */
public final class JE802_11BackoffEntity extends JEEventHandler {

	private final JE802_11Mac theMac;

	private final JE802_11Vch theVch;

	private final JE802TimelineSink theUniqueGui;

	private boolean isShutDown;
	
	private int theCW;

	private int theAC;

	private int dot11EDCACWmin;

	private int dot11EDCACWmax;

	private double dot11EDCAPF;

	private int dot11EDCAAIFSN;

	/**
	 * How long a frame may wait in this access category's transmit queue
	 * before it is discarded instead of sent - 802.11e's
	 * {@code dot11EDCAMSDULifetime}, 1000 ms in every scenario here.
	 *
	 * <p>Enforced by {@link #discardExpiredFrames} via
	 * {@link JE802_11TransmitQueue#removeExpired}. <b>It was parsed and read
	 * by nothing until 2026-09-16</b>, so frames waited indefinitely;
	 * instrumenting the queue put the worst wait at 1260 ms in
	 * {@code WNMC_Moving_Stations}, and that scenario's longest reported delay
	 * fell from 1134.9 ms to 990.1 ms once the limit was applied.
	 *
	 * <p>What it costs is worth knowing before reading the results: 16,601
	 * frames expire across that run and exactly <em>one</em> fewer packet is
	 * delivered. In a saturated queue, discarding a stale frame frees a slot a
	 * fresh one immediately takes, so the lifetime changes <em>which</em>
	 * frames are dropped rather than how many get through. It bounds latency;
	 * it does not buy throughput.
	 *
	 * <p>Note the field name carries a typo from upstream - {@code MMSDU},
	 * two Ms - which the getter and setter repeat. Left alone: renaming it
	 * would change the public accessor names for no behavioural gain, and the
	 * XML attribute a scenario author writes is spelled correctly.
	 */
	private JETime dot11EDCAMMSDULifeTime;

	/** Burst limit in microseconds; zero means one exchange per contention win. */
	private int dot11EDCATXOPLimit;
	private JETime txopEnd;
	private JETime txopStart;
	private int timelineTxop = -1;
	private boolean txopContinuation;

	private int theShortRetryCnt;

	private int theLongRetryCnt;

	/** See {@link JE802_11BackoffStatistics} - this entity's own counters. */
	private final JE802_11BackoffStatistics stats = new JE802_11BackoffStatistics();




	public long getTheTxCnt() {
		return stats.getTransmitted();
	}

	public long getTheTxByteCnt() {
		return stats.getTransmittedBytes();
	}

	public long getTheAckCnt() {
		return stats.getAcknowledged();
	}



	// java.util.List, not the legacy synchronized Vector this used to be:
	// the simulation is single-threaded, so every add/remove/size on the
	// per-station transmit queue was taking a lock for nothing. Only
	// List methods (add/clear/isEmpty/remove/size) are used, so the
	// swap is semantically identical.
	/** See {@link JE802_11TransmitQueue} - frames waiting to be sent. */
	private JE802_11TransmitQueue theQueue;


	private JE802_11TimerNav theNavTimer;

	private JETimer theTxTimeoutTimer;

	private JETimer theInterFrameSpaceTimer;

	private JE802_11TimerBackoff theBackoffTimer;

	private JE802_11Mpdu theMpduRx;

	private JE802_11Mpdu theMpduData;

	private JE802_11Mpdu theMpduRts;

	private JE802_11Mpdu theMpduCtrl;

	private JETime theSlotTime;

	private JETime theSIFS;

	private JETime theAIFS;

	private HashSet<Integer> theMacAddresses;


	int debugCount = 0;

	private enum txState {
		idle, txRts, txAck, txCts, txData
	}

	private txState theTxState;

	private boolean update_was_scheduled;

	public JE802_11BackoffEntity(JEEventScheduler aScheduler,
			Random aGenerator, JE802TimelineSink aGui, Node aTopLevelNode,
			JE802_11Mac aMac, JE802_11Vch aVch) throws XPathExpressionException {

		super(aScheduler, aGenerator);
		theUniqueGui = aGui;
		theMac = aMac;
		theVch = aVch;

		theMacAddresses = new HashSet<>();
		theMacAddresses.add(aMac.getMacAddress());

		if(parseConfiguration(aTopLevelNode)){
			theSIFS = theMac.getPhy().getSIFS();
			theSlotTime = theMac.getPhy().getSlotTime();
			theAIFS = arbitrationInterFrameSpace();

			theCW = dot11EDCACWmin;			// contention window

			theShortRetryCnt = 0;
			theLongRetryCnt = 0;

			createTimers(aGui);

			update_was_scheduled = false;

			theTxState = txState.idle;
			updateBackoffTimer();

			theMpduRx = null;
			theMpduData = null;
			theMpduRts = null;
			theMpduCtrl = null;

		} else {
			warning("Station " + theMac.getMacAddress() + " messed up xml, dude.");
		}
	}

	private boolean parseConfiguration(Node aTopLevelNode) throws XPathExpressionException {
		Element backoffElem = (Element) aTopLevelNode;
		if (backoffElem.getNodeName().equals("JE802BackoffEntity")) {
			theAC = Integer.valueOf(backoffElem.getAttribute("AC"));
			theQueue = new JE802_11TransmitQueue(
					Integer.valueOf(backoffElem.getAttribute("queuesize")));

			XPath xpath = XPathFactory.newInstance().newXPath();
			Element mibElem = (Element) xpath.evaluate("MIB802.11e",
					backoffElem, XPathConstants.NODE);
			if (mibElem != null) {
				dot11EDCACWmin = Integer.valueOf(mibElem.getAttribute("dot11EDCACWmin"));
				dot11EDCACWmax = Integer.valueOf(mibElem.getAttribute("dot11EDCACWmax"));
				dot11EDCAPF = Double.valueOf(mibElem.getAttribute("dot11EDCAPF"));
				dot11EDCAAIFSN = Integer.valueOf(mibElem.getAttribute("dot11EDCAAIFSN"));
				dot11EDCAMMSDULifeTime = new JETime(Double.valueOf(mibElem.getAttribute("dot11EDCAMSDULifetime")));
				String limit = mibElem.getAttribute("dot11EDCATXOPLimit");
				dot11EDCATXOPLimit = limit.isEmpty() ? defaultTxopLimit(theAC) : Integer.parseInt(limit);
				String txopProblem = txopProblem(dot11EDCATXOPLimit);
				if (txopProblem != null) {
					error("Station " + theMac.getMacAddress() + ": " + txopProblem);
				}
			} else {
				error("Station " + theMac.getMacAddress() + " no MIB parameters found.");
			}
			return true;
		}
		return false;
	}

	private void createTimers(JE802TimelineSink aGui){
		theNavTimer = new JE802_11TimerNav(theUniqueEventScheduler, theUniqueRandomGenerator, aGui, "nav_expired_ind", getHandlerId());
		theTxTimeoutTimer = new JETimer(theUniqueEventScheduler, theUniqueRandomGenerator, "tx_timeout_ind", getHandlerId());
		theInterFrameSpaceTimer = new JETimer(theUniqueEventScheduler, theUniqueRandomGenerator, "interframespace_expired_ind", getHandlerId());
		theBackoffTimer = new JE802_11TimerBackoff(
				theUniqueEventScheduler, theUniqueRandomGenerator, theUniqueGui, theMac.getMacAddress(), theAC,
				"backoff_expired_ind", getHandlerId(), theSlotTime, this);
	}

	@Override
	public void event_handler(JEEvent anEvent) {
		String anEventName = anEvent.getName();
		theLastRxEvent = anEvent;

		if (isLoggable(30)) {
			message("Station " + theMac.getMacAddress() + " on Channel " +
					theMac.getPhy().getCurrentChannelId() + " AC " +
					theAC + " received event '" + anEventName + "'", 30);
		}

		if (anEventName.contains("update_backoff_timer_req")) {
			update_was_scheduled = false; // we received the scheduled update, now reset the status
			updateBackoffTimer();
		} else if (anEventName.equals("MSDUDeliv_req")) {
			event_MSDUDeliv_req(anEvent);
		} else if (anEventName.equals("MPDUDeliv_req")) {
			event_MPDUDeliv_req(anEvent);
		} else if (anEventName.equals("backoff_expired_ind")) {
			event_backoff_expired_ind(anEvent);
		} else if (anEventName.equals("interframespace_expired_ind")) {
			event_InterframeSpace_expired_ind(anEvent);
		} else if (anEventName.equals("nav_expired_ind")) {
			event_nav_expired_ind(anEvent);
		} else if (anEventName.equals("tx_timeout_ind")) {
			event_tx_timeout_ind(anEvent);
		} else if (anEventName.equals("PHY_RxEnd_ind")) {
			event_PHY_RxEnd_ind(anEvent);
		} else if (anEventName.equals("PHY_SyncStart_ind")) {
			event_PHY_SyncStart_ind(anEvent);
		} else if (anEventName.equals("MPDUReceive_ind")) {
			event_MPDUReceive_ind(anEvent);
		} else if (anEventName.equals("virtual_collision_ind")) {
			event_virtual_collision_ind(anEvent);
		} else if (anEventName.equals("PHY_TxEnd_ind")) {
			event_PHY_TxEnd_ind(anEvent);
		} else {
			error("Station " + theMac.getMacAddress() +
					" undefined event '" + anEventName + "'");
		}
	}

	private void event_virtual_collision_ind(JEEvent anEvent) {
		endTxop();
		theTxState = txState.idle;
		updateBackoffTimer();
		if (theMpduData != null && theMpduData.isBeacon()) deferForIFS();
	}

	private void event_PHY_TxEnd_ind(JEEvent anEvent) {
		if (theTxState.equals(txState.txAck) || theTxState.equals(txState.txCts)) {
			theTxState = txState.idle;
			theMpduCtrl = null;
			// Continue our own backoff (it was paused before) even after a
			// CTS, so if data doesn't follow we still go ahead with our own.
			keep_going();
		} else if (theMpduData != null && theMpduData.getDA() == theMac.getDot11BroadcastAddress()) {
			theMpduData = null;
			theTxState = txState.idle;
			theMpduCtrl = null;
			send(new JEEvent("broadcast_sent", theMac.getHandlerId(), anEvent.getScheduledTime()));
			keep_going();
		} else {
			// nothing
		}
	}

	// 802.11e EDCA contention-window update on a failed transmission:
	// CWnew = round((CWold + 1) * PF) - 1, clamped to [0, CWmax]. PF (the
	// "persistence factor") generalizes the plain 802.11 CWnew = 2*CWold+1
	// doubling rule; PF=2 recovers that classic doubling behavior.

	/**
	 * AIFS for this access category: SIFS plus AIFSN slot times.
	 *
	 * <p>This is what gives EDCA its priority ordering - a category with a
	 * smaller AIFSN waits less before it may start counting down, so it wins
	 * the medium more often. The expression was written out identically in
	 * two places (initial setup and reconfiguration); a change to one and not
	 * the other would silently give a station two different priorities
	 * depending on which path last ran.
	 */
	private JETime arbitrationInterFrameSpace() {
		return arbitrationInterFrameSpace(theSIFS, theSlotTime, dot11EDCAAIFSN);
	}

	/**
	 * The Arbitration Inter-Frame Space for an access category: a SIFS plus
	 * {@code aifsn} slot times.
	 *
	 * <p>This is the whole of EDCA's priority mechanism in one line. A
	 * category with a smaller AIFSN starts counting down sooner after the
	 * medium goes idle, so it wins the medium more often - which is what
	 * makes voice traffic beat background traffic without any explicit
	 * scheduler anywhere.
	 */
	static JETime arbitrationInterFrameSpace(final JETime sifs, final JETime slotTime,
			final int aifsn) {
		return sifs.plus(slotTime.times(aifsn));
	}

	/**
	 * Whether this frame is large enough to be worth protecting with an
	 * RTS/CTS exchange.
	 *
	 * <p>Named because the raw predicate appeared at three call sites, one of
	 * them as {@code !(size < threshold)} - a double negative that reads as
	 * the opposite of its meaning at a glance, and which an earlier version
	 * of this comment in fact read backwards: it claimed a frame exactly at
	 * the threshold is not protected. It is. {@code !(size < threshold)} is
	 * {@code size >= threshold}, so the threshold is inclusive.
	 *
	 * <p>Group-addressed frames are never protected, whatever their size:
	 * nobody can answer an RTS sent to the broadcast address.
	 */
	private boolean needsRtsProtection(final JE802_11Mpdu aMpdu) {
		return !aMpdu.isBeacon() && aMpdu.getDA() != theMac.getDot11BroadcastAddress()
				&& needsRtsProtection(aMpdu.getFrameBodySize(), theMac.getDot11RTSThreshold());
	}

	/** @see #needsRtsProtection(JE802_11Mpdu) */
	static boolean needsRtsProtection(final int frameBodySize, final int rtsThreshold) {
		return frameBodySize >= rtsThreshold;
	}

	private void increaseCw() {
		theCW = nextContentionWindow(theCW, dot11EDCAPF, dot11EDCACWmax);
	}

	/**
	 * The EDCA contention-window growth rule, applied after a failed
	 * transmission attempt: {@code CW = round((CW + 1) * PF) - 1}, clamped to
	 * {@code [0, CWmax]}.
	 *
	 * <p>The {@code +1}/{@code -1} pair is not decoration. 802.11 contention
	 * windows are "all ones" values (15, 31, 63, ...), so the arithmetic is
	 * done on the window *size* ({@code CW + 1}) and converted back. With the
	 * default persistence factor of 2 this reproduces the familiar doubling
	 * ladder exactly; a non-integer PF is what EDCA adds on top of legacy
	 * DCF, letting different access categories back off at different rates.
	 *
	 * <p>Extracted as a static helper from {@code increaseCw()} purely so it
	 * can be tested: the surrounding class needs a JE802_11Mac, a
	 * JE802_11Vch, a JE802TimelineSink and a nested MIB XML element to construct, so
	 * the formula was previously unreachable from a unit test even though it
	 * is one of the most pedagogically important lines in the simulator.
	 * The expression is unchanged.
	 */
	static int nextContentionWindow(final int currentCw, final double persistenceFactor, final int cwMax) {
		int grown = (int) Math.round((currentCw + 1) * persistenceFactor) - 1;
		if (grown < 0) {
			return 0;
		} else if (grown > cwMax) {
			return cwMax;
		}
		return grown;
	}

	/**
	 * Number of OFDM symbols needed to carry {@code payloadBits}, i.e. a
	 * ceiling division - the last symbol is padded rather than shared.
	 *
	 * <p>Extracted from {@code calcTxTime} for the same testability reason as
	 * {@link #nextContentionWindow}. Written as
	 * {@code (a + b - 1) / b} rather than {@code Math.ceil(a / (double) b)}
	 * to stay in integer arithmetic, which is exactly what the original did.
	 */
	static int symbolsForPayload(final int payloadBits, final int bitsPerSymbol) {
		return (payloadBits + bitsPerSymbol - 1) / bitsPerSymbol;
	}

	/** WEP's per-frame overhead: a 4-byte IV before the body, a 4-byte ICV after it. */
	static final int WEP_OVERHEAD_BYTE = 8;

	/**
	 * Total bytes actually put on the air for a frame: its body, its MAC
	 * header, and the frame check sequence.
	 *
	 * <p>Extracted alongside {@link #transmissionDuration} so the WEP term
	 * below is visible on its own rather than buried mid-formula.
	 *
	 * <p>WEP adds 8 bytes: a 4-byte IV (3 bytes of initialisation vector plus
	 * a key id) ahead of the frame body, and a 4-byte ICV after it.
	 *
	 * <p>This used to add {@code 8 * 32} = 256 bytes - the 8 correct bytes
	 * multiplied by the bits in each of them, a byte/bit mix-up that would
	 * have inflated every encrypted frame's airtime by a factor of several.
	 * It was left alone for a long time on the grounds that no scenario in
	 * this repository enables WEP (all 311 occurrences of
	 * {@code dot11WepEncryption} are {@code "false"}), so the change could
	 * not be checked against the golden master.
	 *
	 * <p>That is exactly why it is safe to correct, and it is the reason this
	 * method is {@code static}: an unexercised path cannot be verified by a
	 * whole-simulation diff, but it can be verified by a unit test, and one
	 * now covers both branches. Leaving a known-wrong constant in place
	 * because the only available check could not see it was the wrong trade.
	 */
	static int frameSizeBytes(final int frameBodySize, final int headerSize, final int fcsBytes,
			final boolean wepEnabled) {
		int framesize = frameBodySize + headerSize + fcsBytes;
		if (wepEnabled) {
			framesize = framesize + WEP_OVERHEAD_BYTE;
		}
		return framesize;
	}

	/**
	 * How long a frame of {@code frameSizeBytes} occupies the medium.
	 *
	 * <p>This is the 802.11 airtime calculation in full: a fixed PLCP
	 * preamble and header, then a whole number of OFDM symbols carrying the
	 * PLCP service field and the frame itself, the last symbol padded rather
	 * than shared. Everything that follows from it - NAV durations, ACK and
	 * CTS timeouts, throughput - is this number plus arithmetic.
	 *
	 * <p>Extracted as a pure function of its inputs for the reason
	 * {@link #nextContentionWindow} and {@link #symbolsForPayload} were: as a
	 * method reaching through {@code theMac.getPhy()} it could not be
	 * exercised without standing up a MAC, a PHY and a scheduler, so the one
	 * formula in this simulator that students are expected to reproduce by
	 * hand had nothing checking it.
	 *
	 * @param plcpPreamble       fixed preamble duration
	 * @param plcpHeader         PLCP header duration, excluding the service field
	 * @param serviceField_bit   service field bits, which ride in the payload symbols
	 * @param symbolDuration     duration of one OFDM symbol
	 * @param frameSizeBytes     bytes on the air, from {@link #frameSizeBytes}
	 * @param bitsPerSymbol      bits one symbol carries at the chosen PHY mode
	 */
	static JETime transmissionDuration(final JETime plcpPreamble, final JETime plcpHeader,
			final int serviceField_bit, final JETime symbolDuration, final int frameSizeBytes,
			final int bitsPerSymbol) {
		JETime aTxTime = plcpPreamble;
		aTxTime = aTxTime.plus(plcpHeader);
		int aNumOfPayload_bit = serviceField_bit + frameSizeBytes * 8;
		int aNumOfSymbols = symbolsForPayload(aNumOfPayload_bit, bitsPerSymbol);
		JETime aPayloadDuration = symbolDuration.times(aNumOfSymbols);
		aTxTime = aTxTime.plus(aPayloadDuration);
		return aTxTime;
	}

	/**
	 * The duration an RTS asks every other station to stay silent for: the
	 * rest of this RTS, then CTS, data and ACK with a SIFS before each.
	 *
	 * <p>This is the NAV chain that makes virtual carrier sense work, and the
	 * thing RTS/CTS is taught for. The leading subtraction is not a fudge:
	 * NAV is measured from the end of the PLCP header of the frame carrying
	 * it, so the part of this frame already on the air when a receiver starts
	 * decoding does not count.
	 *
	 * <p>Extracted as a pure function for the reason
	 * {@link #transmissionDuration} was - as inline arithmetic inside
	 * {@code generateRts} it needed a whole station to exercise, so the
	 * eight-term formula students are asked to reproduce had nothing
	 * checking it.
	 */
	static JETime rtsNavDuration(final JETime rtsTxTime, final JETime plcpPreambleAndHeaderDuration,
			final JETime sifs, final JETime ctsTxTime, final JETime dataTxTime,
			final JETime ackTxTime) {
		JETime nav = rtsTxTime;
		nav = nav.minus(plcpPreambleAndHeaderDuration);
		nav = nav.plus(sifs);
		nav = nav.plus(ctsTxTime);
		nav = nav.plus(sifs);
		nav = nav.plus(dataTxTime);
		nav = nav.plus(sifs);
		nav = nav.plus(ackTxTime);
		return nav;
	}

	/**
	 * The NAV a CTS carries: whatever the RTS reserved, less the part of it
	 * that has already elapsed by the time the CTS starts being decoded -
	 * the remainder of the RTS frame and the SIFS between them.
	 *
	 * <p>Deriving it by subtraction rather than recomputing the remaining
	 * exchange is what lets a station that heard only the CTS - the hidden
	 * terminal, which is the entire point - learn how long to defer without
	 * knowing the data frame's length.
	 *
	 * <p><b>The convention, which is what makes this formula look odd.</b>
	 * Every NAV in this simulator is measured from the end of the PLCP header
	 * of the frame carrying it, because that is when the receiver starts its
	 * NAV timer: {@code JE802_11Phy} schedules {@code PHY_SyncEnd_ind} at
	 * {@code now + PLCPPreambleAndHeaderDuration} and the resulting
	 * {@code PHY_RxStart_ind} is what calls {@code theNavTimer.start}. So a
	 * NAV covers <em>the rest of its own frame</em> plus everything after it -
	 * which is also why {@link #ackNavDuration} is {@code ackTx - (preamble + header)}
	 * rather than zero.
	 *
	 * <p>Given that, the arithmetic is:
	 * <pre>
	 *   rtsNav  = (rtsTx - plcp) + SIFS + ctsTx + SIFS + dataTx + SIFS + ackTx
	 *   ctsNav  = (ctsTx - plcp)        + SIFS + dataTx + SIFS + ackTx
	 *           = rtsNav - rtsTx - SIFS
	 * </pre>
	 *
	 * <p>It used to be {@code rtsNav - SIFS - ctsTx - plcp}, which expands to
	 * {@code (rtsTx - 2*plcp) + SIFS + dataTx + SIFS + ackTx} and so came up
	 * {@code rtsTx - ctsTx - plcp} short - 12us with representative 802.11a
	 * values (52us RTS, 44us CTS, 20us PLCP header). Short, not long: the
	 * error let a hidden terminal start transmitting 12us before the ACK it
	 * was meant to be deferring for, which is a collision rather than the
	 * harmless lost throughput an over-reservation would have cost.
	 *
	 * <p>(An earlier analysis of this recorded it as a 12us OVER-reservation.
	 * That took the target to be {@code SIFS + dataTx + SIFS + ackTx}, which
	 * omits the remainder of the CTS frame the deferring station has not
	 * finished receiving - the very term the convention above exists to
	 * include. Same magnitude, opposite sign, opposite consequence.)
	 */
	static JETime ctsNavDuration(final JETime receivedRtsNav, final JETime sifs,
			final JETime rtsTxTime) {
		return receivedRtsNav.minus(rtsTxTime).minus(sifs);
	}

	/**
	 * The NAV an ACK carries: just the remainder of the ACK itself, since
	 * nothing further in the exchange is protected.
	 */
	static JETime ackNavDuration(final JETime ackTxTime, final JETime plcpPreambleAndHeaderDuration) {
		return ackTxTime.minus(plcpPreambleAndHeaderDuration);
	}

	/**
	 * The NAV a DATA frame carries: the remainder of the frame itself, then
	 * the SIFS and ACK that close the exchange.
	 *
	 * <p>The fourth member of the NAV family, and the one that was left
	 * inline in {@code event_MPDUDeliv_req} while the other three were
	 * extracted - so it was also the only one nothing tested. It matters on
	 * its own terms: a station that hears the DATA but missed the RTS/CTS
	 * (it was out of range, or joined mid-exchange) learns the ACK is coming
	 * from this value and nothing else.
	 *
	 * <p>Same convention as the rest of the family - see
	 * {@link layer1_80211Phy.JE802_11Phy#getPLCPPreambleAndHeaderDuration()} - so it opens
	 * by subtracting the part of its own frame the receiver has already
	 * decoded:
	 * <pre>
	 *   dataNav = (dataTx - (preamble + header)) + SIFS + ackTx
	 * </pre>
	 * which is exactly {@link #ctsNavDuration}'s reservation minus the CTS
	 * and its SIFS, as it must be: both end at the end of the same ACK.
	 */
	static JETime dataNavDuration(final JETime dataTxTime,
			final JETime plcpPreambleAndHeaderDuration, final JETime sifs,
			final JETime ackTxTime) {
		return dataTxTime.minus(plcpPreambleAndHeaderDuration).plus(sifs).plus(ackTxTime);
	}

	/**
	 * How long to wait for the response to a frame before giving up on it:
	 * the frame itself, a SIFS, the response, and one slot time of slack.
	 *
	 * <p>One formula serving both timeouts the DCF has - RTS waiting for a
	 * CTS, and DATA waiting for an ACK - which were written out separately at
	 * two call sites in identical shape. Whether a transmission counts as
	 * failed is decided here, so it drives the retry count, the contention
	 * window, and therefore every collision statistic downstream.
	 *
	 * <p>The trailing slot time is the slack that stops a response arriving
	 * exactly on the boundary from being read as a loss. Dropping it would
	 * not break anything visibly - it would just make the simulator retry a
	 * little too eagerly, and inflate the collision rate students measure.
	 *
	 * <p>The defensive copy of {@code frameTxTime} is kept from the original
	 * even though {@link JETime#plus} returns a new instance and never
	 * mutates: at the DATA call site the argument is the MPDU's own stored
	 * transmission time, and the copy is what makes that obviously safe.
	 */
	static JETime responseTimeout(final JETime frameTxTime, final JETime sifs,
			final JETime responseTxTime, final JETime slotTime) {
		JETime timeout = new JETime(frameTxTime);
		timeout = timeout.plus(sifs);
		timeout = timeout.plus(responseTxTime);
		timeout = timeout.plus(slotTime);
		return timeout;
	}

	private void event_tx_timeout_ind(JEEvent anEvent) {
		endTxop();
		if (theTxState == txState.txRts) { // RTS was sent, but station did not receive CTS frame
			theTxState = txState.idle;
			stats.countCollision();
			retryRts();
		} else if (theTxState == txState.txData) { // data was sent, but station did not receive an ack frame
			theTxState = txState.idle;
			stats.countCollision();
			retryData();

		} else if (theTxState == txState.txCts) {
			theTxState = txState.idle;
			theMpduCtrl = null;
		} else if (theTxState == txState.txAck) {
			theTxState = txState.idle;
			theMpduCtrl = null;
		}
		send("tx_timeout_ind", theVch);
		keep_going();
	}

	private void retryData() {

		if (theMpduData == null) {
			error("Station " + theMac.getMacAddress() + " retryData: no pending RTS/DATA frame to transmit");
		}

		if (!needsRtsProtection(theMpduData)) {
			theShortRetryCnt++; // station Short Retry Count

			// IEEE 802.11: the retry counter is incremented on each failed
			// attempt and the frame is discarded when the counter REACHES
			// dot11ShortRetryLimit. The counter is incremented just above, so
			// the test has to be >= : with a limit of 7, the 7th failure sets
			// the counter to 7 and the frame is dropped, giving 7 attempts.
			//
			// It used to be a strict >, which permitted 8 attempts for a limit
			// of 7 - one free retransmission per frame, inflating both delivery
			// ratio and airtime under loss. All three retry-limit comparisons
			// in this class had it.
			if (theShortRetryCnt >= theMac.getDot11ShortRetryLimit()) {
				JE802_11Mpdu data = theMpduData;
				theMpduData = null;
				theCW = dot11EDCACWmin; // reset contention window
				parameterlist.clear();
				parameterlist.add(data);
				parameterlist.add(false);
				parameterlist.add(theShortRetryCnt);
				setMaxRetryCountShort(Math.max(getMaxRetryCountShort(), theShortRetryCnt));
				stats.countDiscard();
				theShortRetryCnt = 0;
				send(new JEEvent("MSDU_discarded_ind", theMac, theUniqueEventScheduler.now(), parameterlist));
			} else {
				increaseCw(); // increase the CW and retry after the backoff
				deferForIFS();
			}
		} else {
			theLongRetryCnt++; // station Long Retry Count
			// Discard when the counter reaches the limit - see the short-retry
			// comment above.
			if (theLongRetryCnt >= theMac.getDot11LongRetryLimit()) {
				JE802_11Mpdu data = theMpduData;
				theMpduData = null;
				theCW = dot11EDCACWmin; // reset contention window
				parameterlist.clear();
				parameterlist.add(data);
				parameterlist.add(false);
				parameterlist.add(theLongRetryCnt);
				stats.noteLongRetries(theLongRetryCnt);
				stats.countDiscard();
				theLongRetryCnt = 0;
				send(new JEEvent("MSDU_discarded_ind", theMac, theUniqueEventScheduler.now(), parameterlist));
			} else {
				// Re-arm RTS/CTS before retrying. receiveCts() nulls theMpduRts
				// once the handshake has done its job, so without this a frame
				// that reaches an ACK timeout after a successful RTS/CTS
				// exchange was retried as bare DATA: checkAndTxRTS() finds no
				// RTS and returns false, and checkAndTxDATA() sends the frame
				// unprotected.
				//
				// That lost protection on EVERY retry of a frame at or above
				// dot11RTSThreshold - precisely the hidden-terminal case
				// RTS/CTS is taught to solve, and precisely when a hidden
				// terminal is the most likely reason the retry is happening at
				// all. generateRts() is a no-op unless the frame still needs
				// protection, so this cannot arm RTS for a frame below the
				// threshold.
				generateRts();
				increaseCw(); // increase the CW and retry after the backoff
				deferForIFS();
			}

		}
	}

	private void retryRts() {
		if ((theMpduData == null) | (theMpduRts == null)) {
			error("Station " + theMac.getMacAddress() + " retryRTS: no pending RTS/DATA frame to transmit");
		}
		theShortRetryCnt++; // station Short Retry Count
		// Discard when the counter reaches the limit - see retryData().
		if (theShortRetryCnt >= theMac.getDot11ShortRetryLimit()) {
			JE802_11Mpdu data = theMpduData;
			theMpduRts = null;
			theMpduData = null;
			stats.noteLongRetries(theLongRetryCnt);
			setMaxRetryCountShort(Math.max(getMaxRetryCountShort(), theShortRetryCnt));
			theShortRetryCnt = 0;
			theLongRetryCnt = 0;
			stats.countDiscard();
			theCW = dot11EDCACWmin; // reset contention window
			parameterlist.clear();
			parameterlist.add(data);
			parameterlist.add(false);
			send(new JEEvent("MSDU_discarded_ind", theMac, theUniqueEventScheduler.now(), parameterlist));
		} else {
			increaseCw(); // increase the CW and retry after the backoff
			deferForIFS();
		}
	}

	private void event_backoff_expired_ind(JEEvent anEvent) {
		if (theMpduCtrl != null) {
			if (theBackoffTimer.is_idle() & theInterFrameSpaceTimer.is_idle()) {
				message("Station " + theMac.getMacAddress() + " backoff error, possibly due to hidden stations. Discarding Ctrl PDU", 10);
				theMpduCtrl = null; // discarding this ctrl pdu. Might happen in hidden station scenarios.
				return;
			}
		}
		if (!checkAndTxRTS(false)) {
			if (!checkAndTxDATA(false)) {
				// no more rts and no more data.
				keep_going();
			}
		}
	}

	/**
	 * Tries, in priority order, to send a pending control frame (CTS/ACK),
	 * then RTS, then DATA once the interframe space has elapsed. Each
	 * {@code checkAndTx*} call both decides whether it applies and performs
	 * the transmission if so - the empty branches below simply mean "already
	 * handled by an earlier check in the chain."
	 */
	private void event_InterframeSpace_expired_ind(JEEvent anEvent) {
		if (checkAndTxCTRL()) {
			return; // a control frame was forwarded to tx()
		}
		if (theBackoffTimer.is_active()) {
			warning("Station " + theMac.getMacAddress() + ": problem (possibly due to hidden station): backoff active while AIFS or any other IFS");
			return;
		}
		if (checkAndTxRTS(true) || checkAndTxDATA(true)) {
			return; // RTS or DATA was forwarded to tx()
		}
		// nothing was forwarded to tx()
	}

	private void event_nav_expired_ind(JEEvent anEvent) {
		keep_going();
	}

	private void keep_going() {
		if (theBackoffTimer.is_paused() && !cca_busy()) { // now let us continue our own backoff
			deferForIFS();
		} else { // or check next Mpdu
			nextMpdu();
		}
	}

	private void event_PHY_RxEnd_ind(JEEvent anEvent) {
		// received packet completely or collision occurred
		parameterlist = anEvent.getParameterList();
		if (parameterlist.get(0) == null) { // bad luck: no packet at all, just garbage
			theMpduRx = null;
			keep_going();
		} else { // we successfully received a packet, which is now given to us as event parameter.
			theMpduRx = (JE802_11Mpdu) parameterlist.get(0);

			// extract the found source MAC addresses
			theMacAddresses.add(theMpduRx.getSA());

			if (theMpduRx.getDA() != theMac.getDot11BroadcastAddress()) {
				// extract the found destination MAC addresses
				theMacAddresses.add(theMpduRx.getDA());

				if ((theMpduRx.getDA() != theMac.getMacAddress()) || (theMpduRx.getAC() != theAC)) {					
					theMpduRx = null;
					return; // this is all for this backoff entity. The frame is not for us.
				}
			}
			JE80211MpduType type = theMpduRx.getType();
			switch (type) {
			case beacon:
				keep_going(); // management broadcast: no ACK or upper-layer data delivery
				break;
			case data:
				receiveData();
				break;
			case ack:
				receiveAck();
				break;
			case rts:
				receiveRts();
				break;
			case cts:
				receiveCts();
				break;
			default:
				error("Undefined MpduType");
			}
			theMpduRx = null;
		}
	}

	private void event_PHY_SyncStart_ind(JEEvent anEvent) {
		updateBackoffTimer();
	}

	private void updateBackoffTimer() {
		if (theBackoffTimer.is_paused()) {
			if (cca_busy()) {
				if (!update_was_scheduled) {
					update_was_scheduled = true;
					send(new JEEvent("update_backoff_timer_req", getHandlerId(), theUniqueEventScheduler.now().plus(theSlotTime)));
				}
			} else {
				// Deliberately do nothing here - do NOT resume the backoff
				// timer in this branch. A prior attempt to do so caused a
				// regression; left unresolved/not idle without cca_busy()
				// means we're waiting on something else to trigger the
				// resume elsewhere. That "something else" is the medium
				// actually going idle - see checkAndTxRTS/checkAndTxDATA's
				// theBackoffTimer.resume(cca_busy()) calls, which are what
				// actually resume a paused-but-not-cca_busy timer.
			}
		} else if (theBackoffTimer.is_active() && cca_busy()) {
			theBackoffTimer.pause();
		}
	}

	private void receiveRts() {
		if (theMpduRx.getDA() - theMac.getMacAddress() == 0) {
			if ((theMpduRx.getAC() - theAC) != 0) {
				error("Station " + theMac.getMacAddress() +
						" generating CTS for wrong AC: AC[theMpduRx]=" +
						theMpduRx.getAC() + " and AC[this]=" +
						theAC);
			}
			generateCts();
			if (theInterFrameSpaceTimer.is_active()) {
				theInterFrameSpaceTimer.stop();
			}
			deferForIFS();

		} else {
			// the received RTS-frame is for another station
		}
	}

	private void receiveAck() {

		stats.countAcknowledgement();

		if (theTxState == txState.txData) {
			if (theMpduData == null) {
				error("Station " + theMac.getMacAddress() + " receiveAck: station has no data frame");
			}
			JE802_11Mpdu receivedData = theMpduData; // store for forwarding
			recordSuccessfulTxop(receivedData);
			parameterlist.clear();
			parameterlist.add(receivedData);

			if (!needsRtsProtection(theMpduData)) {
				parameterlist.add(theShortRetryCnt);
				setMaxRetryCountShort(Math.max(getMaxRetryCountShort(), theShortRetryCnt));
				theShortRetryCnt = 0;
			} else {
				parameterlist.add(theLongRetryCnt);
				stats.noteLongRetries(theLongRetryCnt);
				theLongRetryCnt = 0;
			}

			theMpduData = null;
			theNavTimer.stop();
			theCW = dot11EDCACWmin; // reset contention window
			theTxState = txState.idle;
			theTxTimeoutTimer.stop();
			send(new JEEvent("MSDU_delivered_ind", theMac.getHandlerId(),
					theUniqueEventScheduler.now(), parameterlist));
			if (!continueTxop(receivedData.getDA())) {
				endTxop();
				deferForIFS();
			}
		} else {
			keep_going();
		}
	}

	private void receiveCts() {
		if (theTxState == txState.txRts) {
			if (theMpduRts == null) {
				message("Station " + theMac.getMacAddress()
				+ " receiveCts: station has no pending rts frame", 30);
			}
			theMpduRts = null; // we sent the rts, and received cts. So let's assume rts has done its job.
			if (theMpduData == null) {
				message("Station " + theMac.getMacAddress() +
						" receiveCts: station has no pending data frame", 30);
			}
			theTxTimeoutTimer.stop();
			theShortRetryCnt = 0;
			setMaxRetryCountShort(Math.max(theShortRetryCnt, getMaxRetryCountShort()));
			theCW = dot11EDCACWmin; // reset contention window
			deferForIFS();
		} else {
			// do nothing in case the station did not transmit rts frame
		}
	}

	private void receiveData() {

		if (theMpduRx.getDA() == theMac.getMacAddress()) {
			if (theMpduRx.getAC() != theAC) {
				error("Station " + theMac.getMacAddress() + " this backoff entity generates an ACK for a data frame of different AC.");
			}
			theMpduCtrl = null;
			theTxTimeoutTimer.stop();
			// send received packet back to its source, for evaluation:
			parameterlist.clear();
			parameterlist.add(theMpduRx.clone());
			// make a copy since arrival time will
			// be changed until mpdu gets evaluated
			theMpduRx.setLastArrivalTime(theUniqueEventScheduler.now());
			parameterlist.add(theUniqueEventScheduler.now());
			parameterlist.add(theAC);
			if (theMpduRx.getHopAddresses() != null && !theMpduRx.getHopAddresses().isEmpty()) {
				send(new JEEvent("packet_forward", theMac, theUniqueEventScheduler.now(), parameterlist));
			} else {
				send(new JEEvent("packet_exiting_system_ind", theMac
						.getHandlerId(), theUniqueEventScheduler.now(), parameterlist));
			}
			theMpduRx.setLastArrivalTime(theUniqueEventScheduler.now());
			this.generateAck(); // generate an ACK
			this.deferForIFS();
		} else if (theMpduRx.getDA() == theMac.getDot11BroadcastAddress()) {
			// the packet is a broadcast packet
			theMpduCtrl = null;
			theTxTimeoutTimer.stop();
			// packet was sent by ourselves
			if (theMpduRx.getSA() != theMac.getMacAddress()) {
				parameterlist.clear();
				parameterlist.add(theMpduRx.clone());
				parameterlist.add(theUniqueEventScheduler.now());
				parameterlist.add(theAC);
				send(new JEEvent("packet_exiting_system_ind", theMac
						.getHandlerId(), theUniqueEventScheduler.now(), parameterlist));
			}
			deferForIFS();
		} else {
			error("Station " + theMac.getMacAddress()
			+ " the received MPDU should be ours, but it is for another station. Not good.");
		}
	}

	private void event_MPDUReceive_ind(JEEvent anEvent) {
		parameterlist = anEvent.getParameterList();
		int aMacId = (int)parameterlist.get(0);
		int anAc = (int)parameterlist.get(1);
		JETime aNav = new JETime((JETime) parameterlist.get(2));

		if (theBackoffTimer.is_active()) { // the classical case: while down-counting, another station initiated a frame exchange
			theBackoffTimer.pause();
		}
		theMpduRx = new JE802_11Mpdu();
		theMpduRx.setDA(aMacId); // destination MAC address
		theMpduRx.setAC(anAc); // access category
		theMpduRx.setNAV(aNav); // NAV value
		if (!(aMacId == theMac.getMacAddress() && anAc == theAC) || aMacId == theMac.getDot11BroadcastAddress()) {
			// A nearby CTS may arrive with an earlier expiry than a distant RTS.
			// Preserve the longer reservation when the paths differ.
			if (!theMac.getPhy().usesTimeOfFlight()
					|| theUniqueEventScheduler.now().plus(aNav).isLaterThan(theNavTimer.getExpiryTime())) {
				theNavTimer.start(aNav, theMac.getMacAddress(), theAC, theMac.getPhy().getCurrentChannelId());
			}
		}
	}

	@SuppressWarnings("unchecked")
	private void event_MSDUDeliv_req(JEEvent anEvent) {
		parameterlist = anEvent.getParameterList();
		JE802IPPacket packet = (JE802IPPacket) parameterlist.get(3);
		int size = packet.getLength();
		long seqno = (Long) parameterlist.get(4); // MAC Seq No, not TCP
		int DA = ((JE802HopInfo) parameterlist.get(0)).getAddress();
		ArrayList<JE802HopInfo> hopAdresses = (ArrayList<JE802HopInfo>) parameterlist.get(2);
		int sourceHandler = (Integer) anEvent.getParameterList().get(5);
		int headerSize = theMac.getDot11MacHeaderDATA_byte();
		JE802_11Mpdu aMpdu = new JE802_11Mpdu(theMac.getMacAddress(), DA,
				JE80211MpduType.data, seqno, size, headerSize, theAC,
				sourceHandler, hopAdresses, theUniqueEventScheduler.now(), packet);

		// no queue handling needed here: this is done in event_MPDUDeliv_req.
		// Just request MPDUDeliv_req and thats it.
		parameterlist.clear();
		parameterlist.add(aMpdu);

		if (!isShutDown) {
			send(new JEEvent("MPDUDeliv_req", this, theUniqueEventScheduler.now(), parameterlist));
		} else {
			// the backoff entity is currently disable, do not send anything.
		}
	}

	private void event_MPDUDeliv_req(JEEvent anEvent) {

		parameterlist = anEvent.getParameterList();
		JE802_11Mpdu aMpdu = (JE802_11Mpdu) parameterlist.get(0);
		if (aMpdu.isBeacon() && (isShutDown || theMpduData != null || !theQueue.isEmpty())) return;
		aMpdu.setPhyMode(aMpdu.isBeacon() ? theMac.getPhy().getBeaconPhyMode()
				: theMac.getPhy().getCurrentPhyMode());
		aMpdu.setTxTime(calcTxTime(aMpdu)); // here we actually
		// store the txtime in the Mpdu as well now set the NAV to
		// FRAMEDURATION(the tx time)-SYNCDUR (usually 20us)+SIFS+ACK frame:
		// NAV for a DATA frame: its own airtime, less the PLCP header the
		// receiver has already decoded, plus the SIFS and ACK that must
		// follow. Computed once and reused - the identical expression used
		// to be written out twice a few lines apart, and since
		// `theMpduData` is assigned `aMpdu` below, both spellings evaluated
		// to the same number for the same frame. Between them that cost
		// five calcTxTime() calls per data frame where two distinct values
		// exist; nothing in between mutates any input to calcTxTime
		// (frame-body size, header size and PHY mode are all already set,
		// and setType/setSA/setTxTime touch none of them).
		JETime dataNav = dataNavDuration(
				this.calcTxTime(aMpdu),
				theMac.getPhy().getPLCPPreambleAndHeaderDuration(),
				theSIFS,
				calcTxTime(0, theMac.getDot11MacHeaderACK_byte(),
						theMac.getPhy().getBasicPhyMode(aMpdu.getPhyMode())));
		// After DATA arrives, the ACK still has one flight to make.
		if (aMpdu.getDA() != theMac.getDot11BroadcastAddress()) {
			dataNav = dataNav.plus(theMac.getPhy().flightTimeTo(aMpdu.getDA()));
		}
		// Nobody acknowledges a group addressed frame, so nothing follows it.
		if (aMpdu.getDA() == theMac.getDot11BroadcastAddress()) dataNav = new JETime(0L);
		aMpdu.setNAV(dataNav);
		if ((theMpduData == null) && (!theInterFrameSpaceTimer.is_active())) {
			theMpduData = aMpdu;
			if (!theMpduData.isBeacon()) theMpduData.setType(JE80211MpduType.data);
			theMpduData.setSA(theMac.getMacAddress());
			theMpduData.setTxTime(calcTxTime(theMpduData));
			theMpduData.setNAV(dataNav);
			generateRts();
			if (dot11EDCATXOPLimit > 0 && theQueue.isEmpty()) {
				// Saturation sources need a successor ready before this packet's ACK.
				// Other traffic types ignore the existing queue-empty indication.
				send(new JEEvent("empty_queue_ind", theMac, theUniqueEventScheduler.now(),
						new ArrayList<>(List.of(theAC))));
			}
			if (txopContinuation) {
				theInterFrameSpaceTimer.start(theSIFS);
				return;
			}
			boolean busy = cca_busy();
			if (!theBackoffTimer.is_active()) {
				if (!busy) {
					if (!theInterFrameSpaceTimer.is_active()) {
						deferForIFS();
					} else {
						error("Station " + theMac.getMacAddress() + " already deferring");
					}
				} else {
					if (theBackoffTimer.is_idle()) {
						theBackoffTimer.start(theCW, busy); // new backoff
					}
				}
			} else {
				// we have to wait until backoff expires. Happens often during post backoff.
			}
		} else { // queue the MPDU or discard if queue full - in this case inform TrafficGen
			// Before deciding the queue is full, drop anything that has already
			// outlived dot11EDCAMSDULifetime. Without this a queue could stay
			// full of frames that will never be sent and reject fresh ones -
			// visibly the wrong behaviour, and the reason expiry is checked
			// here as well as at service time.
			discardExpiredFrames();
			if (theQueue.isFull()) {
				parameterlist.clear();
				parameterlist.add(theMpduData);
				parameterlist.add(true);
				send(new JEEvent("MSDU_discarded_ind", theMac, theUniqueEventScheduler.now(), parameterlist));
			} else {
				theQueue.enqueue(aMpdu, theUniqueEventScheduler.now());
			}
		}
	}

	/**
	 * Drops every queued frame that has outlived
	 * {@code dot11EDCAMSDULifetime}, counting each one and telling the layer
	 * above.
	 *
	 * <p>The attribute was parsed from every scenario and read by nothing
	 * until 2026-09-16, so frames waited indefinitely. Instrumenting the
	 * queue put the worst wait at 1260 ms in {@code WNMC_Moving_Stations}
	 * against the 1000 ms every scenario declares - so this is not a dormant
	 * knob, and that scenario's delay tail contained frames a conforming
	 * station would have thrown away.
	 *
	 * <p><b>Reported as a retry-style discard, not a queue overflow.</b> The
	 * second parameter of {@code MSDU_discarded_ind} is the queue-full flag,
	 * and {@link JE802_11Mac#handleMsduDiscardedInd} forwards the event
	 * upwards only when it is false. An expired frame is genuinely lost and
	 * the layer above has to hear about it, exactly as it does for a frame
	 * that exhausted its retries - so {@code false} is correct here, and
	 * passing {@code true} would silently swallow the loss. The retry count
	 * is zero because an expired frame never reached a retry.
	 *
	 * <p>Expiry is checked when the queue is serviced and when a frame is
	 * offered to it, rather than from a per-frame timer. The difference is
	 * only in <em>when</em> a discard is recorded, never in whether the frame
	 * goes out: a frame past its lifetime is never transmitted either way.
	 *
	 * <p>A local parameter list, not the inherited {@code parameterlist}
	 * field - that field is aliased to the payload of whatever event is being
	 * handled, so clearing it to build a new payload erases the delivered
	 * event's own. {@code discardQueue} documents the same hazard.
	 */
	private void discardExpiredFrames() {
		List<JE802_11Mpdu> expired =
				theQueue.removeExpired(theUniqueEventScheduler.now(), dot11EDCAMMSDULifeTime);
		for (JE802_11Mpdu frame : expired) {
			stats.countDiscard();
			List<Object> discardParameters = new ArrayList<>();
			discardParameters.add(frame);
			discardParameters.add(false);
			discardParameters.add(0);
			send(new JEEvent("MSDU_discarded_ind", theMac, theUniqueEventScheduler.now(),
					discardParameters));
		}
	}

	private void nextMpdu() {
		discardExpiredFrames();
		if (!theQueue.isEmpty()) {
			if (theMpduData == null) {
				theLongRetryCnt = 0;
				theShortRetryCnt = 0;
				JE802_11Mpdu aMpdu = theQueue.dequeue(); // we pull out a new MPDU from the queue
				parameterlist.clear();
				parameterlist.add(aMpdu);
				send(new JEEvent("MPDUDeliv_req", this, theUniqueEventScheduler.now(), parameterlist));
			} else {
				// backoff was stopped before. Resume it by starting IFS defer.
				deferForIFS();
			}
		} else {
			if (theMpduData != null) {
				deferForIFS();
			}
			// the queue is empty. So we don't have anything to do - well this is not entirely true:
			// If we are using the "saturation" traffic model, now is the time to ask the traffic
			// gen for another MPDU. Why? Because we ALWAYS have to pump data.
			// So let us ask for another MPDU:
			parameterlist.clear();
			parameterlist.add(theAC);
			send(new JEEvent("empty_queue_ind", theMac, theUniqueEventScheduler.now(), parameterlist));
		}
	}

	private void tx(JE802_11Mpdu aTxPdu, JETime aTimeout) {

		if (aTxPdu.isData() || aTxPdu.isRts()) {
			if (dot11EDCATXOPLimit > 0 && txopEnd == null
					&& aTxPdu.getDA() != theMac.getDot11BroadcastAddress()) {
				txopStart = theUniqueEventScheduler.now();
				txopEnd = txopStart.plus(new JETime((long) dot11EDCATXOPLimit));
			}
			if (txopEnd != null) {
				JE802PhyMode basic = theMac.getPhy().getBasicPhyMode(theMpduData.getPhyMode());
				JETime ackTime = calcTxTime(0, theMac.getDot11MacHeaderACK_byte(), basic);
				JETime flight = theMac.getPhy().flightTimeTo(aTxPdu.getDA());
				if (aTxPdu.isRts()) {
					aTxPdu.setNAV(rtsNavDuration(aTxPdu.getTxTime(),
							theMac.getPhy().getPLCPPreambleAndHeaderDuration(), theSIFS,
							calcTxTime(0, theMac.getDot11MacHeaderCTS_byte(), basic),
							theMpduData.getTxTime(), ackTime).plus(flight.times(3)));
				} else {
					aTxPdu.setNAV(dataNavDuration(aTxPdu.getTxTime(),
							theMac.getPhy().getPLCPPreambleAndHeaderDuration(), theSIFS, ackTime).plus(flight));
				}
				// Protect the current exchange and, when it fits, the queued next one.
				// This avoids reserving an unused full limit when the queue empties.
				JETime completion = theUniqueEventScheduler.now().plus(exchangeDuration(theMpduData, aTxPdu.isRts()));
				discardExpiredFrames();
				JE802_11Mpdu next = theQueue.peek();
				if (next != null && next.getDA() == aTxPdu.getDA()) {
					next.setPhyMode(theMac.getPhy().getCurrentPhyMode());
					JETime nextCompletion = completion.plus(theSIFS).plus(exchangeDuration(next, true));
					if (!nextCompletion.isLaterThan(txopEnd)) completion = nextCompletion;
				}
				JETime reservation = completion.minus(theUniqueEventScheduler.now())
						.minus(theMac.getPhy().getPLCPPreambleAndHeaderDuration());
				if (reservation.isLaterThan(aTxPdu.getNav())) aTxPdu.setNAV(reservation);
			}
			txopContinuation = false;
		}
		parameterlist.clear();
		parameterlist.add(aTxPdu);
		send(new JEEvent("txattempt_req", theVch, theUniqueEventScheduler.now(), parameterlist));
		if ((aTxPdu.isData() || aTxPdu.isRts()) && aTxPdu.getDA() != theMac.getDot11BroadcastAddress()) {
			// only RTS and DATA know the timeout, because they expect something back: CTS or ACK, resp.
			// The request and response each travel the link once.
			theTxTimeoutTimer.start(aTimeout.plus(theMac.getPhy().flightTimeTo(aTxPdu.getDA()).times(2)));
		}
	}

	// Priority order for what to defer for next: a pending CTS/ACK (SIFS) beats
	// a pending RTS (AIFS) beats pending DATA (AIFS, or SIFS if we just got a
	// CTS reply to our own RTS) beats "nothing pending" (transmission done).
	// CTS/ACK always use SIFS because they're control-frame responses that
	// must win channel access over anyone else's new contention; RTS/DATA use
	// the (usually longer) AIFS since they're new access attempts.
	private void deferForIFS() {
		if (theMpduCtrl != null) { // CTS or ACK required
			theInterFrameSpaceTimer.start(theSIFS);
		} else if (theMpduRts != null) {
			if (!theBackoffTimer.is_active()) {
				theInterFrameSpaceTimer.start(theAIFS);
			}
		} else if (theMpduData != null) {
			if (!theBackoffTimer.is_active()) {
				if (theTxState == txState.txRts) {
					theInterFrameSpaceTimer.start(theSIFS); // we sent RTS before and just received CTS. Now SIFS is used before DATA, not AIFS
				} else {
					theInterFrameSpaceTimer.start(theAIFS);
				}
			} else { // backoff is busy. Do nothing though data is pending.
				if (isLoggable(10)) {
					message("Station " + theMac.getMacAddress() + " deferForIFS: doing nothing though data is pending: backoff timer already busy.", 10);
				}
			}
		} else { // the transmission was successful.
			theTxState = txState.idle;
			nextMpdu(); // now check for next MPDU
		}
	}

	private boolean cca_busy() { // returns true if NAV or medium is busy, or
		// interframe space is ongoing (SIFS, AIFS)
		return (theNavTimer.getExpiryTime().isLaterThan(theUniqueEventScheduler.now())
				|| theMac.getPhy().isCcaBusy()
				|| theMac.isBeaconAccessBusy()
				|| theInterFrameSpaceTimer.is_active());
	}

	private void generateRts() {
		if (theMpduData != null) {
			if (theMpduRts == null) {
				if (needsRtsProtection(theMpduData)) {
					int headerSize = theMac.getDot11MacHeaderRTS_byte();
					theMpduRts = new JE802_11Mpdu(theMpduData.getSA(), theMpduData.getDA(),
							JE80211MpduType.rts, 0, 0, headerSize, theAC,
							-1, null, null, null);

					theMpduRts.setPhyMode(theMac.getPhy().getBasicPhyMode(theMpduData.getPhyMode()));


					// calculate transmission time, with RTS framebody size 0
					theMpduRts.setTxTime(calcTxTime(0, theMac.getDot11MacHeaderRTS_byte(),
							theMac.getPhy().getBasicPhyMode(theMpduData.getPhyMode())));

					// set seqno
					theMpduRts.setSeqNo(theMpduData.getSeqNo());
					// calculate RTS NAV duration field
					JE802PhyMode basicPhyMode = theMac.getPhy().getBasicPhyMode(theMpduData.getPhyMode());
					// Reserve the remaining CTS, DATA and ACK flights.
					theMpduRts.setNAV(rtsNavDuration(
							theMpduRts.getTxTime(),
							theMac.getPhy().getPLCPPreambleAndHeaderDuration(),
							theSIFS,
							this.calcTxTime(0, theMac.getDot11MacHeaderCTS_byte(), basicPhyMode),
							theMpduData.getTxTime(),
							this.calcTxTime(0, theMac.getDot11MacHeaderACK_byte(), basicPhyMode))
							.plus(theMac.getPhy().flightTimeTo(theMpduRts.getDA()).times(3)));
				}
			} else {
				error("Station " + theMac.getMacAddress() +
						" backoff entity has ongoing RTS frame.");
			}
		} else {
			error("Station " + theMac.getMacAddress() +
					" backoff entity has ongoing MPDU.");
		}
	}

	private void generateCts() {
		int aDA = theMpduRx.getSA();
		JETime anRtsNav = theMpduRx.getNav();
		if (theMpduCtrl == null) {
			int headersize = theMac.getDot11MacHeaderCTS_byte();
			theMpduCtrl = new JE802_11Mpdu(0, aDA, JE80211MpduType.cts, 0,
					0, headersize, theAC, -1, null, null, null);
			theMpduCtrl.setSA(theMac.getMacAddress());
			// calculate CTS transmission time
			theMpduCtrl.setPhyMode(theMac.getPhy().getCurrentPhyMode());
			theMpduCtrl.setTxTime(calcTxTime(0, theMac .getDot11MacHeaderCTS_byte(),
					theMac.getPhy().getCurrentPhyMode()));
			// set seqno
			theMpduCtrl.setSeqNo(theMpduRx.getSeqNo());
			// calculate CTS's nav value. The RTS's own transmission time is
			// recomputed here the same way its sender computed it - the
			// received MPDU carries the NAV but not the duration of the frame
			// that delivered it.
			JETime anRtsTxTime = calcTxTime(0, theMac.getDot11MacHeaderRTS_byte(),
					theMac.getPhy().getBasicPhyMode(theMpduRx.getPhyMode()));
			JETime remaining = ctsNavDuration(anRtsNav, theSIFS, anRtsTxTime);
			theMpduCtrl.setNAV(remaining.minus(theMac.getPhy().flightTimeTo(aDA)));
		} else {
			message("Station " + theMac.getMacAddress() +
					"generateCTS: backoff entity has pending CTS/ACK frame",
					10);
		}
	}

	private void generateAck() {
		if (theMpduCtrl == null) {
			int headerSize = theMac.getDot11MacHeaderACK_byte();
			theMpduCtrl = new JE802_11Mpdu(0, theMpduRx.getSA(), JE80211MpduType.ack, 0,
					0, headerSize, theAC, -1, null, null, null);
			theMpduCtrl.setTxTime(calcTxTime(0, theMac.getDot11MacHeaderACK_byte(),
					theMac.getPhy().getBasicPhyMode(theMpduRx.getPhyMode())));
			theMpduCtrl.setNAV(ackNavDuration(theMpduCtrl.getTxTime(),
					theMac.getPhy().getPLCPPreambleAndHeaderDuration()));
			JETime ordinaryNav = dataNavDuration(theMpduRx.getTxTime(),
					theMac.getPhy().getPLCPPreambleAndHeaderDuration(), theSIFS, theMpduCtrl.getTxTime())
					.plus(theMac.getPhy().flightTimeTo(theMpduRx.getSA()));
			if (theMpduRx.getNav().isLaterThan(ordinaryNav)) {
				JETime remaining = theMpduRx.getNav().minus(theMpduRx.getTxTime()).minus(theSIFS);
				if (remaining.isLaterThan(theMpduCtrl.getNav())) theMpduCtrl.setNAV(remaining);
			}
			theMpduCtrl.setSA(theMac.getMacAddress());
			theMpduCtrl.setPhyMode(theMac.getPhy().getBasicPhyMode(theMpduRx.getPhyMode()));
			// set seqno
			theMpduCtrl.setSeqNo(theMpduRx.getSeqNo());
			if (isLoggable(10)) {
				message("Station " + theMac.getMacAddress() + " sending ACK " + theMpduCtrl.getSeqNo() + " to Station "
						+ theMpduCtrl.getDA() + " on channel " + theMac.getPhy().getCurrentChannelId(), 10);
			}
		} else {
			error("Station " + theMac.getMacAddress() + " generateACK: backoff entity has pending CTS/ACK frame");
		}
	}

	// A reception wake-up must not retransmit a pending frame while its response
	// is still in flight. Restarting that timer can otherwise bypass retry limits
	// forever. Keep the original zero-flight-time scheduling unchanged.
	private boolean waitingForPropagationResponse() {
		return theTxTimeoutTimer.is_active() && theMpduData != null
				&& theMac.getPhy().flightTimeTo(theMpduData.getDA()).getTimeMs() > 0;
	}

	private boolean checkAndTxRTS(boolean IfsExpired) {
		if (waitingForPropagationResponse()) return false;
		if (theBackoffTimer.is_active()) {
			warning("Station " + theMac.getMacAddress() + " backoff still busy");
			return false;
		}
		if (theMpduRts == null) {
			return false; // no RTS to send
		}
		if (theMpduRts.isRts()) {
			if (IfsExpired && !txopContinuation) { // new contention, except inside a TXOP
				boolean busy = cca_busy();
				if (theBackoffTimer.is_paused() && !busy) {
					theBackoffTimer.resume(cca_busy()); // continue downcounting
				}
				if (theBackoffTimer.is_idle()) {
					theBackoffTimer.start(theCW, busy); // new backoff
				}
				return true;
			} // we are now at the end of the backoff
			if (!cca_busy()) {
				theTxState = txState.txRts;
				updateBackoffTimer();
				// CTS timeout.
				JETime aTimeout = responseTimeout(
						calcTxTime(0, theMac.getDot11MacHeaderRTS_byte(), theMpduRts.getPhyMode()),
						theSIFS,
						calcTxTime(0, theMac.getDot11MacHeaderCTS_byte(), theMpduRts.getPhyMode()),
						theSlotTime);
				tx(theMpduRts, aTimeout);
				return true; // RTS was sent (if no error occurred. But then we are in trouble anyway.)
			} else {
				if (txopContinuation) {
					endTxop();
					deferForIFS();
					return true;
				}
				return false;
			}
		} else {
			error("Station " + theMac.getMacAddress() + " has Mpdu of wrong subtype, expected "
					+ JE80211MpduType.rts);
			return false;
		}
	}

	private boolean checkAndTxCTRL() {

		if (theMpduCtrl == null) {
			return false; // no CTS or ACK to send
		}

		if (this.theTxState == txState.txData) {
			theMpduCtrl = null;
			return true; // currently transmitting already (can happen in hidden scenarios)
		}

		if (theMpduCtrl.isCts()) {
			theTxState = txState.txCts;
		} else if (theMpduCtrl.isAck()) {
			theTxState = txState.txAck;
		} else {
			error("Station " + theMac.getMacAddress() + " has Mpdu of wrong subtype, expected " + JE80211MpduType.ack + " or " + JE80211MpduType.cts);
		}
		tx(theMpduCtrl, /* no timeout for CTS or ACK: */ null);
		theMpduCtrl = null;
		return true;
	}

	private boolean checkAndTxDATA(boolean IfsExpired) {
		if (theMpduData != null && theMpduData.isBeacon() && theTxState == txState.txData) return false;
		if (waitingForPropagationResponse()) return false;
		if (theBackoffTimer.is_active()) {
			warning("Station " + theMac.getMacAddress() + " backoff still busy");
			return false;
		}
		if (theMpduData == null) {
			return false; // no DATA to send
		}
		boolean busy = cca_busy();
		if (theMpduData.isData() || theMpduData.isBeacon()) {
			if (IfsExpired && !txopContinuation && !theTxState.equals(txState.txRts)) {
				if (theBackoffTimer.is_paused() && !busy) {
					theBackoffTimer.resume(cca_busy()); // continue down counting
				}
				if (theBackoffTimer.is_idle()) {
					theBackoffTimer.start(theCW, busy); // new backoff
					this.updateBackoffTimer();
				}
				return true;
			}
			if (!busy) {
				theTxState = txState.txData;
				updateBackoffTimer();
				// ACK timeout.
				JETime aTimeout = responseTimeout(
						theMpduData.getTxTime(),
						theSIFS,
						calcTxTime(0, theMac.getDot11MacHeaderACK_byte(),
								theMac.getPhy().getBasicPhyMode(theMpduData.getPhyMode())),
						theSlotTime);
				stats.countTransmission(theMpduData.getFrameBodySize());
				this.tx(theMpduData, aTimeout);
				return true;
			} else {
				if (txopContinuation) {
					endTxop();
					deferForIFS();
					return true;
				}
				return false;
			}
		} else {
			error("Station " + theMac.getMacAddress() + " has Mpdu of wrong subtype, expected " + JE80211MpduType.data);
			return false;
		}
	}


	/**
	 * Adapter: pulls this station's PHY parameters and defers the actual
	 * arithmetic to {@link #transmissionDuration}.
	 */
	private JETime calcTxTime(int framebodysize, int headersize, JE802PhyMode aPhyMode) {
		return transmissionDuration(
				theMac.getPhy().getPLCPPreamble(),
				theMac.getPhy().getPLCPHeaderWithoutServiceField(),
				theMac.getPhy().getPLCPServiceField_bit(),
				theMac.getPhy().getSymbolDuration(),
				frameSizeBytes(framebodysize, headersize, theMac.getDot11MacFCS_byte(),
						theMac.isDot11WepEncr()),
				aPhyMode.getBitsPerSymbol());
	}

	private JETime calcTxTime(JE802_11Mpdu aMpdu) {
		int framebodysize = aMpdu.getFrameBodySize();
		int headersize = aMpdu.getHeaderSize();
		JE802PhyMode aPhyMode = aMpdu.getPhyMode();
		if (aMpdu.isBeacon()) {
			return transmissionDuration(theMac.getPhy().getPLCPPreamble(),
					theMac.getPhy().getPLCPHeaderWithoutServiceField(), theMac.getPhy().getPLCPServiceField_bit(),
					theMac.getPhy().getSymbolDuration(),
					frameSizeBytes(framebodysize, headersize, theMac.getDot11MacFCS_byte(), false),
					aPhyMode.getBitsPerSymbol());
		}
		return calcTxTime(framebodysize, headersize, aPhyMode);
	}

	public Integer getAC() {
		return theAC;
	}

	public JETime getAIFS() {
		return theAIFS;
	}

	public int getDot11EDCAAIFSN() {
		return dot11EDCAAIFSN;
	}

	public int getDot11EDCACWmax() {
		return dot11EDCACWmax;
	}

	public int getDot11EDCACWmin() {
		return dot11EDCACWmin;
	}

	public JETime getDot11EDCAMMSDULifeTime() {
		return dot11EDCAMMSDULifeTime;
	}

	/** Jemula priority order: AC 1 voice, 2 video, 3 best effort, 4 background. */
	static int defaultTxopLimit(int ac) {
		return switch (ac) {
			case 1 -> 1504;
			case 2 -> 3008;
			default -> 0;
		};
	}

	static String txopProblem(final int txopLimit) {
		return txopLimit < 0
				? "dot11EDCATXOPLimit must be nonnegative (microseconds); use 0 for one exchange." : null;
	}

	/** Show only acknowledged exchanges; a failed attempt never creates a shaded TXOP. */
	private void recordSuccessfulTxop(JE802_11Mpdu frame) {
		if (theUniqueGui == null || txopEnd == null) return;
		JETime duration = theUniqueEventScheduler.now().minus(txopStart);
		if (timelineTxop < 0) {
			timelineTxop = theUniqueGui.addTxop(txopStart, duration, theMac.getMacAddress(),
					frame.getDA(), theAC, theMac.getPhy().getCurrentChannelId());
		} else {
			theUniqueGui.updateTxop(timelineTxop, duration);
		}
	}

	private void endTxop() {
		timelineTxop = -1;
		txopStart = null;
		txopEnd = null;
		txopContinuation = false;
	}

	/** Full exchange at the sender, including every propagation leg and response. */
	private JETime exchangeDuration(JE802_11Mpdu frame, boolean includeRts) {
		JE802PhyMode basic = theMac.getPhy().getBasicPhyMode(frame.getPhyMode());
		JETime flight = theMac.getPhy().flightTimeTo(frame.getDA());
		JETime duration = calcTxTime(frame).plus(theSIFS)
				.plus(calcTxTime(0, theMac.getDot11MacHeaderACK_byte(), basic)).plus(flight.times(2));
		if (includeRts && needsRtsProtection(frame)) {
			duration = duration.plus(calcTxTime(0, theMac.getDot11MacHeaderRTS_byte(), basic))
					.plus(calcTxTime(0, theMac.getDot11MacHeaderCTS_byte(), basic))
					.plus(theSIFS.times(2)).plus(flight.times(2));
		}
		return duration;
	}

	/** Continue only a queued unicast to the same peer; never wait for new traffic. */
	private boolean continueTxop(int peer) {
		if (txopEnd == null || isShutDown) return false;
		discardExpiredFrames();
		JE802_11Mpdu next = theQueue.peek();
		if (next == null || next.getDA() != peer) return false;
		next.setPhyMode(theMac.getPhy().getCurrentPhyMode());
		JETime completion = theUniqueEventScheduler.now().plus(theSIFS).plus(exchangeDuration(next, true));
		if (completion.isLaterThan(txopEnd)) return false;
		txopContinuation = true;
		theLongRetryCnt = 0;
		theShortRetryCnt = 0;
		List<Object> parameters = new ArrayList<>();
		parameters.add(theQueue.dequeue());
		event_MPDUDeliv_req(new JEEvent("MPDUDeliv_req", this, theUniqueEventScheduler.now(), parameters));
		return true;
	}

	/** @return configured limit in microseconds; zero disables bursting. */
	public int getDot11EDCATXOPLimit() {
		return dot11EDCATXOPLimit;
	}

	public double getDot11EDCAPF() {
		return dot11EDCAPF;
	}

	public int getTheCollisionCnt() {
		return stats.getCollisions();
	}

	public int getQueueSize() {
		return theQueue.capacity();
	}

	public int getCurrentQueueSize() {
		return theQueue.size();
	}

	public JE802_11Mac getMac() {
		return theMac;
	}

	public void setMaxRetryCountShort(int aMaxRetryCountShort) {
		stats.setMaxShortRetries(aMaxRetryCountShort);
	}

	public int getMaxRetryCountShort() {
		return stats.getMaxShortRetries();
	}

	public void setMaxRetryCountLong(int aMaxRetryCountLong) {
		stats.setMaxLongRetries(aMaxRetryCountLong);
	}

	public int getMaxRetryCountLong() {
		return stats.getMaxLongRetries();
	}

	public void setAC(Integer anAC) {
		theAC = anAC;
	}

	public HashSet<Integer> getMacAddresses() {
		return this.theMacAddresses;
	}

	public void setDot11EDCAAIFSN(Integer dot11edcaaifsn) {
		if (dot11edcaaifsn < 1) {
			warning("Station " + theMac.getMacAddress() + " AIFSN < 1: " + dot11edcaaifsn);
			dot11edcaaifsn = 1;
		}
		dot11EDCAAIFSN = dot11edcaaifsn;
		theAIFS = arbitrationInterFrameSpace();
	}

	public void setDot11EDCACWmax(Integer dot11edcacWmax) {
		dot11EDCACWmax = dot11edcacWmax;
	}

	public void setDot11EDCACWmin(Integer dot11edcacWmin) {
		if (dot11edcacWmin < 1) {
			warning("Station " + theMac.getMacAddress() + " CWmin < 1: " + dot11edcacWmin);
			dot11edcacWmin = 1;
		}
		dot11EDCACWmin = dot11edcacWmin;
	}

	public void setDot11EDCAPF(Double dot11edcapf) {
		dot11EDCAPF = dot11edcapf;
	}

	public void setDot11EDCATXOPLimit(Integer dot11edcatxopLimit) {
		String problem = txopProblem(dot11edcatxopLimit);
		if (problem != null) throw new IllegalArgumentException(problem);
		endTxop();
		dot11EDCATXOPLimit = dot11edcatxopLimit;
	}

	public void setDot11EDCAMMSDULifeTime(JETime dot11edcammsduLifeTime) {
		dot11EDCAMMSDULifeTime = dot11edcammsduLifeTime;
	}

	@Override
	public String toString() {
		return "BE in Station " + theMac.getMacAddress() + " AC: " + theAC;
	}

	/**
	 * Empties this access category's transmit queue because the station is
	 * leaving the channel those frames were queued for.
	 *
	 * <p>Each data frame is handed back up as a {@code push_back_packet}
	 * rather than destroyed. The whole return path was already built and is
	 * still there - {@link JE802_11Mac} forwards the event to the station
	 * management entity, which forwards it to the channel manager, which
	 * re-inserts the packet at the FRONT of that channel's queue so it keeps
	 * its place. Only the first send, here, was missing: the original author
	 * had commented it out behind a TODO about it doing "something weird in
	 * the IP layer" on multi-hop paths, which left three quarters of a
	 * working mechanism wired up to nothing and made a channel switch
	 * silently destroy everything queued.
	 *
	 * <p>Control frames are deliberately not pushed back. An RTS, CTS or ACK
	 * is meaningless once the exchange it belonged to has been abandoned, and
	 * only data frames carry the IP payload the layer above needs to see -
	 * which is the most likely thing the author's TODO was about.
	 */
	public void discardQueue() {
		endTxop();
		final int queuedBefore = theQueue.size();
		int pushedBack = 0;
		while (!theQueue.isEmpty()) {
			JE802_11Mpdu queued = theQueue.dequeue();
			if (queued != null && queued.isData() && queued.getPayload() != null) {
				List<Object> pushBackParameters = new ArrayList<>();
				pushBackParameters.add(queued);
				pushBackParameters.add(theMac.getPhy().getCurrentChannelId());
				send(new JEEvent("push_back_packet", theMac, theUniqueEventScheduler.now(),
						pushBackParameters));
				pushedBack++;
			}
		}
		// Only what could not be handed back counts as a discard. The size has
		// to be taken before the drain above - reading it afterwards always
		// gives zero.
		stats.countDiscards(queuedBefore - pushedBack);
		theQueue.clear();
		// A local list rather than the inherited `parameterlist` field. That
		// field is aliased to the payload of whatever event is being handled
		// (event_MPDUReceive_ind does it), so clearing it to build a new
		// payload erases the delivered event's own - the exact mechanism that
		// corrupted a timer-held event in JE802TCPSender. It happens to be
		// harmless here, because this entity's timers are name-based and so
		// carry no payload to lose, but "harmless given today's timers" is a
		// worse guarantee than not doing it.
		List<Object> emptyQueueParameters = new ArrayList<>();
		emptyQueueParameters.add(theAC);
		send(new JEEvent("empty_queue_ind", theMac, theUniqueEventScheduler.now(), emptyQueueParameters));
	}

	public void setTheDiscardCnt(int aDiscardedCounter) {
		stats.setDiscarded(aDiscardedCounter);
	}

	public long getTheDiscardCnt() {
		return stats.getDiscarded();
	}

	public JETime getTime() {
		return theUniqueEventScheduler.now();
	}

	public JEEventScheduler getTheUniqueEventScheduler() {
		return theUniqueEventScheduler;
	}

	public Integer getLongRetryCount() {
		return theLongRetryCnt;
	}

	public Integer getShortRetryCount() {
		return theShortRetryCnt;
	}

	public boolean isShutDown() {
		return isShutDown;
	}

	public void setShutDown(boolean isShutDown) {
		if (isShutDown) endTxop();
		this.isShutDown = isShutDown;
	}

	public void shutDown() {
		endTxop();
		this.isShutDown = true;
	}

}
