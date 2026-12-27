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

package kernel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.TreeMap;
import java.util.Objects;
import java.util.Map;
import java.util.Map.Entry;


/** @author Stefan Mangold */
public final class JEEventScheduler extends JEmula {

	private JETime now;

	private final JEEventList eventList;

    private final TreeMap<Integer, LinkedHashMap<Object, Runnable>> deferred = new TreeMap<>();
    private int completedPhase = -1;

    /**
     * Run once for a key after ordinary events at now() drain, in ascending phase order.
     * Same-phase/key registrations coalesce. Callbacks may create ordinary events at now(),
     * which drain before the next phase. A closed phase cannot be reopened at this timestamp.
     * Exceptions propagate because these callbacks affect simulation correctness.
     */
    public void deferAtCurrentTime(int phase, Object key, Runnable action) {
        if (phase < 0 || phase <= completedPhase) {
            throw new IllegalStateException("Timestamp phase " + phase + " is already closed at " + now);
        }
        Objects.requireNonNull(key, "Deferred-work key");
        Objects.requireNonNull(action, "Deferred-work action");
        deferred.computeIfAbsent(phase, ignored -> new LinkedHashMap<>()).putIfAbsent(key, action);
    }

    private boolean hasPendingWork() {
        return !eventList.isEmpty() || !deferred.isEmpty();
    }

    private boolean canSettle() {
        if (deferred.isEmpty()) return false;
        JEEvent next = eventList.peekFirst();
        return next == null || next.getScheduledTime().isLaterThan(now);
    }

    private void settleNextPhase() {
        var phase = deferred.pollFirstEntry();
        completedPhase = phase.getKey();
        for (Runnable action : phase.getValue().values()) action.run();
    }

	// Handler IDs are dense, sequential, zero-based ints assigned once at
	// JEEventHandler construction (see JEEventHandler.theUniqueHandlerId),
	// so a direct index beats a HashMap<Integer,...> for the once-per-event
	// dispatch in scheduleEvent() below: no boxing, no hashing, no bucket
	// walk. Slots stay null until a handler with that id registers - only
	// relevant if more than one JEEventScheduler exists in the same JVM
	// (e.g. tests), since the id counter is shared process-wide.
	private final List<JEEventHandler> handlersById = new ArrayList<>();

	private JETime theEmulationEnd;

	@SuppressWarnings("unused")
	private String thePath2Results;

	/**
	 * Runs on each progress boundary (every ten percent), if one is set.
	 *
	 * <p>The kernel has no idea what a timeline is, so it does not try to know:
	 * whoever wants to act on progress registers here. Unset by default, which
	 * keeps the harness and every existing caller on exactly the path they had.
	 */
	private Runnable theProgressHook;

	private long DateOfStart;

	private final static boolean statsEnabled = false;

	private Map<String, Integer> eventStats = null;

	private static final Double PROGRESS_MESSAGE_INTERVAL = 10.0; // percent


	public JEEventScheduler() {
		this.now = new JETime(0.0); // start time reset to zero.
		this.eventList = new JEEventList();
		this.theEmulationEnd = new JETime(1000.0);
		if (statsEnabled) {
			eventStats = new HashMap<>();
		}
	}


	/** @param aNewEvent */

	public void queue_event(JEEvent aNewEvent) {
		JETime time = aNewEvent.getScheduledTime();
		if (time.isEarlierThan(this.now())) { // check if time of event is not already in the past
			this.error("emulation time(" + this.now().toString() + ") already ahead of event time("
                    + aNewEvent.getScheduledTime().toString() + "). Event "
					+ aNewEvent + " is outdated and will not be processed.");
		} else {
			eventList.add(aNewEvent);
		}
	}


	/** @param anObsoleteEvent */
	public boolean cancel_event(JEEvent anObsoleteEvent) {
		return this.eventList.remove(anObsoleteEvent);
	}


	/**
	 * Registers a handler so events can be dispatched to it by id.
	 *
	 * @param aNewEventHandler the handler to register; its own
	 *                         {@code getHandlerId()} determines its slot
	 */
	public void register_handler(JEEventHandler aNewEventHandler) {
		// the unique object id determines the position
		int aHandlerId = aNewEventHandler.getHandlerId();
		while (this.handlersById.size() <= aHandlerId) {
			this.handlersById.add(null);
		}
		this.handlersById.set(aHandlerId, aNewEventHandler);
	}

	private JEEventHandler getHandler(int aHandlerId) {
		return (aHandlerId >= 0 && aHandlerId < this.handlersById.size())
				? this.handlersById.get(aHandlerId) : null;
	}

	/** Counts actually-registered handlers, ignoring the null padding
	 * {@link #register_handler} can leave behind (only possible when more
	 * than one scheduler shares the process-wide handler id counter). */
	private int countRegisteredHandlers() {
		int count = 0;
		for (JEEventHandler handler : this.handlersById) {
			if (handler != null) {
				count++;
			}
		}
		return count;
	}


	/**
	 * 
	 */
	public void start() {
		if (hasPendingWork()) {
			this.schedule();
		}
	}


	/** @param aScheduledEmulationEnd */
	public void start(JETime aScheduledEmulationEnd) {

		if (hasPendingWork()) {
			this.theEmulationEnd = aScheduledEmulationEnd;
			this.schedule();
		}
	}


	/** @return aNextEvent */
	private JEEvent poll() {
		return this.eventList.removeFirst();
	}


	/**
	 * The simulation's main loop: repeatedly pop the earliest-scheduled
	 * {@link JEEvent} off {@link #eventList} and dispatch it (via
	 * {@link #scheduleEvent(JEEvent)}, which looks up the target handler and
	 * calls its {@code event_handler}), until either the queue empties or
	 * simulated time reaches {@link #theEmulationEnd}. This is where
	 * simulated time actually advances - nothing else in the kernel does.
	 */
	private void schedule() {
		this.DateOfStart = new Date().getTime();
		this.message("*** jemula started (" + new Date().toString() + ") ***", 100);
		JEEvent aNextEvent;
		Double aNextProgressMessage = JEEventScheduler.PROGRESS_MESSAGE_INTERVAL;
		while (hasPendingWork() && this.now().isEarlierThan(this.theEmulationEnd)) {
            if (canSettle()) {
                settleNextPhase();
                continue;
            }
			aNextEvent = this.poll(); // Retrieves and removes the next event from event list

			if (aNextEvent != null) {
				collectStats(aNextEvent);
				if(logProgress(aNextProgressMessage)) { // logProgress returns true if progress was logged
					aNextProgressMessage += JEEventScheduler.PROGRESS_MESSAGE_INTERVAL;
					if (this.theProgressHook != null) {
						// A hook that throws must not take the simulation down with it:
						// a failed snapshot is cosmetic, an aborted run is not.
						try {
							this.theProgressHook.run();
						} catch (RuntimeException e) {
							this.warning("Progress hook failed: " + e.getMessage());
						}
					}
				}
				scheduleEvent(aNextEvent);
			}
		}
		logStats();

        shutdownEventHandlers();
		this.message("*** jemula done (" + new Date().toString() + ") ***", 100);
	}

	private void scheduleEvent(JEEvent aNextEvent) {
		JETime anEventTime = aNextEvent.getScheduledTime();
		if (anEventTime.isEarlierThan(this.now())) { // check if time of event is in the past
			this.error("Emulation time(" + this.now().toString() + ") already ahead of event time(" + anEventTime.toString() + "). Event "
							+ aNextEvent.toString() + "  is outdated and will not be processed.");
		} else {
			if (anEventTime.isEarlierThan(this.theEmulationEnd)) {
				if (anEventTime.getTime() != this.now.getTime()) completedPhase = -1;
				this.now = anEventTime; // update simulation time
				int aTargetHandlerId = aNextEvent.getTargetHandlerId();
				JEEventHandler handler = this.getHandler(aTargetHandlerId);
				handler.event_handler(aNextEvent);
			} else {
				// we reached the emulation end. Ignore event and artificially jump to the exact end time as defined in the xml file
				this.now = this.theEmulationEnd;
			}
		}
	}

	private void shutdownEventHandlers(){
		for (JEEventHandler handler : this.handlersById) {
			if (handler != null) {
				handler.end_of_emulation();
			}
		}
	}

	private void collectStats(JEEvent aNextEvent){
		if (statsEnabled) {
			Integer count = eventStats.get(aNextEvent.getName());
			if (count != null) {
				count++;
			} else {
				count = 1;
			}
			eventStats.put(aNextEvent.getName(), count);
		}
	}

	private void logStats() {
		if (statsEnabled) {
			long sum = 0;
			for (Integer eventCount : eventStats.values()) {
				sum += eventCount;
			}
			List<Entry<String,Integer>> entryList = new ArrayList<>(eventStats.entrySet());
            entryList.sort(Comparator.comparing(Entry<String,Integer>::getValue));

			for(Entry<String,Integer> entry : entryList){
				this.message(" Event:" + entry.getKey() + "\t\tCount:\t" + eventStats.get(entry.getKey()) + " Percentage: \t" + (double)eventStats.get(entry.getKey())/sum*100 + "%");
			}
		}
	}

	/** Simulated time for which logProgress() has already found nothing to report. */
	private long noProgressAt = -1;

	private boolean logProgress(double aNextMessage) {
		if (this.now.getTime() == this.noProgressAt) {
			return false; // many events share one instant
		}
		double aProgress = (this.now().getTimeMs() / this.theEmulationEnd.getTimeMs()) * 100.0;
		if (aProgress >= aNextMessage) {
			Date date = new Date();
			long elapsedTime = date.getTime() - this.DateOfStart;
			Integer elapsedTime_h = Math.round(elapsedTime / 1000 / 60 / 60);
			Integer elapsedTime_min = -elapsedTime_h * 60 + Math.round(elapsedTime / 1000 / 60);
			String elapse_message = elapsedTime_h + "h" + elapsedTime_min + "min";
			this.message("*** jemula " + (Math.round(aProgress)) + "% done at (" + new Date().toString() + ") (" + elapse_message + ") ***",
							100);
			return true;
		}
		this.noProgressAt = this.now.getTime();
		return false;
	}


	/** @return this.now */
	public JETime now() {
		return this.now;
	}


	public void setPath2Results(String thePath2Results) {
		this.thePath2Results = thePath2Results;
	}


	/**
	 * Sets the action to run on each ten-percent progress boundary.
	 *
	 * @param aHook the action, or {@code null} for none
	 */
	public void setProgressHook(Runnable aHook) {
		this.theProgressHook = aHook;
	}

	public void setEmulationEnd(JETime theEmulationEnd) {
		this.theEmulationEnd = theEmulationEnd;
	}


	public JETime getEmulationEnd() {
		return this.theEmulationEnd;
	}

	@Override
	public String toString() {
		return now.toString();
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see jemula.kernel.JEmula#display_status()
	 */
	@Override
	public void display_status() {
		System.out.println("=========== JEmula object (" + this.getClass().toString() + ") ==========");
		System.out.println("  - now:                 " + this.now.toString());
		System.out.println("  - emulation end:       " + this.theEmulationEnd.toString());
		System.out.println("  - number of events:    " + this.eventList.getSize());
		System.out.println("  - number of handlers:  " + this.countRegisteredHandlers());

		if (this.eventList != null) {
			int counter = 0;
			for (JEEvent event : this.eventList.getList()) {
				System.out.println("  - event (" + counter + "):  " + ((event).getName()) + " (#" + (event.getSourceHandlerId()) + "->"
						+ (event.getTargetHandlerId()) + " @" + (event.getScheduledTime()) + ")");
				counter++;
			}
		}
		super.display_status();
		System.out.println("=======================================================");
	}
}
