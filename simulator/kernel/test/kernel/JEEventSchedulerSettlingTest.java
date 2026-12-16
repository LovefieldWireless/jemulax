package kernel;

import static org.junit.jupiter.api.Assertions.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class JEEventSchedulerSettlingTest {
    private static final class Script extends JEEventHandler {
        Consumer<JEEvent> action;
        Script(JEEventScheduler scheduler) { super(scheduler, new Random(1)); }
        @Override public void event_handler(JEEvent event) { action.accept(event); }
    }

    @Test void nestedSameTimeEventsDrainBeforeSettlingAndBeforeTimeAdvances() {
        var scheduler = new JEEventScheduler();
        var script = new Script(scheduler);
        var order = new ArrayList<String>();
        script.action = event -> {
            order.add(event.getName());
            if (event.getName().equals("first")) {
                scheduler.deferAtCurrentTime(0, script, () -> {
                    assertEquals(5L, scheduler.now().getTime());
                    order.add("settled");
                });
                scheduler.queue_event(new JEEvent("nested", script, new JETime(5L)));
            }
        };
        scheduler.queue_event(new JEEvent("first", script, new JETime(5L)));
        scheduler.queue_event(new JEEvent("future", script, new JETime(6L)));
        scheduler.start();
        assertEquals(List.of("first", "nested", "settled", "future"), order);
    }

    @Test void coalescingIsPerPhaseAndOrdinaryCallbackEventsDrainBetweenPhases() {
        var scheduler = new JEEventScheduler();
        var script = new Script(scheduler);
        var order = new ArrayList<String>();
        script.action = event -> {
            if (event.getName().equals("begin")) {
                scheduler.deferAtCurrentTime(2, script, () -> order.add("select"));
                scheduler.deferAtCurrentTime(2, script, () -> order.add("duplicate"));
                scheduler.deferAtCurrentTime(1, script, () -> order.add("complete"));
                scheduler.deferAtCurrentTime(0, script, () -> {
                    order.add("collect");
                    scheduler.queue_event(new JEEvent("notification", script, scheduler.now()));
                });
            } else order.add(event.getName());
        };
        scheduler.queue_event(new JEEvent("begin", script, new JETime(0L)));
        scheduler.start();
        assertEquals(List.of("collect", "notification", "complete", "select"), order);
    }

    @Test void callbacksCanIntroduceWorkForLaterPhases() {
        var scheduler = new JEEventScheduler();
        var order = new ArrayList<Integer>();
        scheduler.deferAtCurrentTime(0, "key", () -> {
            order.add(0);
            scheduler.deferAtCurrentTime(1, "key", () -> order.add(1));
        });
        scheduler.start();
        assertEquals(List.of(0, 1), order);
    }

    @Test void closedPhasesCannotBeReopenedDirectlyOrThroughOrdinaryEvents() {
        var scheduler = new JEEventScheduler();
        var script = new Script(scheduler);
        script.action = event -> scheduler.deferAtCurrentTime(0, script, () -> {});
        scheduler.deferAtCurrentTime(0, "collect", () -> {});
        scheduler.deferAtCurrentTime(1, "finish", () -> {
            assertThrows(IllegalStateException.class,
                    () -> scheduler.deferAtCurrentTime(0, "late", () -> {}));
            assertThrows(IllegalStateException.class,
                    () -> scheduler.deferAtCurrentTime(1, "same", () -> {}));
            scheduler.queue_event(new JEEvent("tooLate", script, scheduler.now()));
        });
        assertThrows(IllegalStateException.class, scheduler::start);
    }

    @Test void phaseKeysResetAtTheNextTimestamp() {
        var scheduler = new JEEventScheduler();
        var script = new Script(scheduler);
        var times = new ArrayList<Long>();
        script.action = event -> scheduler.deferAtCurrentTime(0, script,
                () -> times.add(scheduler.now().getTime()));
        scheduler.queue_event(new JEEvent("a", script, new JETime(1L)));
        scheduler.queue_event(new JEEvent("b", script, new JETime(2L)));
        scheduler.start();
        assertEquals(List.of(1L, 2L), times);
    }

    @Test void theLastTimestampSettlesEvenWhenThereAreNoFutureEvents() {
        var scheduler = new JEEventScheduler();
        var script = new Script(scheduler);
        var settled = new ArrayList<Long>();
        script.action = event -> scheduler.deferAtCurrentTime(0, script,
                () -> settled.add(scheduler.now().getTime()));
        scheduler.queue_event(new JEEvent("last", script, new JETime(9L)));
        scheduler.start(new JETime(10L));
        assertEquals(List.of(9L), settled);
    }

    @Test void eventsAtTheExcludedSimulationEndDoNotRegisterWork() {
        var scheduler = new JEEventScheduler();
        var script = new Script(scheduler);
        script.action = event -> fail("End-time event must not dispatch");
        scheduler.queue_event(new JEEvent("end", script, new JETime(10L)));
        scheduler.start(new JETime(10L));
        assertEquals(10L, scheduler.now().getTime());
    }
}
