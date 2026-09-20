package layer2_80211Mac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link JE802_11TransmitQueue}, the bounded FIFO extracted from
 * {@link JE802_11BackoffEntity}.
 *
 * <p>Small enough to test directly, which is the point of having extracted
 * it: the same behaviour was previously reachable only by driving a whole
 * backoff entity through a scheduler run.
 */
class JE802_11TransmitQueueTest {

  /**
   * Enqueue time for the tests that do not care about it. The queue needs one
   * for {@link JE802_11TransmitQueue#removeExpired}; ordering and capacity
   * behaviour is independent of it.
   */
  private static final kernel.JETime AT_START = new kernel.JETime(0.0);

  private static kernel.JETime ms(double value) {
    return new kernel.JETime(value);
  }

  private static JE802_11Mpdu frame(long seqNo) {
    return new JE802_11Mpdu(1, 2, JE802_11Mpdu.JE80211MpduType.data, seqNo, 1000, 34, 2, 7,
        new java.util.ArrayList<>(), new kernel.JETime(0.0), null);
  }

  @Test
  void frames_come_out_in_the_order_they_went_in() {
    JE802_11TransmitQueue queue = new JE802_11TransmitQueue(10);
    queue.enqueue(frame(1), AT_START);
    queue.enqueue(frame(2), AT_START);

    assertEquals(1L, queue.dequeue().getSeqNo());
    assertEquals(2L, queue.dequeue().getSeqNo());
  }

  @Test
  @DisplayName("the queue fills at its configured capacity, not one past it")
  void it_reports_full_at_capacity() {
    // The boundary that decides whether a frame is carried or discarded, so
    // an off-by-one here shows up directly in the delivery ratio a student
    // measures - and would look like a property of the medium rather than a
    // bug in the queue.
    JE802_11TransmitQueue queue = new JE802_11TransmitQueue(2);

    assertFalse(queue.isFull());
    queue.enqueue(frame(1), AT_START);
    assertFalse(queue.isFull(), "one of two slots used is not full");
    queue.enqueue(frame(2), AT_START);
    assertTrue(queue.isFull(), "two of two slots used is full");
  }

  @Test
  void a_zero_capacity_queue_is_full_from_the_start() {
    // Degenerate but reachable - queuesize="0" in a scenario is accepted by
    // the DTD. `>=` gives the right answer here where `==` would too, but
    // the original comparison was `>=` and this pins it either way.
    assertTrue(new JE802_11TransmitQueue(0).isFull());
  }

  @Test
  void clearing_discards_everything_and_reports_empty() {
    // Used when a station switches channel: whatever was queued for the old
    // channel is dropped rather than carried over.
    JE802_11TransmitQueue queue = new JE802_11TransmitQueue(10);
    queue.enqueue(frame(1), AT_START);
    queue.enqueue(frame(2), AT_START);

    assertEquals(2, queue.size());
    queue.clear();

    assertTrue(queue.isEmpty());
    assertEquals(0, queue.size());
  }

  @Test
  void capacity_is_reported_separately_from_occupancy() {
    // JE802_11BackoffEntity exposes both - getQueueSize() is the capacity
    // and getCurrentQueueSize() the occupancy, a naming pair that is easy to
    // read backwards.
    JE802_11TransmitQueue queue = new JE802_11TransmitQueue(5);
    queue.enqueue(frame(1), AT_START);

    assertEquals(5, queue.capacity());
    assertEquals(1, queue.size());
  }

  @org.junit.jupiter.api.Nested
  @DisplayName("MSDU lifetime expiry")
  class Expiry {

    /** What every scenario in the tree declares. */
    private final kernel.JETime lifetime = ms(1000.0);

    @Test
    void nothing_expires_before_the_lifetime_has_elapsed() {
      JE802_11TransmitQueue queue = new JE802_11TransmitQueue(10);
      queue.enqueue(frame(1), ms(0.0));

      assertTrue(queue.removeExpired(ms(999.0), lifetime).isEmpty());
      assertEquals(1, queue.size());
    }

    @Test
    void a_frame_exactly_at_the_lifetime_is_kept() {
      // The boundary, pinned deliberately rather than left to fall out of an
      // operator. 802.11 describes the lifetime as the time after which the
      // MSDU is discarded, so reaching it is not yet exceeding it. Both
      // readings are defensible; what is not defensible is nobody knowing
      // which one the code implements.
      JE802_11TransmitQueue queue = new JE802_11TransmitQueue(10);
      queue.enqueue(frame(1), ms(0.0));

      assertTrue(queue.removeExpired(ms(1000.0), lifetime).isEmpty());
      assertEquals(1, queue.removeExpired(ms(1000.001), lifetime).size());
    }

    @Test
    void an_expired_frame_is_removed_and_returned() {
      JE802_11TransmitQueue queue = new JE802_11TransmitQueue(10);
      queue.enqueue(frame(7), ms(0.0));

      java.util.List<JE802_11Mpdu> expired = queue.removeExpired(ms(1500.0), lifetime);

      assertEquals(1, expired.size());
      assertEquals(7L, expired.get(0).getSeqNo());
      assertTrue(queue.isEmpty(), "an expired frame must not still be queued");
    }

    @Test
    void only_the_expired_prefix_goes_and_the_rest_stay_in_order() {
      // The property that makes a prefix scan complete rather than an
      // approximation: enqueue times are non-decreasing, so everything
      // expired is at the head. If this ever failed, frames would be dropped
      // out of order and the survivors would come out shuffled.
      JE802_11TransmitQueue queue = new JE802_11TransmitQueue(10);
      queue.enqueue(frame(1), ms(0.0));
      queue.enqueue(frame(2), ms(500.0));
      queue.enqueue(frame(3), ms(900.0));

      java.util.List<JE802_11Mpdu> expired = queue.removeExpired(ms(1600.0), lifetime);

      assertEquals(2, expired.size());
      assertEquals(1L, expired.get(0).getSeqNo());
      assertEquals(2L, expired.get(1).getSeqNo());
      assertEquals(1, queue.size());
      assertEquals(3L, queue.dequeue().getSeqNo());
    }

    @Test
    void expiry_frees_space_so_the_queue_stops_reporting_full() {
      // Why expiry is also checked when a frame is offered, not only when the
      // queue is serviced: a queue full of frames that will never be sent
      // must not reject fresh ones.
      JE802_11TransmitQueue queue = new JE802_11TransmitQueue(2);
      queue.enqueue(frame(1), ms(0.0));
      queue.enqueue(frame(2), ms(1.0));
      assertTrue(queue.isFull());

      queue.removeExpired(ms(2000.0), lifetime);

      assertFalse(queue.isFull());
      assertTrue(queue.isEmpty());
    }

    @Test
    void a_zero_or_negative_lifetime_disables_expiry_rather_than_dropping_everything() {
      // 802.11 gives no meaning to a zero lifetime, and a scenario typo that
      // silently discarded every frame a station ever queued would be a
      // spectacular way to produce plausible-looking nothing.
      JE802_11TransmitQueue queue = new JE802_11TransmitQueue(10);
      queue.enqueue(frame(1), ms(0.0));

      assertTrue(queue.removeExpired(ms(9999.0), ms(0.0)).isEmpty());
      assertTrue(queue.removeExpired(ms(9999.0), ms(-5.0)).isEmpty());
      assertTrue(queue.removeExpired(ms(9999.0), null).isEmpty());
      assertEquals(1, queue.size(), "nothing should have been dropped");
    }

    @Test
    void an_empty_queue_expires_nothing_and_does_not_fall_over() {
      JE802_11TransmitQueue queue = new JE802_11TransmitQueue(10);

      assertTrue(queue.removeExpired(ms(9999.0), lifetime).isEmpty());
    }
  }
}
