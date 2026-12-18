/*
 * 
 * This is Jemula.
 *
 *    Copyright (c) Stefan Mangold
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

import emulator.JE802StatEval;
import gui.JE802TimelineSink;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Random;
import java.util.ArrayList;

import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;

import kernel.JEEvent;
import kernel.JEEventScheduler;
import kernel.JETime;
import layer0_medium.JEWirelessMedium;
import layer1_80211Phy.JE802_11Phy;
import layer1_802Phy.JE802Phy;
import layer2_802Mac.JE802_Mac;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * The 802.11 MAC layer for one station: owns one {@link JE802_11BackoffEntity}
 * per access category (EDCA), dispatches PHY/MLME events to the right one,
 * and coordinates channel switching. {@link JE802_11Mlme}'s reflectively-
 * loaded algorithm plugins act on this class's stations via
 * {@link JE802_11MacAlgorithm}; the individual per-AC CSMA/CA state machines
 * live in {@link JE802_11BackoffEntity}, not here.
 */
public final class JE802_11Mac extends JE802_Mac {

	private int dot11BroadcastAddress;

	private int dot11RTSThreshold;

	private int dot11ShortRetryLimit;

	private int dot11LongRetryLimit;

	private int dot11MacHeaderRTS_byte;

	@SuppressWarnings("unused")
	/**
	 * Parsed, and <b>read by nothing</b>: this simulator does not fragment.
	 * Frames go on the air whole whatever their size.
	 *
	 * <p>Worth saying loudly because the scenarios make it look exercised -
	 * every one sets {@code dot11FragmentationThreshold="512"} while sending
	 * 1500-byte data frames, so a reader would expect each of those to become
	 * three fragments with their own ACKs. They do not, and the difference is
	 * not cosmetic: fragmentation changes airtime, collision exposure and the
	 * cost of a retransmission.
	 *
	 * <p>There is no fragmentation logic anywhere in either source tree - not
	 * under another name, not partially. Implementing it means fragment
	 * numbering, per-fragment acknowledgement and burst timing, which is a
	 * modelling change rather than a gap to fill, so it is recorded in
	 * {@code _project/notes/correctness-defects-and-fixes.md} instead.
	 */
	private int dot11FragmentationThreshold;

	@SuppressWarnings("unused")
	/**
	 * Parsed, and read by nothing - but no longer because queue aging is
	 * missing. This is the DCF-level MSDU lifetime; every station in this
	 * simulator is EDCA, with one transmit queue per access category, and the
	 * per-AC {@code dot11EDCAMSDULifetime} is what governs those queues. That
	 * one is enforced as of 2026-09-16
	 * ({@code JE802_11BackoffEntity.discardExpiredFrames}).
	 *
	 * <p>So this attribute is superseded rather than unimplemented. It is kept
	 * because the DTD requires it and every scenario sets it; it would only
	 * become meaningful if a non-EDCA path were added.
	 */
	private int dot11MaxTransmitMSDULifetime;

	@SuppressWarnings("unused")
	/**
	 * Parsed, and read by nothing - there is no receive-side reassembly
	 * timeout because there is no reassembly, and there is no reassembly
	 * because there is no fragmentation. Its meaning is downstream of
	 * {@link #dot11FragmentationThreshold}, which this simulator rejects any
	 * request to enable, so this attribute cannot become live before that one
	 * does.
	 */
	private int dot11MaxReceiveLifetime;

	private boolean dot11WepEncr;

	private int dot11MacAddress4_byte;

	private int dot11MacFCS_byte;

	private int dot11MacHeaderACK_byte;

	private int dot11MacHeaderCTS_byte;

	private int dot11MacHeaderDATA_byte;

	private JE802_11Vch theVch;

	private JE802_11Mlme theMlme;

	private final Map<Integer, JE802_11BackoffEntity> backoffEntityMap;

	private boolean isFixed;

	private JE802Phy thePhy;

	/**
	 * @param aTopLevelNode
	 * @param aPhy
	 * @throws XPathExpressionException
	 */
	public JE802_11Mac(final JEEventScheduler aScheduler,
			final JE802StatEval statEval, final Random aGenerator,
			final JE802TimelineSink aGui, final JEWirelessMedium aChannel,
			final Node aTopLevelNode, final int smeHandlerId, JE802Phy aPhy)
					throws XPathExpressionException {

		super(aScheduler, statEval, aGenerator, aGui, smeHandlerId);
		// TreeMap: this map is iterated to fan events out to the access
		// categories, so its order decides the order of events queued at the
		// same instant - which the scheduler then delivers FIFO. Ascending
		// access-category order is both specified and meaningful (AC 0 is the
		// highest priority), where HashMap order was neither.
		this.backoffEntityMap = new TreeMap<>();

		if (aTopLevelNode.getNodeName().equals("JE80211MAC")) {
			this.message("JE80211MAC XML definition " + aTopLevelNode.getNodeName() + " found.", 1);

			this.thePhy = aPhy;

			XPath xpath = XPathFactory.newInstance().newXPath();
			Element macNode = (Element) aTopLevelNode;
			Element mibNode = (Element) xpath.evaluate("MIB802.11-1999", aTopLevelNode, XPathConstants.NODE);

			this.theMacAddress = Integer.valueOf(
					mibNode.getAttribute("dot11MACAddress"));
			this.dot11BroadcastAddress = Integer.valueOf(
					mibNode.getAttribute("dot11BroadcastAddress"));
			this.dot11RTSThreshold = Integer.valueOf(
					mibNode.getAttribute("dot11RTSThreshold"));
			this.dot11ShortRetryLimit = Integer.valueOf(
					mibNode.getAttribute("dot11ShortRetryLimit"));
			this.dot11LongRetryLimit = Integer.valueOf(
					mibNode.getAttribute("dot11LongRetryLimit"));
			this.dot11FragmentationThreshold = Integer.valueOf(
					mibNode.getAttribute("dot11FragmentationThreshold"));
			String fragmentationProblem = fragmentationProblem(this.dot11FragmentationThreshold);
			if (fragmentationProblem != null) {
				this.error(fragmentationProblem);
			}
			this.dot11MaxTransmitMSDULifetime = Integer.valueOf(
					mibNode.getAttribute("dot11MaxTransmitMSDULifetime"));
			this.dot11MaxReceiveLifetime = Integer.valueOf(
					mibNode.getAttribute("dot11MaxReceiveLifetime"));

			// some times and settings
			this.dot11WepEncr = Boolean.valueOf(
					macNode.getAttribute("dot11WepEncryption"));
			this.dot11MacAddress4_byte = Integer.valueOf(
					macNode.getAttribute("dot11MacAddress4_byte"));
			this.dot11MacFCS_byte = Integer.valueOf(
					macNode.getAttribute("dot11MacFCS_byte"));
			this.dot11MacHeaderACK_byte = Integer.valueOf(
					macNode.getAttribute("dot11MacHeaderACK_byte"));
			this.dot11MacHeaderCTS_byte = Integer.valueOf(
					macNode.getAttribute("dot11MacHeaderCTS_byte"));
			this.dot11MacHeaderDATA_byte = Integer.valueOf(
					macNode.getAttribute("dot11MacHeaderDATA_byte"));
			this.dot11MacHeaderRTS_byte = Integer.valueOf(
					macNode.getAttribute("dot11MacHeaderRTS_byte"));

			String isFixedStr = macNode.getAttribute("isFixed");
			if (!isFixedStr.isEmpty()) {
				isFixed = Boolean.valueOf(isFixedStr);
			}

			// create virtual collision handler
			this.theVch = new JE802_11Vch(aScheduler, aGenerator,
					this.getPhy(), this);
			this.send(new JEEvent("start_req", this.theVch,
					this.theUniqueEventScheduler.now()));

			// create backoff entities
			NodeList baList = (NodeList) xpath.evaluate("JE802BackoffEntity", aTopLevelNode, XPathConstants.NODESET);
			for (int i = 0; i < baList.getLength(); i++) {
				Node baNode = baList.item(i);
				JE802_11BackoffEntity aNewBE = new JE802_11BackoffEntity(
						aScheduler, aGenerator, aGui, baNode, this, this.theVch);
				this.backoffEntityMap.put(aNewBE.getAC(), aNewBE);
			}
			if (baList.getLength() < 1) {
				error("at least one backoff entity per station is required for data reception.");
			}

			// create MAC layer management entity MLME
			Node mlmeNode = (Node) xpath.evaluate("JE802Mlme",
					aTopLevelNode, XPathConstants.NODE);
			this.theMlme = new JE802_11Mlme(aScheduler, aGenerator,
					new ArrayList<>(
							this.backoffEntityMap.values()), this, mlmeNode);
			this.send(new JEEvent("start_req", this.theMlme,
					this.theUniqueEventScheduler.now()));
		} else {
			error("JE80211MAC XML messed up, dude");
		}
	}

	/** Dedicated AC 0 queue: PIFS, fixed CW, no TXOP. Never created when disabled. */
	public void configureBeaconQueue(Element sme, int cw) {
		if (backoffEntityMap.containsKey(0)) throw new IllegalArgumentException("AC 0 is reserved for beacons");
		var doc = sme.getOwnerDocument();
		Element definition = doc.createElement("JE802BackoffEntity");
		definition.setAttribute("AC", "0");
		definition.setAttribute("queuesize", "1");
		Element mib = doc.createElement("MIB802.11e");
		definition.appendChild(mib);
		mib.setAttribute("dot11EDCAAIFSN", "1");
		mib.setAttribute("dot11EDCACWmin", String.valueOf(cw));
		mib.setAttribute("dot11EDCACWmax", String.valueOf(cw));
		mib.setAttribute("dot11EDCAPF", "1");
		mib.setAttribute("dot11EDCAMSDULifetime", "2147483647");
		mib.setAttribute("dot11EDCATXOPLimit", "0");
		try {
			backoffEntityMap.put(0, new JE802_11BackoffEntity(theUniqueEventScheduler,
					theUniqueRandomGenerator, theUniqueGui, definition, this, theVch));
		} catch (XPathExpressionException failure) {
			throw new IllegalArgumentException("Cannot configure AP beacon queue", failure);
		}
	}

	public boolean isBeaconAccessBusy() {
		return backoffEntityMap.containsKey(0) && currentTransmissionEnd.isLaterThan(theUniqueEventScheduler.now());
	}

	public void checkQueueSize(final int queueSize) {
		for (JE802_11BackoffEntity be : this.backoffEntityMap.values()) {
			if (be != null && be.getAC() != 0) {
				if (queueSize > be.getQueueSize()) {
					warning("TCP buffer size bigger than backoff entity queue size at Station"
							+ this.theMacAddress + "AC" + be.getAC());
				}
			}

		}
	}

	@Override
	public void event_handler(final JEEvent anEvent) {

		JETime now = anEvent.getScheduledTime();
		String anEventName = anEvent.getName();

		if (isLoggable(10)) {
			this.message("MAC at Station " + this.theMacAddress + " on Channel "
					+ this.thePhy.getCurrentChannelId() + " received event '"
					+ anEventName + "'", 10);
		}

		if (this.theState == state.idle) {

			if (anEventName.equals("stop_req")) {
				// ignore;

			} else if (anEventName.equals("start_req")) {
				this.theState = state.active;
			} else {
				error("undefined event '" + anEventName + "' in state "
						+ this.theState.toString());
			}

		} else if (this.theState == state.active) {

			if (anEventName.equals("PHY_RxEnd_ind")) {
				handlePhyRxEndInd(anEvent, now);
			} else if (anEventName.equals("PHY_SyncStart_ind")) {
				handlePhySyncStartInd(anEventName, now);
			} else if (anEventName.equals("PHY_RxStart_ind")) {
				handlePhyRxStartInd(anEvent, now);
			} else if (anEventName.equals("MSDU_delivered_ind")) {
				handleMsduDeliveredInd(anEvent, anEventName, now);
			} else if (anEventName.equals("MSDU_discarded_ind")) {
				handleMsduDiscardedInd(anEvent, now);
			} else if (anEventName.equals("empty_queue_ind")) {
				handleEmptyQueueInd(anEvent, anEventName, now);
			} else if (anEventName.equals("beacon_req")) {
				var queue = backoffEntityMap.get(0);
				if (queue == null) error("Beacon requested without an AP beacon queue");
				send(new JEEvent("MPDUDeliv_req", queue, now, anEvent.getParameterList()));
			} else if (anEventName.equals("MSDUDeliv_req")) {
				handleMsduDelivReq(anEvent);
			} else if (anEventName.equals("packet_exiting_system_ind")) {
				handlePacketExitingSystemInd(anEvent, now);
			} else if (anEventName.equals("Channel_Switch_req")) {
				handleChannelSwitchReq(anEvent, now);
			} else if (anEventName.equals("broadcast_sent")) {
				handleBroadcastSent(anEvent);
			} else if (anEventName.equals("PHY_TxEnd_ind")) {
				handlePhyTxEndInd(anEvent, anEventName, now);
			} else if (anEventName.equals("VCH_TxStart_ind")) {
				handleVchTxStartInd(anEvent, now);
			} else if (anEventName.equals("packet_forward")) {
				this.send(new JEEvent("packet_forward", this.smeHandlerId, now,
						anEvent.getParameterList()));
			} else if (anEventName.equals("groupForwardEvent")) {
				handleGroupForwardEvent(anEvent);
			} else if (anEventName.equals("start_req")) {
				// ignore
			} else if (anEventName.equals("stop_req")) {
				this.theState = state.idle;
			} else if (anEventName.equals("push_back_packet")) {
				this.send(new JEEvent("push_back_packet", smeHandlerId, now,
						anEvent.getParameterList()));
			} else if (anEventName.equals("PHY_location_update_req")) {
				this.send(new JEEvent("PHY_location_update_req", this.getPhy(), now));

			} else {
				error("undefined event '" + anEventName + "' in state "
						+ this.theState.toString());
			}
		}
	}

	// send this event to all backoff entities
	private void handlePhyRxEndInd(JEEvent anEvent, JETime now) {
		var received = anEvent.getParameterList().get(0);
		if (received instanceof JE802_11Mpdu frame && frame.isBeacon()) {
			send(new JEEvent("beacon_received", smeHandlerId, now, anEvent.getParameterList()));
		}
		for (JE802_11BackoffEntity aBE : this.backoffEntityMap.values()) {
			this.send(new JEEvent("PHY_RxEnd_ind", aBE, now, anEvent.getParameterList()));
		}
	}

	// inform all backoff entities that we are starting to receive something
	private void handlePhySyncStartInd(String anEventName, JETime now) {
		for (JE802_11BackoffEntity aBE : this.backoffEntityMap.values()) {
			this.send(new JEEvent(anEventName, aBE, now));
		}
	}

	@SuppressWarnings("unchecked")
	private void handlePhyRxStartInd(JEEvent anEvent, JETime now) {
		this.parameterlist = anEvent.getParameterList();
		Integer anAc = (Integer) this.parameterlist.get(1);
		if (anAc == 0) {
			for (var queue : backoffEntityMap.values()) {
				send(new JEEvent("MPDUReceive_ind", queue, now, this.parameterlist));
			}
			return;
		}

		Integer aWinningBeId = this.theVch.getTransmitterId();
		JE802_11BackoffEntity aTargetBe;

		if (aWinningBeId == null) { // no Mpdu was sent before, just
			// send the packet to the BE for CTS
			// or ACK if the BE with the
			// respective AC does not exist,
			// create it!
			aTargetBe = this.backoffEntityMap.get(anAc);
			if (aTargetBe == null) {
				try {
					aTargetBe = new JE802_11BackoffEntity(
							this.theUniqueEventScheduler,
							this.theUniqueRandomGenerator,
							this.theUniqueGui, null, this, this.theVch);
					aTargetBe.setAC(anAc);
					this.backoffEntityMap.put(anAc, aTargetBe);
					this.send("start_req", aTargetBe);
				} catch (XPathExpressionException e) {
					// aTargetBe stays null here, and the very next statement
					// dereferences it - so this printed one stack trace and
					// then threw a second, unrelated-looking NPE. Report the
					// real cause instead.
					this.error("Backoff entity for access category " + anAc + " could not be created.", e);
				}
			}
			this.send(new JEEvent("MPDUReceive_ind", aTargetBe
					.getHandlerId(), now, this.parameterlist));

			// for the purpose of virtual CS for the backoff entities
			for (JE802_11BackoffEntity aBE : this.backoffEntityMap
					.values()) {
				if (aBE.getAC() != anAc) {
					this.send(new JEEvent("MPDUReceive_ind", aBE, now,
							this.parameterlist));
				}
			}
		} else {
			// one BE sent something before
			this.send(new JEEvent("MPDUReceive_ind", aWinningBeId, now,
					this.parameterlist));

			// for the purpose of virtual CS for the backoff entities,
			// except the winner
			for (JE802_11BackoffEntity aBE : this.backoffEntityMap
					.values()) {
				if (aBE.getHandlerId() != aWinningBeId) {
					this.send(new JEEvent("MPDUReceive_ind", aBE, now,
							this.parameterlist));
				}
			}
			this.theVch.setTransmitterId(null);
		}
	}

	// each time a packet is successfully delivered, we update the etx
	private void handleMsduDeliveredInd(JEEvent anEvent, String anEventName, JETime now) {
		JE802_11Mpdu aMpdu = (JE802_11Mpdu) anEvent.getParameterList()
				.get(0);
		Integer mpduDA = aMpdu.getDA();
		int retried = (Integer) anEvent.getParameterList().get(1);
		List<Object> parameterList = new ArrayList<>();
		parameterList.add(retried);
		parameterList.add(mpduDA);
		parameterList.add(this.thePhy.getCurrentChannelId());
		this.send(new JEEvent(anEventName, this.smeHandlerId, now,
				parameterList));
	}

	private void handleMsduDiscardedInd(JEEvent anEvent, JETime now) {
		if (anEvent.getParameterList().get(0) instanceof JE802_11Mpdu frame && frame.isBeacon()) return;
		boolean queueFull = (Boolean) anEvent.getParameterList().get(1);

		// the ip layer is only interested in packets discarded because
		// of too many retries
		if (!queueFull) {
			JE802_11Mpdu aMpdu = (JE802_11Mpdu) anEvent
					.getParameterList().get(0);
			List<Object> parameterList = new ArrayList<>();
			Integer retries = 0;
			if (anEvent.getParameterList().size() > 2) {
				retries = (Integer) anEvent.getParameterList().get(2);
			}
			parameterList.add(aMpdu);
			parameterList.add(retries);
			parameterList.add(this.thePhy.getCurrentChannelId());
			this.send(new JEEvent(anEvent.getName(), this.smeHandlerId,
					now, parameterList));
		}
	}

	// forward empty queue to ipLayer
	private void handleEmptyQueueInd(JEEvent anEvent, String anEventName, JETime now) {
		if (((Integer) anEvent.getParameterList().get(0)) == 0) return;
		this.parameterlist = anEvent.getParameterList();
		this.parameterlist.add(this.thePhy.getCurrentChannelId());
		this.send(new JEEvent(anEventName, this.smeHandlerId, now,
				this.parameterlist));
	}

	@SuppressWarnings("unchecked")
	private void handleMsduDelivReq(JEEvent anEvent) {
		this.parameterlist = anEvent.getParameterList();
		int anAC = (Integer) this.parameterlist.get(1);
		ArrayList<JE802HopInfo> hopAddresses = (ArrayList<JE802HopInfo>) this.parameterlist
				.get(2);
		// remove first hop address because its already set as
		// destination address.
		hopAddresses.remove(0);

		// forward request to backoff entity
		JE802_11BackoffEntity aBE = this.backoffEntityMap.get(anAC);
		anEvent.setTargetHandlerId(aBE.getHandlerId());
		this.send(anEvent);
	}

	private void handlePacketExitingSystemInd(JEEvent anEvent, JETime now) {
		JE802_11Mpdu aMpdu = (JE802_11Mpdu) anEvent.getParameterList()
				.get(0);
		if (aMpdu.getDA() != dot11BroadcastAddress && aMpdu.isData()
				&& aMpdu.getPayload().getPayload() != null) {
			statEval.recordPhyMode(aMpdu.getSA(), this.theMacAddress,
					now, aMpdu.getPhyMode());
		}
		anEvent.getParameterList().add(this.thePhy.getCurrentChannelId());
		this.send(new JEEvent("packet_exiting_system_ind",
				this.smeHandlerId, this.theUniqueEventScheduler.now(),
				anEvent.getParameterList()));
	}

	private void handleChannelSwitchReq(JEEvent anEvent, JETime now) {
		for (JE802_11BackoffEntity be : this.backoffEntityMap.values()) {
			if (be != null) {
				be.discardQueue();
			}
		}
		JETime switchTime;
		if (currentTransmissionEnd.isLaterThan(now)) {
			switchTime = currentTransmissionEnd;
		} else {
			switchTime = now;
		}
		this.send(new JEEvent("PHY_ChannelSwitch_req", this.thePhy
				.getHandlerId(), switchTime, anEvent.getParameterList()));
	}

	private void handleBroadcastSent(JEEvent anEvent) {
		var beaconQueue = backoffEntityMap.get(0);
		if (beaconQueue != null && anEvent.getSourceHandlerId().equals(beaconQueue.getHandlerId())) return;
		List<Object> parameterList = new ArrayList<>();
		parameterList.add(this.thePhy.getCurrentChannelId());
		this.send(new JEEvent("broadcast_sent", this.smeHandlerId,
				anEvent.getScheduledTime(), parameterList));
	}

	private void handlePhyTxEndInd(JEEvent anEvent, String anEventName, JETime now) {
		this.parameterlist = anEvent.getParameterList();
		Integer anAc = (Integer) this.parameterlist.get(0);
		this.send(new JEEvent(anEventName, this.backoffEntityMap
				.get(anAc), now));
		for (var queue : backoffEntityMap.values()) {
			if (!queue.getAC().equals(anAc) && (anAc == 0 || queue.getAC() == 0)) {
				send(new JEEvent("PHY_RxEnd_ind", queue, now,
						new ArrayList<>(java.util.Collections.singletonList(null))));
			}
		}
	}

	// one backoff entity transmits. If there are others, send the frame to
	// them, so they behave as if a real collision occurred.
	private void handleVchTxStartInd(JEEvent anEvent, JETime now) {
		this.parameterlist = anEvent.getParameterList();
		JE802_11Mpdu anMpdu = ((JE802_11Mpdu) this.parameterlist
				.get(0)).clone();
		Integer aWinningBeId = this.theVch.getTransmitterId();
		this.currentTransmissionEnd = now.plus(anMpdu.getTxTime());
		if (aWinningBeId != null) {
			// one BE sent something before
			this.parameterlist.clear();
			this.parameterlist.add(anMpdu);
			// for the purpose of virtual CS for the backoff
			// entities, except the winner
			for (JE802_11BackoffEntity aBE : this.backoffEntityMap
					.values()) {
				if (aBE.getHandlerId() != aWinningBeId) {
					if (aBE.getAC() == 0) send(new JEEvent("virtual_collision_ind", aBE, now));
					this.parameterlist.clear();
					this.parameterlist.add(anMpdu.getDA());
					this.parameterlist.add(anMpdu.getAC());
					this.parameterlist.add(anMpdu.getNav());
					this.send(new JEEvent("MPDUReceive_ind", aBE,
							now.plus(this.getPhy()
									.getPLCPPreambleAndHeaderDuration()),
									this.parameterlist));
				}
			}
			this.theVch.setTransmitterId(null);
		}
		// else: there is no winner, because there was no internal virtual collision.
	}

	@SuppressWarnings("unchecked")
	private void handleGroupForwardEvent(JEEvent anEvent) {
		this.parameterlist = anEvent.getParameterList();
		ArrayList<JE802HopInfo> hops = (ArrayList<JE802HopInfo>) this.parameterlist
				.get(2);
		if (hops != null) {
			this.parameterlist.set(0, hops.get(0));
			JEEvent newPacketEvent = new JEEvent("MSDUDeliv_req",
					getHandlerId(), this.theUniqueEventScheduler.now(),
					this.parameterlist);
			this.send(newPacketEvent);
		}
	}

	public int getDot11BroadcastAddress() {
		return this.dot11BroadcastAddress;
	}

	public int getDot11LongRetryLimit() {
		return this.dot11LongRetryLimit;
	}

	public int getDot11MacAddress4_byte() {
		return this.dot11MacAddress4_byte;
	}

	public int getDot11MacFCS_byte() {
		return this.dot11MacFCS_byte;
	}

	public int getDot11MacHeaderACK_byte() {
		return this.dot11MacHeaderACK_byte;
	}

	public int getDot11MacHeaderCTS_byte() {
		return this.dot11MacHeaderCTS_byte;
	}

	public int getDot11MacHeaderDATA_byte() {
		return this.dot11MacHeaderDATA_byte;
	}

	public int getDot11MacHeaderRTS_byte() {
		return this.dot11MacHeaderRTS_byte;
	}

	public int getDot11RTSThreshold() {
		return this.dot11RTSThreshold;
	}

	public int getDot11ShortRetryLimit() {
		return this.dot11ShortRetryLimit;
	}

	public JE802_11Phy getPhy() {
		return (JE802_11Phy) this.thePhy;
	}

	/**
	 * The value of {@code dot11FragmentationThreshold} that means "do not
	 * fragment" - 802.11's maximum, one octet above the largest MSDU.
	 */
	static final int NO_FRAGMENTATION = 2346;

	/**
	 * Rejects a scenario that asks for fragmentation, because this simulator
	 * does not fragment.
	 *
	 * <p>Silence would be the worse answer, and it is what used to happen.
	 * Every scenario in this tree shipped {@code
	 * dot11FragmentationThreshold="512"} against 1500-byte data frames, so a
	 * reader had every reason to expect each of those to go out as three
	 * fragments with their own acknowledgements. They went out whole, and the
	 * difference is not cosmetic - fragmenting changes airtime, collision
	 * exposure and the cost of every retransmission. Nothing said so.
	 *
	 * <p>Two things changed together, and neither works without the other:
	 * the scenarios now declare {@link #NO_FRAGMENTATION}, which is what this
	 * simulator actually does, and asking for anything smaller now stops the
	 * run instead of quietly ignoring it. That is the same trade this project
	 * has made for a missing algorithm class, an unknown traffic type and an
	 * inconsistent PHY-mode table: a scenario that cannot be simulated as
	 * written should fail, not produce plausible numbers for a different
	 * configuration.
	 *
	 * @param threshold the configured {@code dot11FragmentationThreshold}
	 * @return a message naming the problem, or {@code null} if the scenario
	 *         is asking for behaviour this simulator has
	 */
	static String fragmentationProblem(final int threshold) {
		if (threshold >= NO_FRAGMENTATION) {
			return null;
		}
		return "dot11FragmentationThreshold is " + threshold + ", which asks for frames"
				+ " larger than that to be fragmented - and this simulator does not"
				+ " implement fragmentation, so they would be sent whole and every"
				+ " airtime, collision and retransmission figure would describe a"
				+ " different configuration from the one written down. Set it to "
				+ NO_FRAGMENTATION + " (802.11's \"do not fragment\" value), which is"
				+ " what the model actually does.";
	}

	public boolean isDot11WepEncr() {
		return this.dot11WepEncr;
	}

	@Override
	public String toString() {
		return "MacAddress: " + this.theMacAddress;
	}

	public boolean isFixedChannel() {
		return isFixed;
	}

	public JE802_11Mlme getMlme() {
		return this.theMlme;
	}

	public JE802_11BackoffEntity getBackoffEntity(int ac) {
		return this.backoffEntityMap.get(ac);
	}

	public void setPhy(JE802Phy aPhy) {
		this.thePhy = aPhy;
	}

}