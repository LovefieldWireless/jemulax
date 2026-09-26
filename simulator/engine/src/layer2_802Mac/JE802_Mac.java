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
package layer2_802Mac;

import emulator.JE802StatEval;
import gui.JE802TimelineSink;

import java.util.Random;

import kernel.JEEvent;
import kernel.JEEventHandler;
import kernel.JEEventScheduler;
import kernel.JETime;

/**
 * What every MAC has regardless of flavour: an address, a PHY beneath it,
 * and a place in the event system.
 *
 * <p>The base {@link JE802_11Mac} specialises. The split exists so the
 * layers above - routing, transport, the station itself - can hold a MAC
 * without depending on 802.11 specifically, which is what would make a
 * different MAC possible without rewriting them.
 */
public abstract class JE802_Mac extends JEEventHandler {

	protected int theMacAddress;

	protected int smeHandlerId;

	protected final JE802TimelineSink theUniqueGui;

	protected JETime currentTransmissionEnd = new JETime(-1.0);

	protected final JE802StatEval statEval;

	public JE802_Mac(final JEEventScheduler aScheduler, final JE802StatEval statEval, final Random aGenerator,
			final JE802TimelineSink aGui, final int smeHandlerId){

		super(aScheduler, aGenerator);
		this.theUniqueGui = aGui;
		this.statEval = statEval;
		this.smeHandlerId = smeHandlerId;
		this.theState = state.active;
	}

	public int getMacAddress() {
		return this.theMacAddress;
	}

	@Override
	public abstract void event_handler(final JEEvent anEvent);

	
	public JEEventScheduler getTheUniqueEventScheduler() {
		return this.theUniqueEventScheduler;
	}
	
	public Random getTheUniqueRandomGenerator() {
		return this.theUniqueRandomGenerator;
	}
	
	

}
