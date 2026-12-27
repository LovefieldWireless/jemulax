package kernel;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;
import java.util.Random;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

class JEEventListTest {

	JEEventList events;

	@BeforeEach
	void setUp() {
		events = new JEEventList();
	}


	@AfterEach
	void tearDown() {
	}

	@Test
	void isEmpty_true() {
		JEEvent event = new JEEvent("event_name", 0, new JETime(0));
		assertTrue(events.isEmpty());
		events.add(event);
        events.removeFirst();
        assertTrue(events.isEmpty());
	}

    @Test
    void isEmpty_false() {
        JEEvent event = new JEEvent("event_name", 500, new JETime(123));
        assertTrue(events.isEmpty());
        events.add(event);
        assertFalse(events.isEmpty());
    }

    @Test
    void add_null() {
        events.add(null);
        JEEvent event = events.removeFirst();
        assertNull(event);
    }
	@Test
	void add_time_zero() {
		JEEvent event = new JEEvent("time_zero", 0, new JETime(0));
		events.add(event);
		JEEvent event1 = events.removeFirst();
		assertEquals(event, event1);
	}

    @Test
    void add_same_event_twice() {
        JEEvent event = new JEEvent("time_zero", 0, new JETime(0));
        events.add(event);
        events.add(event);
        List<JEEvent> eventList = events.getList();
        assertEquals(2,eventList.size());
        assertSame(eventList.get(0),eventList.get(1));
    }

    @Test
    void add_events_with_time_decreasing() {
        LinkedList<JEEvent> event_list = new LinkedList<>();
        event_list.add(new JEEvent("time_threeHundred", 0, new JETime(300)));
        event_list.add(new JEEvent("time_twenty", 0, new JETime(20)));
        event_list.add(new JEEvent("time_one", 0, new JETime(1)));
        event_list.add(new JEEvent("time_zero", 0, new JETime(0)));

        for(int i = 0; i < event_list.size(); i++) {
            events.add(event_list.get(i));
            assertEquals(i+1,events.getSize());
        }

        List<JEEvent> event_list_returned = events.getList();

        for(int i = 0; i < event_list.size(); i++) {
            assertSame(event_list.get(3-i), event_list_returned.get(i));
        }
    }

	@Test
	void removeFirst_empty() {
		JEEvent event = events.removeFirst();
		assertNull(event);
	}

    @Test
    void removeFirst_one_event() {
        JEEvent event = new JEEvent("event_name", 0, new JETime(0));
        events.add(event);
        assertEquals(1,events.getSize());
        JEEvent event_returned = events.removeFirst();
        assertSame(event, event_returned);
        assertTrue(events.isEmpty());
    }
    @Test
    void removeFirst_two_events_same_time() {
        // The two events must be DISTINGUISHABLE. This test used to add the
        // same object twice and assertSame() it back, which passes whichever
        // end of the bucket removeFirst() takes from - so changing the
        // implementation to removeLast() left the entire suite green while
        // breaking the one property JEEventList's javadoc calls load-bearing
        // (same-timestamp events are delivered in arrival order, which the
        // scheduler depends on).
        JEEvent first = new JEEvent("first", 0, new JETime(0));
        JEEvent second = new JEEvent("second", 0, new JETime(0));
        events.add(first);
        events.add(second);
        assertEquals(2, events.getSize());

        JEEvent event_returned = events.removeFirst();

        assertFalse(events.isEmpty());
        assertSame(first, event_returned, "same-timestamp events must come back in arrival order");
        assertSame(second, events.removeFirst(), "and then the second one");
        assertTrue(events.isEmpty());
    }

    @Test
    void removeFirst_preserves_arrival_order_across_a_longer_bucket() {
        // Same property at a length where an off-by-one or a reversal cannot
        // coincidentally produce the right answer.
        JEEvent[] queued = new JEEvent[5];
        for (int i = 0; i < queued.length; i++) {
            queued[i] = new JEEvent("event_" + i, i, new JETime(42));
            events.add(queued[i]);
        }

        for (int i = 0; i < queued.length; i++) {
            assertSame(queued[i], events.removeFirst(), "wrong event at position " + i);
        }
        assertTrue(events.isEmpty());
    }

    @Test
    void removeFirst_two_events_different_times() {
        JEEvent event0 = new JEEvent("event_name", 0, new JETime(0));
        JEEvent event1 = new JEEvent("event_name", 1, new JETime(1));
        events.add(event0);
        events.add(event1);
        assertEquals(2,events.getSize());
        JEEvent event_returned = events.removeFirst();
        assertFalse(events.isEmpty());
        assertSame(event0, event_returned);
        assertNotSame(event1, event_returned);
    }

	@Test
	void remove_event_list_empty() {
        JEEvent event = new JEEvent("event_name", 0, new JETime(0));
	    assertFalse(events.remove(event));
	}

    @Test
    void remove_event_exists_unique() {
        JEEvent event = new JEEvent("event_name", 0, new JETime(0));
        events.add(event);
        boolean wasRemoved = events.remove(event);
        assertTrue(wasRemoved);
    }

    @Test
    void remove_event_exists_not_unique() {
        JEEvent event = new JEEvent("event_name", 0, new JETime(0));
        events.add(event);
        events.add(event);
        assertTrue(events.remove(event));
        assertEquals(1,events.getSize());

        assertTrue(events.remove(event));
        assertTrue(events.isEmpty());

    }

	@Test
	void getSize_empty() {
	    assertTrue(events.isEmpty());
		assertEquals(0, events.getSize());
	}

    @Test
    void getSize_one_event() {
        JEEvent event = new JEEvent("event_name", 0, new JETime(0));
        events.add(event);
        assertEquals(1, events.getSize());
    }

    @Test
    void getSize_two_same_event_time() {
        JEEvent event = new JEEvent("event_name", 0, new JETime(0));
        events.add(event);
        events.add(event);
        assertEquals(2, events.getSize());
    }

    @Test
    void getSize_two_different_event_times() {
        LinkedList<JEEvent> event_list = new LinkedList<>();
        event_list.add(new JEEvent("time_zero", 0, new JETime(0)));
        event_list.add(new JEEvent("time_one", 0, new JETime(1)));
        event_list.add(new JEEvent("time_twenty", 0, new JETime(20)));
        event_list.add(new JEEvent("time_threeHundred", 0, new JETime(300)));

        for(int i = 0; i < event_list.size(); i++) {
            events.add(event_list.get(i));
            assertEquals(i+1, events.getSize());
        }
    }

	@Test
	void getList_empty() {
	    List<JEEvent> eventList = events.getList();
	    assertTrue(eventList.isEmpty());
    }

	@Test
	void getList_one_event() {
		JEEvent event;
		event = new JEEvent("event_name", 0, new JETime(0));
		events.add(event);
		List<JEEvent> eventList = events.getList();
        assertFalse(eventList.isEmpty());
		assertEquals(1,eventList.size());
		assertEquals(event, eventList.get(0));

	}

    @Test
    void add_same_events_twice_using_getList() {
        JEEvent event = new JEEvent("event_name", 0, new JETime(0));
        events.add(event);
        events.add(event);
        List<JEEvent> event_list_returned = events.getList();
        assertFalse(event_list_returned.isEmpty());
        assertEquals(2,event_list_returned.size());
        assertEquals(event, event_list_returned.get(0));
        assertEquals(event, event_list_returned.get(1));
    }

	@Test
	void add_all_events_same_time_using_getList() {
        List<JEEvent> event_list = new ArrayList<>();
		event_list.add(new JEEvent("event_0",0, new JETime(0)));
		event_list.add(new JEEvent("event_1",0, new JETime(0)));
		event_list.add(new JEEvent("event_2",0, new JETime(0)));
        event_list.add(new JEEvent("event_3",0, new JETime(0)));
        for(JEEvent event: event_list) {
           events.add(event);
        }
		List<JEEvent> event_list_returned = events.getList();
		assertEquals(4,event_list_returned.size());
        for(int i = 0; i < 4; i++) {
            assertSame(event_list.get(i), event_list_returned.get(i));
        }
	}

    @Test
    void add_all_events_different_time_added_increasing_time_using_getList() {
        LinkedList<JEEvent> event_list = new LinkedList<>();
        event_list.add(new JEEvent("time_zero", 0, new JETime(0)));
        event_list.add(new JEEvent("time_one", 0, new JETime(1)));
        event_list.add(new JEEvent("time_twenty", 0, new JETime(20)));
        event_list.add(new JEEvent("time_threeHundred", 0, new JETime(300)));
        for(JEEvent event: event_list){
            events.add(event);
        }
        List<JEEvent> event_list_returned = events.getList();
        for(int i = 0; i < event_list.size(); i++){
            assertSame(event_list.get(i), event_list_returned.get(i));
        }
    }

    @Test
    void add_all_events_different_time_added_decreasing_time_using_getList() {
        LinkedList<JEEvent> event_list = new LinkedList<>();
        event_list.add(new JEEvent("time_threeHundred", 0, new JETime(300)));
        event_list.add(new JEEvent("time_twenty", 0, new JETime(20)));
        event_list.add(new JEEvent("time_one", 0, new JETime(1)));
        event_list.add(new JEEvent("time_zero", 0, new JETime(0)));
            for(JEEvent event: event_list){
                events.add(event);
        }
        List<JEEvent> event_list_returned = events.getList();
        for(int i = 0; i < event_list.size(); i++) {
            assertSame(event_list.get(3-i), event_list_returned.get(i));
        }
    }

    @Test
    void add_all_events_different_time_added_time_not_ordered_using_getList() {
        LinkedList<JEEvent> event_list = new LinkedList<>();
        event_list.add(new JEEvent("time_twenty", 0, new JETime(20)));
        event_list.add(new JEEvent("time_zero", 0, new JETime(0)));
        event_list.add(new JEEvent("time_threeHundred", 0, new JETime(300)));
        event_list.add(new JEEvent("time_one", 0, new JETime(1)));

        for(JEEvent event: event_list){
            events.add(event);
        }
        List<JEEvent> event_list_returned = events.getList();
        for(JEEvent event: event_list){
            assertTrue(event_list_returned.contains(event));
        }
    }

    // ---------------------------------------------------------------
    // Bucket lifecycle.
    //
    // The list stores same-timestamp events in a per-timestamp bucket and
    // drops the bucket once it empties. removeFirst()/remove() were
    // optimized to reuse the bucket they already hold instead of looking it
    // up a second time - these pin the observable behavior that rewrite has
    // to preserve, since an emptied-but-not-removed bucket would make
    // isEmpty() lie and strand the scheduler in an infinite loop.
    // ---------------------------------------------------------------

    @Test
    void list_is_empty_again_after_draining_events_at_one_timestamp() {
        events.add(new JEEvent("first", 0, new JETime(5)));
        events.add(new JEEvent("second", 0, new JETime(5)));

        assertNotNull(events.removeFirst());
        assertFalse(events.isEmpty(), "one event of the pair is still queued");
        assertNotNull(events.removeFirst());

        assertTrue(events.isEmpty(), "the emptied timestamp bucket must be dropped, not left behind");
        assertEquals(0, events.getSize());
    }

    @Test
    void list_is_empty_again_after_draining_events_across_timestamps() {
        events.add(new JEEvent("late", 0, new JETime(300)));
        events.add(new JEEvent("early", 0, new JETime(1)));

        assertEquals("early", events.removeFirst().getName(), "earliest timestamp first");
        assertEquals("late", events.removeFirst().getName());

        assertTrue(events.isEmpty());
        assertNull(events.removeFirst(), "draining past the end yields null, not an exception");
    }

    @Test
    void removing_a_specific_event_drops_its_bucket_when_it_was_the_last_one() {
        JEEvent only = new JEEvent("only", 0, new JETime(42));
        events.add(only);

        assertTrue(events.remove(only));

        assertTrue(events.isEmpty(), "removing the last event at a timestamp must drop the bucket");
    }

    @Test
    void removing_one_of_several_events_keeps_the_bucket() {
        JEEvent first = new JEEvent("first", 0, new JETime(42));
        JEEvent second = new JEEvent("second", 0, new JETime(42));
        events.add(first);
        events.add(second);

        assertTrue(events.remove(first));

        assertFalse(events.isEmpty());
        assertEquals(second, events.removeFirst());
        assertTrue(events.isEmpty());
    }

    @Test
    void a_timestamp_can_be_reused_after_its_bucket_was_dropped() {
        // Guards the interaction between bucket removal and re-insertion:
        // if removal left a stale empty bucket, or if re-adding failed to
        // recreate one, this sequence would misbehave.
        events.add(new JEEvent("original", 0, new JETime(7)));
        assertEquals("original", events.removeFirst().getName());
        assertTrue(events.isEmpty());

        events.add(new JEEvent("reused", 0, new JETime(7)));

        assertFalse(events.isEmpty());
        assertEquals("reused", events.removeFirst().getName());
        assertTrue(events.isEmpty());
    }

    @Test
    void interleaved_adds_and_removes_preserve_time_order_and_fifo() {
        events.add(new JEEvent("t10_a", 0, new JETime(10)));
        events.add(new JEEvent("t5", 0, new JETime(5)));
        events.add(new JEEvent("t10_b", 0, new JETime(10)));

        assertEquals("t5", events.removeFirst().getName());

        events.add(new JEEvent("t1", 0, new JETime(1)));

        assertEquals("t1", events.removeFirst().getName(), "a newly added earlier event jumps ahead");
        assertEquals("t10_a", events.removeFirst().getName(), "same timestamp stays FIFO");
        assertEquals("t10_b", events.removeFirst().getName());
        assertTrue(events.isEmpty());
    }

    /** The queue as it was before the heap: a map from time to a FIFO list. Kept here as the reference. */
    private static final class ReferenceQueue {
        private final TreeMap<Long, LinkedList<JEEvent>> buckets = new TreeMap<>();

        void add(JEEvent event) {
            buckets.computeIfAbsent(event.getScheduledTime().getTime(), t -> new LinkedList<>()).add(event);
        }

        JEEvent peekFirst() {
            return buckets.isEmpty() ? null : buckets.firstEntry().getValue().getFirst();
        }

        JEEvent removeFirst() {
            if (buckets.isEmpty()) {
                return null;
            }
            var first = buckets.firstEntry();
            JEEvent event = first.getValue().removeFirst();
            if (first.getValue().isEmpty()) {
                buckets.remove(first.getKey());
            }
            return event;
        }

        boolean remove(JEEvent event) {
            long time = event.getScheduledTime().getTime();
            LinkedList<JEEvent> bucket = buckets.get(time);
            boolean removed = bucket != null && bucket.remove(event);
            if (bucket != null && bucket.isEmpty()) {
                buckets.remove(time);
            }
            return removed;
        }

        List<JEEvent> getList() {
            List<JEEvent> all = new ArrayList<>();
            buckets.values().forEach(all::addAll);
            return all;
        }
    }

    @Test
    void random_adds_removes_and_cancels_behave_like_the_reference_queue() {
        for (int seed = 0; seed < 200; seed++) {
            Random random = new Random(seed);
            ReferenceQueue reference = new ReferenceQueue();
            JEEventList queue = new JEEventList();
            List<JEEvent> known = new ArrayList<>();
            // Few different times give many ties; growth phases push past the initial capacity.
            int spread = 1 + random.nextInt(seed % 3 == 0 ? 3 : 200);
            boolean pastAllowed = seed % 5 == 0;
            long now = 0;
            for (int step = 0; step < 3000; step++) {
                boolean growing = (step / 700) % 2 == 0;
                int action = random.nextInt(100);
                if (action < (growing ? 65 : 35)) {
                    long earliest = pastAllowed ? Math.max(0, now - 3) : now;
                    long time = random.nextInt(3) == 0 ? now : earliest + random.nextInt(spread);
                    JEEvent event = !known.isEmpty() && random.nextInt(50) == 0
                            ? known.get(random.nextInt(known.size())) // the same event queued twice
                            : new JEEvent("e" + step, 0, new JETime(time));
                    known.add(event);
                    reference.add(event);
                    queue.add(event);
                } else if (action < 85) {
                    assertSame(reference.peekFirst(), queue.peekFirst(), "peek, seed " + seed + " step " + step);
                    JEEvent expected = reference.removeFirst();
                    assertSame(expected, queue.removeFirst(), "seed " + seed + " step " + step);
                    if (expected != null) {
                        now = expected.getScheduledTime().getTime();
                    }
                } else if (!known.isEmpty()) {
                    // May be queued, already served or already cancelled.
                    JEEvent victim = known.get(known.size() - 1 - random.nextInt(Math.min(known.size(), 400)));
                    assertEquals(reference.remove(victim), queue.remove(victim), "cancel, seed " + seed + " step " + step);
                }
                if (step % 250 == 0) {
                    assertEquals(reference.getList(), queue.getList(), "content, seed " + seed + " step " + step);
                    assertEquals(reference.getList().size(), queue.getSize());
                    assertEquals(reference.getList().isEmpty(), queue.isEmpty());
                }
            }
            JEEvent expected;
            while ((expected = reference.removeFirst()) != null) {
                assertSame(expected, queue.removeFirst(), "drain, seed " + seed);
            }
            assertTrue(queue.isEmpty());
        }
    }
}
