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

import kernel.JEEventScheduler;
import kernel.JETime;
import kernel.JETimer;
import statistics.JERandomVar;
import gui.JE802TimelineSink;

/**
 * The 802.11 backoff countdown for one access category: draws a random
 * number of slots, counts them down while the medium is idle, and pauses
 * whenever it goes busy.
 *
 * <p>This is the mechanism that stops every station transmitting the instant
 * a frame ends, and therefore the thing that turns a shared medium into a
 * usable one. Two stations that pick different slot counts do not collide;
 * two that pick the same one do, which is what the contention window in
 * {@link JE802_11BackoffEntity} grows in response to.
 *
 * <p><b>Pausing is the subtle part.</b> A backoff does not restart when the
 * medium goes busy - it freezes, and resumes from where it stopped. A
 * station that has already waited nine slots keeps that credit, which gives
 * waiting stations priority over ones that have just arrived, and is why the
 * scheme is fair over time rather than only on average.
 *
 * <p>See {@link #start} for a long-standing misreading of the draw's range,
 * documented there so it does not get "fixed" a third time.
 */
public final class JE802_11TimerBackoff extends JETimer {

	private int theCW;

	private int theAC;

	private JETime aSlotTime;

	private int theStationId;

	private JE802TimelineSink theUniqueGui;

	private JERandomVar theRandomVar;

	private JE802_11BackoffEntity be;

	// Drawn on a busy medium: no slot has begun yet, so resuming must not take one off.
	private boolean noSlotBegun;

	/**
	 * @param aScheduler
	 * @param aGenerator
	 * @param aGui
	 * @param aStaId
	 * @param anEventName
	 * @param aHandlerId
	 * @param aSlotTime
	 */
	public JE802_11TimerBackoff(JEEventScheduler aScheduler, Random aGenerator, JE802TimelineSink aGui, int aStaId, int anAC,
			String anEventName, int aHandlerId, JETime aSlotTime, JE802_11BackoffEntity be) {

		super(aScheduler, aGenerator, anEventName, aHandlerId);
		this.theAC = anAC;
		this.theStationId = aStaId; // needed for Gui
		theUniqueGui = aGui;
		this.aSlotTime = aSlotTime;
		this.theRandomVar = null;
		this.theRemainingInterval = new JETime(0.0);
		// only for gui
		this.be = be;
	}

	public void start(int aCW, boolean cca_busy) {
		this.theCW = aCW;
		this.theStartTime = theUniqueEventScheduler.now();
		// calculate backoff
		//
		// The `theCW / 2.0` below looks alarming and has been mis-read at
		// least twice, including by an earlier pass of this cleanup which
		// recorded it as "a deliberate deviation drawing from Uniform(0,
		// CW/2) instead of the textbook Uniform(0, CW)". That was wrong.
		//
		// JERandomVar's fourth constructor parameter is a MEAN, not a
		// maximum: for "Uniform" it sets theMax = mean * 2 (see
		// JERandomVar's constructor). Passing CW/2 as the mean therefore
		// yields theMax = CW, and nextvalue() returns rand * CW with
		// rand in [0,1) - i.e. the draw really is over [0, CW), which is
		// the standard's backoff range. The same mean-not-max convention is
		// used for uniform packet sizes in JE802TrafficGen.
		//
		// The only genuine deviation left is the open top endpoint: the
		// standard specifies Uniform[0, CW] inclusive, this yields [0, CW).
		// That is a one-slot difference at the very top of the range, not a
		// halving of the contention window.
		if (theAC == 0) {
			// The optional management queue uses an inclusive integer window.
			int slots = aCW == 0 ? 0 : theUniqueRandomGenerator.nextInt(aCW + 1);
			this.theRemainingInterval = this.aSlotTime.times(slots);
		} else {
			this.theRandomVar = new JERandomVar(theUniqueRandomGenerator, "Uniform", 0.0, this.theCW / 2.0);
			this.theRemainingInterval = this.aSlotTime.times((long)this.theRandomVar.nextvalue());
		}
		int aRemainingWindow = (int) this.theRemainingInterval.dividedby(this.aSlotTime);
		this.theRemainingInterval = this.aSlotTime.times(aRemainingWindow);
		JETime aCWInterval = this.aSlotTime.times(this.theCW);

		this.noSlotBegun = cca_busy;
		super.start(this.theRemainingInterval);		// start backoff and schedule end ...
		if (cca_busy) {		                        // ... however, if medium is busy (indicated by cca_busy, cca = clear channel assessment), immediately pause the backoff: 
			this.pause();
		} else {
			if (theUniqueGui != null)
				theUniqueGui.addBackoff(theUniqueEventScheduler.now(), this.theRemainingInterval, this.theStationId, this.theAC,
						aRemainingWindow + "", Integer.valueOf(this.theCW), aCWInterval, this.be.getMac().getPhy().getCurrentChannelId());
		}
	}


	public void resume(boolean cca_busy) {
		if (!this.is_paused()) {
			this.error("backoff timer must be paused to be resumed.");
		}
		// A slot cut short by the busy medium was not counted down: whole slots only.
		long slot = this.aSlotTime.getTime();
		this.theRemainingInterval = new JETime((this.theRemainingInterval.getTime() + slot - 1) / slot * slot - (this.noSlotBegun ? 0 : slot));
		this.noSlotBegun = this.noSlotBegun && cca_busy;
		if (this.theRemainingInterval.isEarlierThan(new JETime(0.0))) {
			this.theRemainingInterval.setTime(0.0);
		}
		int aRemainingWindow = (int) this.theRemainingInterval.dividedby(this.aSlotTime);
		JETime aCWInterval = this.aSlotTime.times(this.theCW);
		// resume backoff ...
		super.resume();
		// ... however, if medium is busy (indicated by cca_busy, cca = clear
		// channel assessment), immediately pause the backoff
		if (cca_busy) {
			this.pause();
		} else {
			if (theUniqueGui != null)
				theUniqueGui.addBackoff(theUniqueEventScheduler.now(), this.theRemainingInterval, this.theStationId, this.theAC,
						aRemainingWindow + "", this.theCW, aCWInterval, this.be.getMac().getPhy().getCurrentChannelId());		
		}
	}
}
