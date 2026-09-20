package kernel;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;


import java.lang.reflect.Field;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class JEEventSchedulerTest {
	private JEEventScheduler scheduler;
	private JETime simulationEnd;

	@BeforeEach
	void setUp() throws Exception {
		scheduler = new JEEventScheduler();
		simulationEnd = new JETime(50);
		// Ugly hack to overcome problem of theUniqueHandlerId being private static
		Field theUniqueHandlerId = JEEventHandler.class.getDeclaredField("theUniqueHandlerId");
		theUniqueHandlerId.setAccessible(true);
		theUniqueHandlerId.setInt(null,0);
	}

	@Test
	void queue_event() {
		// Asserts delivery, not merely that the call returns. This used to be
		// three lines with no assertion at all - a smoke test that would have
		// passed just as happily if queue_event() had been an empty method,
		// which is the one outcome it exists to rule out.
		Recorder recorder = new Recorder(scheduler);
		scheduler.setEmulationEnd(new JETime(100.0));
		scheduler.queue_event(new JEEvent("event_name", recorder.getHandlerId(), new JETime(10.0)));

		scheduler.start();

		assertEquals(1, recorder.received.size(), "the queued event should have been delivered");
		assertEquals("event_name", recorder.received.get(0).getName());
		assertEquals(10.0, recorder.received.get(0).getScheduledTime().getTimeMs(), 1e-9,
				"and delivered at the time it was queued for");
	}

	/** Records what it is handed, so delivery is observable. */
	private static final class Recorder extends JEEventHandler {
		private final java.util.List<JEEvent> received = new java.util.ArrayList<>();

		Recorder(JEEventScheduler aScheduler) {
			super(aScheduler, new Random(1));
		}

		@Override
		public void event_handler(JEEvent anEvent) {
			received.add(anEvent);
		}
	}

	@Test
	void queue_event_with_time_less_than_now__throws_fatal_exception() {
	    give_scheduler_a_start();
		JEEvent event = new JEEvent("timer_expired_ind", 1, new JETime(5));
		assertThrows(JEmulaFatalException.class, () -> scheduler.queue_event(event));
	}

	@Test
	void reach_simulation_end() {
		give_scheduler_a_start();
		JEEvent event = new JEEvent("timer_expired_ind", 1, new JETime(100));
		scheduler.queue_event(event);
		scheduler.start();
		assertEquals(0,simulationEnd.compareTo(scheduler.now()));
	}

	private void give_scheduler_a_start() {
		JETimer handler1 = new JETimer(new JEEventScheduler(), new Random(), "timer_expired_ind", 0);
		JETimer handler2 = new JETimer(new JEEventScheduler(), new Random(), "timer_expired_ind", 0);
		handler1.start(new JETime(15));
		handler2.start(new JETime(20));
		scheduler.register_handler(handler1);
		scheduler.register_handler(handler2);
		JEEvent event1 = new JEEvent("timer_expired_ind", 0, new JETime(10));
		JEEvent event2 = new JEEvent("timer_expired_ind", 1, new JETime(15));
		scheduler.queue_event(event1);
		scheduler.queue_event(event2);
		scheduler.start(simulationEnd);
	}

	@Test
	void cancel_event_empty_scheduler() {
		JEEvent event = new JEEvent("event_name", 0, new JETime(0));
	    assertFalse(scheduler.cancel_event(event));
	}

	@Test
	void cancel_event_nonempty_scheduler() {
		JEEvent event = new JEEvent("event_name", 0, new JETime(0));
		scheduler.queue_event(event);
		assertTrue(scheduler.cancel_event(event));
	}

	@Test
	void cancel_event_nonempty_scheduler_not_contain_event() {
		JEEvent event1 = new JEEvent("event_name", 0, new JETime(0));
		JEEvent event2 = new JEEvent("event_name", 0, new JETime(1));
		scheduler.queue_event(event1);
		assertFalse(scheduler.cancel_event(event2));
	}

	@Test
	void cancel_event_nonempty_scheduler_not_first_event() {
		JEEvent event1 = new JEEvent("event_name", 0, new JETime(0));
		JEEvent event2 = new JEEvent("event_name", 0, new JETime(1));
		JEEvent event3 = new JEEvent("event_name", 0, new JETime(2));
		scheduler.queue_event(event1);
		scheduler.queue_event(event2);
		scheduler.queue_event(event3);
		assertTrue(scheduler.cancel_event(event2));
	}

	@Test
	void register_handler() {
		// A handler is registered so that events addressed to its id reach it,
		// so that is what gets asserted - previously this called
		// register_handler and stopped, which would have passed against an
		// empty implementation.
		//
		// Note the Recorder registers itself through JEEventHandler's
		// constructor; registering it a second time here is deliberate, and
		// asserts that doing so is idempotent rather than, say, duplicating
		// the slot or wiping it.
		Recorder recorder = new Recorder(scheduler);
		scheduler.register_handler(recorder);
		scheduler.setEmulationEnd(new JETime(100.0));
		scheduler.queue_event(new JEEvent("event_name", recorder.getHandlerId(), new JETime(10.0)));

		scheduler.start();

		assertEquals(1, recorder.received.size(),
				"a registered handler must receive events addressed to its id");
	}

	@Test
	void start_no_argument() {
        JETimer handler = new JETimer(new JEEventScheduler(), new Random(), "timer_expired_ind", 0);
        handler.start(new JETime(5000.0));
		scheduler.register_handler(handler);
        JEEvent event = new JEEvent("timer_expired_ind", handler.getHandlerId(), new JETime(5));
		scheduler.queue_event(event);
		scheduler.start();
		assertEquals(0,scheduler.now().compareTo(new JETime(5)));
	}

	@Test
	void start_with_argument() {
        JETimer handler = new JETimer(new JEEventScheduler(), new Random(), "timer_expired_ind", 0);
        handler.start(new JETime(5000.0));
        scheduler.register_handler(handler);
        JEEvent event = new JEEvent("timer_expired_ind", handler.getHandlerId(), new JETime(5));
        scheduler.queue_event(event);
        JETime endTime = new JETime(5000.0);
        scheduler.start(endTime);
        assertEquals(0,scheduler.now().compareTo(new JETime(5)));
        assertEquals(0,scheduler.getEmulationEnd().compareTo(endTime));
	}

	@Test
	void now() {
	    assertEquals(0,scheduler.now().compareTo(new JETime(0.0)));
	}

	@Test
	void setEmulationEnd() {
		assertEquals(0,scheduler.getEmulationEnd().compareTo(new JETime(1000.0)));
		scheduler.setEmulationEnd(new JETime(10.0));
		assertEquals(0,scheduler.getEmulationEnd().compareTo(new JETime(10.0)));
	}

	@Test
	void getEmulationEnd() {
		//constructor sets this default value
		assertEquals(0,scheduler.getEmulationEnd().compareTo(new JETime(1000.0)));
	}

	@Test
    void toString_test() {
	    assertEquals(scheduler.toString(), scheduler.now().toString());
    }

}