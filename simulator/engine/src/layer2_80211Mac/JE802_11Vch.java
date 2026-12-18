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

package layer2_80211Mac;

import java.util.Random;
import kernel.JEEvent;
import kernel.JEEventHandler;
import kernel.JEEventScheduler;
import kernel.JETime;
import layer1_80211Phy.JE802_11Phy;

/**
 * Virtual carrier sensing for one station - the "virtual channel" the MAC
 * consults alongside the PHY's physical carrier sense.
 *
 * <p>802.11 stations must avoid transmitting not only when they can hear the
 * medium is busy, but also when a frame they overheard has *announced* that
 * the medium will be busy. This class tracks that announced state: it
 * watches the duration field of overheard frames, maintains the resulting
 * NAV (network allocation vector) period, and remembers which station caused
 * it ({@code getTransmitterId}).
 *
 * <p>It is what makes RTS/CTS work at all. A station that cannot hear the
 * sender directly - the classic hidden terminal - can still hear the CTS,
 * set its NAV from that, and stay quiet for the announced duration. Without
 * it, hidden-terminal scenarios would show collisions that real 802.11
 * avoids.
 */
public final class JE802_11Vch extends JEEventHandler {

	private JE802_11Mpdu theTxMpdu;

	private final JE802_11Phy thePhy;

	private final JE802_11Mac theMac;

	public enum vchState {
		idle, active, checkcollision
	}

	private vchState theVchState;

	public vchState getTheVchState() {
		return theVchState;
	}

	private Integer theTransmittingEntityId;

	public JE802_11Vch(JEEventScheduler aScheduler, Random aGenerator, JE802_11Phy aPhy, JE802_11Mac aMac) {

		super(aScheduler, aGenerator);

		this.theVchState = vchState.idle;
		this.thePhy = aPhy;
		this.theMac = aMac;
		this.theTxMpdu = new JE802_11Mpdu();
		this.theTransmittingEntityId = null;
	}

	@Override
	public void event_handler(JEEvent anEvent) {

		JETime now = anEvent.getScheduledTime();
		String anEventName = anEvent.getName();

		// an event arrived
		if (isLoggable(10)) {
			this.message("VCH at Station " + this.theMac.getMacAddress() + " received event '" + anEventName + "'", 10);
		}

		if (this.theVchState == vchState.idle) {

			if (anEventName.equals("stop_req")) { // ----------------------------------------------
				// ignore;

			} else if (anEventName.equals("start_req")) { // ----------------------------------------------
				this.theVchState = vchState.active;

			} else {
				this.error("undefined event '" + anEventName + "' in state " + this.theVchState.toString());
			}

		} else if (this.theVchState == vchState.active) {

			if (anEventName.equals("start_req")) { // ----------------------------------------------
				// ignore

			} else if (anEventName.equals("stop_req")) { // --------------------------------------------
				this.theVchState = vchState.idle;

			} else if (anEventName.equals("txattempt_req")) { // ----------------------------------------
				handleTxAttemptReq(anEvent, now);
			} else if (anEventName.equals("tx_timeout_ind")) { // ----------------------------------------
				handleTxTimeoutInd(anEvent);
			} else {
				this.error("undefined event '" + anEventName + "' in state " + this.theVchState.toString());
			}

		} else if (this.theVchState == vchState.checkcollision) {

			if (anEventName.equals("txattempt_req")) { // ----------------------------------------------
				this.parameterlist = anEvent.getParameterList();
				JE802_11Mpdu anMpdu = (JE802_11Mpdu) this.parameterlist.get(0);
				if (higherPriority(anMpdu, this.theTxMpdu)) {
					this.theTxMpdu = anMpdu;
					this.theTransmittingEntityId = anEvent.getSourceHandlerId();
				}
			} else if (anEventName.equals("checkdone_ind")) { // --------------------------------------------
				handleCheckDoneInd(now);
			} else {
				this.error("undefined event '" + anEventName + "' in state " + this.theVchState.toString());
			}
		}
	}

	static boolean higherPriority(JE802_11Mpdu candidate, JE802_11Mpdu current) {
		if (candidate.isBeacon() || current.isBeacon()) {
			boolean response = candidate.isAck() || candidate.isCts();
			boolean currentResponse = current.isAck() || current.isCts();
			if (response != currentResponse) return response;
		}
		return candidate.getAC() < current.getAC();
	}

	public Integer getTransmitterId() {
		return this.theTransmittingEntityId;
	}

	public void setTransmitterId(Integer theTransmittingEntityId) {
		this.theTransmittingEntityId = theTransmittingEntityId;
	}

	/**
	 * An access category is asking to transmit. Collects contenders so a
	 * virtual collision between this station's own queues can be resolved.
	 */
	private void handleTxAttemptReq(final JEEvent anEvent, final JETime now) {
		this.parameterlist = anEvent.getParameterList();
		this.theTxMpdu = (JE802_11Mpdu) this.parameterlist.get(0);
		this.theTransmittingEntityId = anEvent.getSourceHandlerId();
		// `new JETime(Double.MIN_VALUE)` is EXACTLY ZERO, not an
		// epsilon. JETime(double) takes milliseconds and stores
		// (long)(ms * 1000) microseconds, so any value below 1ns
		// truncates away entirely - this schedules checkdone_ind at
		// the current instant.
		//
		// That is load-bearing rather than accidental. Every access
		// category that wants the medium in this same instant queues
		// its txattempt_req first, and checkdone_ind must be
		// delivered after all of them; it works because JEEventList
		// serves same-timestamp events FIFO, so an event queued
		// "now" lands behind everything already queued for now.
		// Replacing this with a genuine epsilon would change which
		// events fall inside the collision window and move the
		// golden-master baseline.
		this.send(new JEEvent("checkdone_ind", this, theUniqueEventScheduler.now().plus(new JETime(Double.MIN_VALUE))));
		this.theVchState = vchState.checkcollision;

	}

	/**
	 * A transmission attempt timed out while the virtual channel was
	 * arbitrating.
	 */
	private void handleTxTimeoutInd(final JEEvent anEvent) {
		if (this.theTransmittingEntityId != null
				&& anEvent.getSourceHandlerId().equals(this.theTransmittingEntityId)) {
			this.theTransmittingEntityId = 0;
		}
	}

	/**
	 * Virtual collision resolution finished: grant the medium to the winning
	 * access category and tell the losers they lost.
	 */
	private void handleCheckDoneInd(final JETime now) {
		this.parameterlist.clear();
		this.parameterlist.add(this.theTxMpdu);

		// forward MPDU to Phy:
		this.send(new JEEvent("PHY_TxStart_req", this.thePhy, now, this.parameterlist));
		this.theVchState = vchState.active;

		// inform other backoff entities. Send the winning frame up to
		// the Mac. The mac will then treat this frame as if it was
		// received from the outside.
		this.send(new JEEvent("VCH_TxStart_ind", this.theMac, now, this.parameterlist));

	}

}