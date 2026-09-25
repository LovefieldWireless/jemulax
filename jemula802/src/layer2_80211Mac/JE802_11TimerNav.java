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

import gui.JE802TimelineSink;

import kernel.JEEventScheduler;
import kernel.JETime;
import kernel.JETimer;

/**
 * Counts down a NAV period: how long this station must stay silent because
 * it heard someone else reserve the medium.
 *
 * <p>Virtual carrier sense, as opposed to the physical kind. A station
 * defers here even when its radio hears nothing at all, which is exactly
 * what protects a transmission from a hidden terminal that cannot detect it
 * directly.
 *
 * <p>Stopping this timer really does clear the deferral. That is worth
 * saying explicitly because it once did not: {@code JETimer.stop()} left the
 * expiry indicator set, and {@code cca_busy()} reads that rather than the
 * timer's running state, so a station told the medium was free stayed
 * deferred until the original reservation ran out anyway.
 */
public class JE802_11TimerNav extends JETimer {

	private JE802TimelineSink theUniqueGui;

	public JE802_11TimerNav(JEEventScheduler aScheduler, Random aGenerator, JE802TimelineSink aGui, String anEventName, Integer aHandlerId) {
		super(aScheduler, aGenerator, anEventName, aHandlerId);
		this.theUniqueGui = aGui;
	}

	public void start(JETime aRemainingTime, Integer aMacAddress, Integer anAc, int channel) {
		this.theStartTime = this.theUniqueEventScheduler.now();
		if (this.theUniqueGui != null) {
			this.theUniqueGui.addNav(this.theUniqueEventScheduler.now(), aRemainingTime, aMacAddress, anAc, channel);
		}
		super.start(aRemainingTime);
	}
}
