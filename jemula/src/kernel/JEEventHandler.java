/*
 * 
 * This is jemula.
 *
 *    Copyright (c) 2006-2009 Stefan Mangold, Fabian Dreier, Stefan Schmid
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

package kernel;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Base class for every simulated entity in the DES (MAC, PHY, medium, MLME,
 * traffic generators, etc.). A subclass drives its behavior almost entirely
 * by overriding {@link #event_handler(JEEvent)} to react to {@link JEEvent}s
 * it receives, and uses the {@code send(...)} overloads to schedule new ones.
 * {@link #theState} is a minimal built-in idle/active state machine that
 * subclasses are free to reuse instead of adding their own state flag.
 *
 * @author Stefan Mangold
 */
public abstract class JEEventHandler extends JEmula {

	// Process-wide, not per-scheduler: a real simulation run only ever has
	// one JEEventScheduler, so this is harmless there, but it's why the
	// kernel's own test suite needs a reflection-based reset between test
	// cases (see JEEventSchedulerTest.setUp), and why JEEventScheduler's
	// handler-lookup list can end up with null-padded gaps if more than one
	// scheduler is ever constructed in the same JVM. Noted as a minor design
	// smell, not changed - fixing it (making the counter instance-scoped)
	// would touch every JEEventHandler subclass's construction path for no
	// behavioral payoff in the one-scheduler-per-JVM case that's the only
	// one that actually matters.
	private static int theUniqueHandlerId = 0;

	private Integer HandlerId;

	protected JEEvent theLastRxEvent;

	protected JEEvent theLastTxEvent;

	protected state theState;

	protected List<Object> parameterlist;

	protected enum state {
		idle, active
	}

	/**
	 * @param aScheduler
	 * @param aGenerator
	 */
	public JEEventHandler(JEEventScheduler aScheduler, Random aGenerator) {
		// Answering the original TODO here ("is this doing anything? JEmula
		// does not have any defined constructor"): yes, though not for the
		// reason the question implies. JEmula declares no constructor, so Java
		// supplies an implicit no-arg one - and that implicit constructor is
		// not empty: it runs JEmula's instance field initializers, which is
		// where `debuglevel` gets its default of 70. Every message()/
		// isLoggable() decision in the simulator depends on that value.
		//
		// Writing super() explicitly is nonetheless redundant: Java inserts
		// exactly this call when a constructor does not start with one, so
		// the initializers run either way. Kept because being explicit about
		// a superclass whose state matters is harmless and clearer than
		// relying on the implicit rule.
		super();
		this.HandlerId = theUniqueHandlerId++;
		this.theState = state.idle; // state machines are helpful for event handlers
		this.theLastRxEvent = null;
		this.theLastTxEvent = null;
		this.parameterlist = new ArrayList<>(); // for exchanging events
		this.theUniqueRandomGenerator = aGenerator;
		this.theUniqueEventScheduler = aScheduler;
		this.theUniqueEventScheduler.register_handler(this); // handler and scheduler now know each other
	}
	
	public state getState() {
		return theState;
	}
	
	public Integer getHandlerId() {
		return HandlerId;
	}
	
	/**
	 * @return boolean
	 */
	public boolean is_active() {
		return this.theState.equals(state.active);
	}

	/**
	 * @return boolean
	 */
	public boolean is_idle() {
		return this.theState.equals(state.idle);
	}

	public void end_of_emulation() {
		// the scheduler calls all handlers at the end of emulation.
		this.message("shutting down.", 0);
	}


	/*
	 * (non-Javadoc)
	 * 
	 * @see jemula.kernel.JEmula#message(java.lang.String, int)
	 */
	@Override
	protected void message(String aLine, int aLevel) {
		super.message(aLine, aLevel);
	}

	/**
	 * Default no-op stub. Every concrete handler that actually receives events
	 * is expected to override this; the default just logs a warning so a
	 * missing override is loud instead of silently swallowing events.
	 *
	 * @param anEvent
	 */
	public void event_handler(JEEvent anEvent) {

		this.message("WARNING: operation `event_handler` not yet defined for this class, dude!", 1);

		String anEventName = anEvent.getName();

		if (anEventName.equalsIgnoreCase("Test")) {
			this.message(this.toString() + " received test event @ time " + theUniqueEventScheduler.now().toString(), 10);
		}
	}

	/**
	 * Sends an event whose target handler id is already set (e.g. events built
	 * with the {@code JEEvent(name, targetHandlerId, time, ...)} constructor).
	 * Use this when the target isn't a {@link JEEventHandler} reference at the
	 * call site, only its id.
	 *
	 * @param anEvent
	 */
	public void send(JEEvent anEvent) {
		anEvent.setSourceHandlerId(this.HandlerId);
		this.theLastTxEvent = anEvent;
		theUniqueEventScheduler.queue_event(anEvent);
	}

	/**
	 * Convenience overload for a nameless-payload event sent immediately
	 * ({@code now()}) to a specific handler - equivalent to constructing a
	 * {@link JEEvent} by hand and calling {@link #send(JEEvent, JEEventHandler)}.
	 *
	 * @param anEventName
	 * @param anEventHandler
	 */
	public void send(String anEventName, JEEventHandler anEventHandler) {
		JEEvent anEvent = new JEEvent(anEventName, anEventHandler.getHandlerId(), theUniqueEventScheduler.now());
		anEvent.setSourceHandlerId(this.HandlerId);
		this.theLastTxEvent = anEvent;
		theUniqueEventScheduler.queue_event(anEvent);
	}

	/**
	 * Sends an already-built event to an explicit target handler, overriding
	 * whatever target id the event may already carry. The most common overload
	 * for handler-to-handler communication.
	 *
	 * @param anEvent
	 * @param anEventHandler
	 */
	public void send(JEEvent anEvent, JEEventHandler anEventHandler) {
		anEvent.setSourceHandlerId(this.HandlerId);
		anEvent.setTargetHandlerId(anEventHandler.getHandlerId());
		this.theLastTxEvent = anEvent;
		theUniqueEventScheduler.queue_event(anEvent);
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see jemula.kernel.JEmula#display_status()
	 */
	@Override
	public void display_status() {
		this.message("=========== JEmula object (" + this.getClass().toString() + ") ==========");
		this.message("  - HandlerId:                 " + this.HandlerId);
		this.message("  - state:                     " + this.theState);
		if (this.theLastRxEvent != null)
			this.message("  - theLastReceivedEvent:      " + this.theLastRxEvent.getName());
		if (this.theLastTxEvent != null)
			this.message("  - theLastTransmittedEvent:   " + this.theLastTxEvent.getName());
		super.display_status();
		this.message("=======================================================");
	}
}
