/*
 * 
 * This is Jemula.
 *
 *    Copyright (c) 2009 Stefan Mangold, Fabian Dreier, Stefan Schmid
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

package layer1_80211Phy;

import emulator.JE802StatEval;
import gui.JE802TimelineSink;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;
import kernel.JEEvent;
import kernel.JEEventScheduler;
import kernel.JETime;
import layer0_medium.JEWirelessChannel;
import layer0_medium.JEWirelessMedium;
import layer1_802Phy.JE802Phy;
import layer1_802Phy.JE802PhyMode;
import layer1_802Phy.JE802Ppdu;
import layer2_80211Mac.JE802_11Mac;
import layer2_80211Mac.JE802_11Mpdu;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * The 802.11 physical layer for one station: the boundary between a
 * station's MAC and the shared {@link layer0_medium.JEWirelessMedium}.
 *
 * <p>Its job in the event flow is narrow but central. Downward, it accepts
 * {@code PHY_TxStart_req} from the MAC and hands the resulting PPDU to the
 * medium. Upward, it receives {@code MEDIUM_RxStart_ind} /
 * {@code MEDIUM_RxEnd_ind} as other stations' transmissions begin and end,
 * and reports carrier state back to the MAC. It also handles channel
 * switching ({@code PHY_ChannelSwitch_req}) and position updates
 * ({@code PHY_location_update_req/ind}), the latter being what makes a
 * mobile station's path loss change over time.
 *
 * <p>{@code isCcaBusy()} is the clear-channel assessment the MAC's backoff
 * countdown depends on: it asks the medium for the current noise plus
 * interference and compares it against this station's busy threshold. It
 * is called extremely often and sits directly in the simulation's hot path,
 * so changes here should be profiled rather than reasoned about.
 *
 * <p>Transmit power and PHY mode are mutable at runtime (a scenario's
 * pluggable algorithm may adapt them), and changes are annotated onto the
 * live GUI timeline via {@code reportPropertyChangeToGui} - dispatched onto
 * the Swing thread, unlike the older direct GUI writes elsewhere.
 */
public class JE802_11Phy extends JE802Phy {
    private JE802Capture capture;
    private final java.util.List<JEEvent> pendingPowerStarts = new ArrayList<>();


	private JETime aSlotTime;

	private JETime SIFS;

	private JETime SymbolDuration;

	private int PLCPTail_bit;

	private int PLCPServiceField_bit;

	private JETime PLCPHeaderWithoutServiceField;

	private JETime PLCPPreamble;

	/**
	 * How long after a frame starts on the air the receiver has finished
	 * decoding its PLCP header: <b>preamble + header</b>, not the header
	 * alone (16us + 4us = 20us with the 802.11a values every scenario in
	 * this tree uses). Derived, not read from the XML.
	 *
	 * <p>This is the single most reused timing quantity in the MAC and the
	 * reason the name spells out both parts. It is the instant
	 * {@code PHY_SyncEnd_ind} fires, hence the instant a receiver starts its
	 * NAV timer, and therefore the origin every NAV in the simulator is
	 * measured from: a NAV covers the remainder of its own frame plus
	 * everything after it, which is why each NAV formula in
	 * {@code JE802_11BackoffEntity} begins by subtracting this value.
	 *
	 * <p>Reading it as the header alone understates it by one preamble,
	 * 16us. That is not hypothetical: this project shipped a CTS NAV that
	 * was 12us short from misreading this same convention, which let a
	 * hidden terminal transmit into the ACK it was meant to defer for. The
	 * convention was written down at the time - in another class in another
	 * layer. It is written here too now, at the definition.
	 *
	 * <p>Do not confuse it with {@link #getPLCPHeaderWithoutServiceField()},
	 * which really is the header alone and is what frame *airtime* is built
	 * from. The two differ by exactly one preamble and both are JETimes, so
	 * nothing but the name stops them being swapped.
	 */
	private JETime PLCPPreambleAndHeaderDuration;

	public JE802_11Phy(JEEventScheduler aScheduler, JE802StatEval statEval,
			Random aGenerator, JEWirelessMedium aChannel, JE802TimelineSink aGui,
			Node aTopLevelNode) throws XPathExpressionException {

		super(aScheduler, statEval, aGenerator, aChannel, aGui, aTopLevelNode);

		Element phyElem = (Element) aTopLevelNode;

		if (phyElem.getTagName().equals("JE80211PHY")) {

			XPath xpath = XPathFactory.newInstance().newXPath();

			// mib
			Element mibElem = (Element) xpath.evaluate("MIB802.11abgn",
					phyElem, XPathConstants.NODE);
			if (mibElem != null) {
				this.aSlotTime = new JETime(Double.valueOf(mibElem.getAttribute("aSlotTime")));
				this.SIFS = new JETime(Double.valueOf(mibElem.getAttribute("SIFS")));
				this.theTxPower_dBm = Double.valueOf(mibElem.getAttribute("dot11CurrentTransmitPowerLevel_dBm"));
				this.theTxPower_mW = Math.pow(10,(theTxPower_dBm) / 10);
				this.theChannelId = Integer.valueOf(mibElem.getAttribute("dot11CurrentChannelNumber"));
			} else {
				this.error("No MIB802.11abgn definition found !!!");
			}

			this.SymbolDuration = new JETime(Double.valueOf(phyElem.getAttribute("SymbolDuration_ms")));
			this.PLCPTail_bit = Integer.valueOf(phyElem.getAttribute("PLCPTail_bit"));
			this.PLCPServiceField_bit = Integer.valueOf(phyElem.getAttribute("PLCPServiceField_bit"));
			this.PLCPHeaderWithoutServiceField = new JETime(Double.valueOf(phyElem.getAttribute("PLCPHeaderWithoutServiceField_ms")));
			this.PLCPPreamble = new JETime(Double.valueOf(phyElem.getAttribute("PLCPPreamble_ms")));
			this.PLCPPreambleAndHeaderDuration = this.PLCPPreamble.plus(PLCPHeaderWithoutServiceField);
			this.theNoiseFloor_dB = Double.valueOf(phyElem.getAttribute("noiseFloor_dB")); 
			String busyThresholdStr = phyElem.getAttribute("channelBusyThreshold_dBm");
			if (!busyThresholdStr.isEmpty()) {
				this.theBusyThreshold_dBm = Double.valueOf(busyThresholdStr);
			} else {
				this.warning("missing attribute \"channelBusyThreshold_dBm\", using default -82.");
				this.theBusyThreshold_dBm = -82.0;
			}
            detectionThresholdDbm = finiteAttribute(phyElem, "rxDetectionThreshold_dBm", theBusyThreshold_dBm);
            double syncDb = finiteAttribute(phyElem, "rxSyncThreshold_dB", 4);
            double marginDb = finiteAttribute(phyElem, "captureMargin_dB", 5);
            double windowMs = finiteAttribute(phyElem, "captureWindow_ms",
                    Math.min(0.016, PLCPPreamble.getTimeMs()));
            if (windowMs < 0 || windowMs > PLCPPreamble.getTimeMs()) {
                throw new IllegalArgumentException("captureWindow_ms must be between zero and the preamble duration");
            }
            capture = new JE802Capture(detectionThresholdDbm, syncDb, marginDb, new JETime(windowMs).getTime());

		} else {
			this.error("Construction of JE802Phy did not receive JE802Phy xml node");
		}

	}

    private static double finiteAttribute(Element element, String name, double fallback) {
        double value = element.hasAttribute(name) ? Double.parseDouble(element.getAttribute(name)) : fallback;
        if (!Double.isFinite(value)) throw new IllegalArgumentException(name + " must be finite");
        return value;
    }

    private void powerStart(JEEvent event, JETime now) {
        var packet = (JE802Ppdu) event.getParameterList().get(0);
        statEval.recordPowerRx(theMac.getMacAddress(), getHandlerId(), now, packet.getMpdu().getTxTime());
        pendingPowerStarts.add(event);
        theUniqueEventScheduler.deferAtCurrentTime(layer1_802Phy.JE802Reception.ACQUIRE_PHASE,
                this, this::settlePowerStarts);
    }

    private void settlePowerStarts() {
        var pending = new ArrayList<>(pendingPowerStarts);
        pendingPowerStarts.clear();
        JEEvent strongest = null;
        double bestPower = -1;
        boolean tied = false;
        for (JEEvent event : pending) {
            var signal = (layer1_802Phy.JE802Reception) event.getParameterList().get(1);
            if (signal.power() > bestPower) {
                strongest = event;
                bestPower = signal.power();
                tied = false;
            } else if (signal.power() == bestPower) tied = true;
        }
        if (strongest == null || tied) return;
        JETime now = theUniqueEventScheduler.now();
        var packet = (JE802Ppdu) strongest.getParameterList().get(0);
        var reception = (layer1_802Phy.JE802Reception) strongest.getParameterList().get(1);
        double sinr = theUniqueRadioChannel.receptionSinr(this, reception);
        if (capture.arrive(reception, sinr, now.getTime(), currentTxEnd.isLaterThan(now))) {
            currentRxEnd = now.plus(packet.getMpdu().getTxTime());
            send(new JEEvent("PHY_SyncStart_ind", theMac, now));
            send(new JEEvent("PHY_SyncEnd_ind", this, now.plus(PLCPPreambleAndHeaderDuration),
                    new ArrayList<>(strongest.getParameterList())));
        }
    }

    private void powerSync(JEEvent event, JETime now) {
        Object key = event.getParameterList().get(1);
        theUniqueEventScheduler.deferAtCurrentTime(layer1_802Phy.JE802Reception.HEADER_PHASE, key,
                () -> settlePowerSync(event, now));
    }

    private void settlePowerSync(JEEvent event, JETime now) {
        var reception = (layer1_802Phy.JE802Reception) event.getParameterList().get(1);
        if (!capture.owns(reception)) return;
        theUniqueRadioChannel.refreshReceptionEnergy(this);
        if (!currentTxEnd.isLaterThan(now) && capture.synchronize(reception)) {
            var packet = (JE802Ppdu) event.getParameterList().get(0);
            var mpdu = (JE802_11Mpdu) packet.getMpdu();
            send(new JEEvent("PHY_RxStart_ind", theMac, now,
                    java.util.List.of(mpdu.getDA(), mpdu.getAC(), mpdu.getNav())));
        }
        theState = state.active;
    }

    private void powerEnd(JEEvent event, JETime now) {
        Object key = event.getParameterList().get(1);
        theUniqueEventScheduler.deferAtCurrentTime(layer1_802Phy.JE802Reception.END_PHASE, key,
                () -> settlePowerEnd(event, now));
    }

    private void settlePowerEnd(JEEvent event, JETime now) {
        var reception = (layer1_802Phy.JE802Reception) event.getParameterList().get(1);
        if (!capture.owns(reception)) return;
        var packet = (JE802Ppdu) event.getParameterList().get(0);
        var delivered = new ArrayList<Object>();
        delivered.add(capture.synchronizedHeader() && !packet.isJammed() ? packet.getMpdu() : null);
        capture.clear();
        currentRxEnd = new JETime(-1.0);
        send(new JEEvent("PHY_RxEnd_ind", theMac, now, delivered));
    }

	/*
	 * (non-Javadoc)
	 * 
	 * @see jemula.kernel.JEEventHandler#event_handler(jemula.kernel.JEEvent)
	 */
	@Override
	public void event_handler(JEEvent anEvent) {

		JETime now = anEvent.getScheduledTime();
		String anEventName = anEvent.getName();
		if (this.theState == state.idle) {
			if (anEventName.equals("stop_req")) {
				// ignore;
			} else if (anEventName.equals("start_req")) {
				handleStartReq(now);
			} else {
				this.error("undefined event '" + anEventName + "' in state " + this.theState);
			}

		} else if (this.theState == state.active || this.theState == state.active_sync) {

			if (anEventName.equals("PHY_SyncEnd_ind")) {
				handlePhySyncEndInd(anEvent, now);
			} else if (anEventName.equals("MEDIUM_RxStart_ind")) {
				handleMediumRxStartInd(anEvent, now);
			} else if (anEventName.equals("MEDIUM_RxEnd_ind")) {
				handleMediumRxEndInd(anEvent, now);
			} else if (anEventName.equals("PHY_ChannelSwitch_req")) {
				handleChannelSwitchReq(anEvent, now);
			} else if (anEventName.equals("PHY_TxStart_req")) {
				handleTxStartReq(anEvent, now);
			} else if (anEventName.equals("PHY_location_update_ind") || anEventName.equals("PHY_location_update_req")) {
				handleLocationUpdate(now);
			} else if (anEventName.equals("start_req")) {
				// ignore

			} else if (anEventName.equals("stop_req")) {
				this.theState = state.idle;

			} else {
				this.error("undefined event '" + anEventName + "' in state "
						+ this.theState);
			}

		} else {
			this.error("undefined event handler state.");
		}
	}



	/**
	 * Registers this PHY with the radio channel and, for a mobile
	 * station, kicks off the location-update chain.
	 */
	private void handleStartReq(final JETime now) {
		this.message("PHY received event start_req while in idle state", 1);
		this.parameterlist.clear();
		this.parameterlist.add(this);
		this.send(new JEEvent("register_req", this.theUniqueRadioChannel.getHandlerId(), now, this.parameterlist));

		if (mobility.isMobile()) {
			this.send(new JEEvent("PHY_location_update_ind", this, mobility.getTraceStartTime())); // start of the mobility trace as define by "offsetTime_ms" in the XML scenario file.
		}

		this.theState = state.active;

	}

	/**
	 * End of the PLCP header: if the frame is decodable and no other
	 * reception is in progress, tell the MAC a reception has started.
	 */
	private void handlePhySyncEndInd(final JEEvent anEvent, final JETime now) {
        if (theUniqueRadioChannel.usesPowerReception()) { powerSync(anEvent, now); return; }

		this.parameterlist = anEvent.getParameterList();
		JE802_11Ppdu aPpdu = (JE802_11Ppdu) this.parameterlist.get(0);
		if (!aPpdu.isJammed() && currentTxEnd.isEarlierThan(now)
				&& concurrentRx == 1) {
			JE802_11Mpdu aMpdu = aPpdu.getMpdu();
			this.parameterlist = new ArrayList<>();
			this.parameterlist.add(aMpdu.getDA());
			this.parameterlist.add(aMpdu.getAC());
			this.parameterlist.add(aMpdu.getNav());
			this.send(new JEEvent("PHY_RxStart_ind", this.theMac, now,
					this.parameterlist));
		}
		this.theState = state.active;

	}

	/**
	 * A transmission became audible. Tracks concurrent receptions,
	 * which is what distinguishes a clean frame from a collision.
	 */
	private void handleMediumRxStartInd(final JEEvent anEvent, final JETime now) {
        if (theUniqueRadioChannel.usesPowerReception()) { powerStart(anEvent, now); return; }
		this.parameterlist = anEvent.getParameterList();
		concurrentRx++;
		if (concurrentRx > maxConcurrentRx) {
			maxConcurrentRx = concurrentRx;
		}
		JE802Ppdu aPpdu = (JE802Ppdu) this.parameterlist.get(0);

		if (!aPpdu.isJammed() && this.currentTxEnd.isEarlierThan(now)
				&& this.currentRxEnd.isEarlierThan(now)) {
			this.send(new JEEvent("PHY_SyncStart_ind", this.theMac, now));
			this.send(new JEEvent("PHY_SyncEnd_ind", this, now.plus(PLCPPreambleAndHeaderDuration), this.parameterlist));
		}
		JETime receptionDuration = aPpdu.getMpdu().getTxTime();
		statEval.recordPowerRx(theMac.getMacAddress(),
				this.getHandlerId(), now, receptionDuration);
		JETime newRxEnd = now.plus(aPpdu.getMpdu().getTxTime());
		if (newRxEnd.isLaterThan(currentRxEnd)) {
			this.currentRxEnd = newRxEnd;
		}

	}

	/**
	 * A transmission finished. Reports the MPDU up to the MAC, or a
	 * null in its place if the frame was jammed or overlapped.
	 */
	private void handleMediumRxEndInd(final JEEvent anEvent, final JETime now) {
        if (theUniqueRadioChannel.usesPowerReception()) { powerEnd(anEvent, now); return; }
		concurrentRx--;
		if (now.isLaterThan(currentRxEnd)) {
			maxConcurrentRx = 0;
		}
		List<Object> parameterList = new ArrayList<>();
		JE802Ppdu aPpdu = (JE802Ppdu) anEvent.getParameterList().get(0);
		// if the current rxStart was later than the txEnd otherwise,
		// don't even report because its garbage anyway and we are not
		// in reception state
		if (now.minus(aPpdu.getMpdu().getTxTime()).isLaterThan(currentTxEnd)) {
			if (aPpdu.isJammed() || maxConcurrentRx > 1) {
				parameterList.add(null);
			} else {
				parameterList.add(aPpdu.getMpdu());
			}
			this.send(new JEEvent("PHY_RxEnd_ind", this.theMac.getHandlerId(), theUniqueEventScheduler.now(),parameterList));
		}
		if (now.getTimeMs() == currentRxEnd.getTimeMs()) {
			maxConcurrentRx = 0;
		}

	}

	/**
	 * Moves this PHY to another channel, abandoning any reception in
	 * progress.
	 */
	private void handleChannelSwitchReq(final JEEvent anEvent, final JETime now) {
        capture.clear();

		int from = this.theChannelId;
		this.theChannelId = (Integer) anEvent
				.getParameterList().get(0);
		this.concurrentRx = 0;
		this.currentRxEnd = new JETime(-1.0);
		this.currentTxEnd = new JETime(-1.0);
		this.parameterlist.clear();
		this.parameterlist.add(this);
		this.parameterlist.add(from);
		this.parameterlist.add(theChannelId);
		// do not switch channel while transmitting a packet
		this.send(new JEEvent("channel_switch_req",this.theUniqueRadioChannel.getHandlerId(), now, this.parameterlist));

	}

	/**
	 * Wraps an MPDU into a PPDU, hands it to the medium, and schedules
	 * the transmit-end indication back to the MAC.
	 */
	private void handleTxStartReq(final JEEvent anEvent, final JETime now) {
        capture.clear();
        recordAntennaTransmission(now);

		this.parameterlist = anEvent.getParameterList();
		JE802_11Mpdu aMpdu = (JE802_11Mpdu) this.parameterlist.get(0);
		statEval.addPacketForCounts(aMpdu);
		JE802_11Ppdu aPpdu = new JE802_11Ppdu(aMpdu,this.theTxPower_dBm,this.theChannelId);
		JETime txDuration = aMpdu.getTxTime();
		statEval.recordPowerTx(theMac.getMacAddress(),
				this.getHandlerId(), now, txDuration);
		currentTxEnd = now.plus(aMpdu.getTxTime());
		this.parameterlist.clear();
		this.parameterlist.add(this);
		this.parameterlist.add(aPpdu);

		reportFrameToGui(aMpdu, aPpdu);
		// forward MPDU as PPDU to channel:
		this.send(new JEEvent("MEDIUM_TxStart_req", this.theUniqueRadioChannel.getHandlerId(), now, this.parameterlist));

		this.parameterlist.clear();
		this.parameterlist.add(aPpdu.getMpdu().getAC());
		this.send(new JEEvent("PHY_TxEnd_ind", this.theMac, now
				.plus(aMpdu.getTxTime()), this.parameterlist));

	}

	/**
	 * Draws this outgoing frame on the packet timeline, with a label
	 * describing what it carries.
	 *
	 * <p>Extracted from {@code event_handler}'s PHY_TxStart_req branch,
	 * where it was the single largest block in a 189-line method and had
	 * nothing to do with the transmission itself - the send() calls that
	 * actually put the frame on the medium follow it.
	 */
	/**
	 * Advances this station's position along its mobility trace and asks the
	 * medium to recompute attenuations from the new location.
	 *
	 * <p>Self-rescheduling while the station is mobile: each update requests
	 * the next one an interpolation interval later, so this chain is what
	 * keeps a moving station moving.
	 */
	private void handleLocationUpdate(final JETime now) {
		this.getMobility().setXLocation(this.getMobility().getXLocation(now));
		this.getMobility().setYLocation(this.getMobility().getYLocation(now));
		this.getMobility().setZLocation(this.getMobility().getZLocation(now));

		if (mobility.isMobile()) {
			// request next step
			this.send(new JEEvent("PHY_location_update_ind", this, mobility.getNextUpdateTime(now)));
		}
		this.parameterlist.clear();
		this.parameterlist.add(this);
		this.send(new JEEvent("attenuation_update_req",this.theUniqueRadioChannel,now, this.parameterlist));
	}

	private void reportFrameToGui(final JE802_11Mpdu aMpdu, final JE802_11Ppdu aPpdu) {
		if (theUniqueGui != null) {
			String type = aMpdu.getType() + " " + aMpdu.getSeqNo();
			if (aMpdu.isData()) {
				String ipPacketType = aMpdu.getPayload().getClass()
						.getName();
				if (ipPacketType.contains("RREQ")) {
					type = type + " RREQ";
				} else if (ipPacketType.contains("RREP")) {
					type = type + " RREP" + aMpdu.getPayload().getSA();
				} else if (ipPacketType.contains("RERR")) {
					type = type + " RERR";
				}
			}
			String label = "DA:" + aMpdu.getDA();
			if (aMpdu.isData()) label += " AC:" + aMpdu.getAC();
			// Guard the TCP payload, not just the IP packet above it.
			// This checked getPayload() and then dereferenced
			// getPayload().getPayload(), so any frame whose IP packet
			// carries no transport payload threw. Every routing
			// control packet does exactly that - JE802RREQPacket,
			// JE802RREPPacket and JE802RERRPacket all pass null - so
			// running a routing-enabled scenario with showGui="true"
			// died on the first RREQ. Reachable today via
			// HelloWorld_FourStations_routing.xml. JE802_11Mac uses
			// the correct two-level check already.
			if (aMpdu.getPayload() != null && aMpdu.getPayload().getPayload() != null) {
				if (aMpdu.getPayload().getPayload().isAck()) {
					label = label + " /TCPACK/";
				} else if (aMpdu.getPayload().getPayload().isTCP()) {
					label = label + " /TCPDATA " + aMpdu.getPayload().getPayload().getSeqNo() + "/";
				}
			}
			theUniqueGui.addFrame(theUniqueEventScheduler.now(),
					aMpdu.getTxTime(), aPpdu.getChannelNumber(),
					aMpdu.getSA(), type,
					(aMpdu.getPhyMode().toString()), label,
					this.theChannelId);
		}

	}

	public int getPLCPServiceField_bit() {
		return PLCPServiceField_bit;
	}

	public JETime getSlotTime() {
		return aSlotTime;
	}

	public JETime getSIFS() {
		return SIFS;
	}

	/**
	 * Installs the scenario's PHY-mode table, checking first that it is
	 * self-consistent with this PHY's symbol duration.
	 *
	 * <p>Each {@code <aPhyMode>} states its rate twice: {@code Mbps} and
	 * {@code bit_per_symbol}. Only one of them does anything. Frame airtime
	 * comes from {@code bit_per_symbol} (via
	 * {@code JE802_11BackoffEntity.transmissionDuration}); {@code Mbps} is
	 * used in exactly one place, the {@code rate[Mb/s]} column of
	 * {@code phymodes.csv}. So editing {@code Mbps} alone - the obvious way
	 * to model a different rate, and the README actively encourages students
	 * to build scenarios by copying an existing one - changes nothing except
	 * the label on the data they then analyse. The simulation keeps running
	 * at the old rate and every number stays plausible.
	 *
	 * <p>The two are related by {@code bit_per_symbol = Mbps * symbol
	 * duration in us} (6 Mb/s x 4 us = 24 bits/symbol, and so on up the
	 * 802.11a table). Nothing enforced that. All 20 shipped scenarios
	 * satisfy it - all 160 mode/symbol-duration pairs checked - so this
	 * rejects nothing that exists today and only ever fires on a scenario
	 * someone is in the middle of writing, which is exactly when it helps.
	 *
	 * <p>The basic-rate check is the same argument one step along: with
	 * {@code useBasicModesForCtrl="true"} and no mode marked
	 * {@code basic="true"}, {@link JE802Phy#getBasicPhyMode} has nothing to
	 * choose from. That configuration is a mistake, not a policy.
	 */
	@Override
	public void setThePhyModeList(final List<JE802PhyMode> aPhyModeList) {
		super.setThePhyModeList(aPhyModeList);
		String problem = phyModeTableProblem(aPhyModeList, SymbolDuration.getTime(), useBasicModes);
		if (problem != null) {
			this.error(problem);
		}
	}

	/**
	 * The check itself, as a pure function so it can be exercised without a
	 * constructed PHY.
	 *
	 * @param modes              the scenario's PHY-mode table
	 * @param symbolDuration_us  this PHY's OFDM symbol duration, microseconds
	 * @param useBasicModes      the scenario's {@code useBasicModesForCtrl}
	 * @return a message describing the first problem found, or {@code null}
	 *         if the table is consistent
	 */
	static String phyModeTableProblem(final List<JE802PhyMode> modes,
			final long symbolDuration_us, final boolean useBasicModes) {
		for (JE802PhyMode mode : modes) {
			long expectedBitsPerSymbol = mode.getRateMbps() * symbolDuration_us;
			if (expectedBitsPerSymbol != mode.getBitsPerSymbol()) {
				return "PHY mode '" + mode.getName() + "' (id " + mode.getModeId()
						+ ") is internally inconsistent: Mbps=" + mode.getRateMbps()
						+ " with a " + symbolDuration_us + "us symbol implies"
						+ " bit_per_symbol=" + expectedBitsPerSymbol
						+ ", but the scenario says " + mode.getBitsPerSymbol()
						+ ". Frame airtime follows bit_per_symbol and the reported"
						+ " rate follows Mbps, so leaving these disagreeing would"
						+ " simulate one rate and label the results with another.";
			}
		}
		if (useBasicModes) {
			for (JE802PhyMode mode : modes) {
				if (mode.isBasic()) {
					return null;
				}
			}
			return "useBasicModesForCtrl is true but no PHY mode is marked"
					+ " basic=\"true\", so there is no rate to send control frames at.";
		}
		return null;
	}

	public JETime getPLCPHeaderWithoutServiceField() {
		return PLCPHeaderWithoutServiceField;
	}

	public JETime getSymbolDuration() {
		return SymbolDuration;
	}

	public JETime getPLCPPreamble() {
		return PLCPPreamble;
	}

	public JE802_11Mac getMac() {
		return (JE802_11Mac) theMac;
	}

	public double getCoverageRange_m() {
		return this.theUniqueRadioChannel.getCoverageRange_m();
	}

	public Integer getPLCPTail_bit() {
		return PLCPTail_bit;
	}

	public void setCurrentPhyMode(String aName) {
		if (aName.equals("default")) {
			if (this.theCurrentPhyMode != this.theDefaultPhyMode) {
				this.theCurrentPhyMode = this.theDefaultPhyMode;
				reportPropertyChangeToGui("phyMode=" + this.theCurrentPhyMode.getName());
			}
		} else if (aName.equals(this.theCurrentPhyMode.getName())) {
			// do nothing
		} else {
			for (int cnt = 0; cnt < this.thePhyModeList.size(); cnt++) {
				if (aName.equals(this.thePhyModeList.get(cnt).getName())) {
					this.theCurrentPhyMode = this.thePhyModeList.get(cnt);
					reportPropertyChangeToGui("phyMode=" + aName);
					break;
				}
			}
		}
	}

	public Map<Integer, JEWirelessChannel> getAvailableChannels() {
		return theUniqueRadioChannel.getAvailableChannels();
	}

	public void setMac(JE802_11Mac theMac) {
		this.theMac = theMac;
	}

	@Override
	public String toString() {
		return ("Phy" + this.theMac.getMacAddress() + "_" + this.theChannelId);
	}

	/** @see #PLCPPreambleAndHeaderDuration - preamble + header, the offset a NAV is measured from. */
	public JETime getPLCPPreambleAndHeaderDuration() {
		return this.PLCPPreambleAndHeaderDuration;
	}

	/**
	 * A stable hash: the handler id, which is assigned once at construction
	 * and unique per instance.
	 *
	 * <p><b>Overriding {@code hashCode} without {@code equals} is deliberate
	 * here, not an oversight.</b> Handler ids are unique per instance, so this
	 * hash agrees with the inherited identity {@code equals} - the contract
	 * holds, since only an object equal to itself needs a matching hash.
	 *
	 * <p>What it buys is determinism. {@code Object.hashCode()} is an identity
	 * hash that varies between JVM runs, so any hash-based collection holding
	 * these would iterate in a different order each time - and in this
	 * simulator iteration order reaches the random number stream and therefore
	 * the published results. A handler id does not vary.
	 *
	 * <p>So do not "tidy this up" by deleting it, and do not add a
	 * value-based {@code equals} without revisiting it: that would make two
	 * distinct radios compare equal while still hashing apart from any third.
	 */
	@Override
	public int hashCode() {
		return this.getHandlerId();
	}

	public boolean isCcaBusy() {
		// The time-of-flight and power models leave a station's own frame out of its
		// received energy. Its radio is still busy, for every access category.
		if ((this.theUniqueRadioChannel.usesTimeOfFlight() || this.theUniqueRadioChannel.usesPowerReception())
				&& this.currentTxEnd.isLaterThan(this.theUniqueEventScheduler.now())) {
			return true;
		}
		// measure noise plus interference, and multiply with noise floor. Check if this is bigger than the busy power level
		return this.theUniqueRadioChannel.getNoisePlusInterference_mW(this) * Math.pow(10, (this.theNoiseFloor_dB/10))
				> this.getBusyThreshold_mW();
	}

}
