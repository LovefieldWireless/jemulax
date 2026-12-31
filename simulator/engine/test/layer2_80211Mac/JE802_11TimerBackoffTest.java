package layer2_80211Mac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import kernel.JEEventScheduler;
import kernel.JETime;

/**
 * Tests for {@link JE802_11TimerBackoff} — the countdown that makes a shared
 * medium usable.
 *
 * <p><b>Why this is worth its own test class.</b> {@code JETimerTest} in the
 * kernel covers generic start/pause/resume. It does not cover what 802.11
 * adds on top, which is the part that matters pedagogically and the part a
 * decomposition of {@link JE802_11BackoffEntity} would most easily break:
 * a backoff does not restart when the medium goes busy, it <em>freezes</em>,
 * and a station that has already waited nine slots keeps that credit.
 *
 * <p>That is what makes the scheme fair over time rather than only on
 * average, and it is the reason a station which has been waiting longer wins
 * the medium against one that has just arrived. Nothing tested it.
 *
 * <p>The slot time is deliberately a round 1ms here rather than the 9us of
 * real 802.11a, so that "one slot" is visible in the assertions instead of
 * being buried in floating point.
 */
class JE802_11TimerBackoffTest {

  private static final JETime SLOT = new JETime(1.0);

  private JEEventScheduler scheduler;
  private JE802_11TimerBackoff backoff;

  @BeforeEach
  void setUp() {
    scheduler = new JEEventScheduler();
    scheduler.setEmulationEnd(new JETime(10000.0));
    // GUI and owning entity are null: both are only touched inside
    // `if (theUniqueGui != null)` guards, so a headless timer is a supported
    // configuration rather than a test-only hack.
    backoff = new JE802_11TimerBackoff(scheduler, new Random(7), null, 1, 2,
        "backoff_expired_ind", 0, SLOT, null);
  }

  @Test
  @DisplayName("starting a backoff draws a whole number of slots")
  void a_started_backoff_is_a_whole_number_of_slots() {
    backoff.start(15, false);

    double remaining = backoff.getRemainingInterval().getTimeMs();
    assertEquals(remaining, Math.rint(remaining), 1e-9,
        "a backoff is counted in slots, so it must be a whole multiple of the slot time");
    assertTrue(remaining >= 0.0 && remaining <= 15 * SLOT.getTimeMs(),
        "the draw must fall inside [0, CW) slots, got " + remaining);
  }

  @Test
  @DisplayName("a busy medium at start time pauses the backoff immediately")
  void starting_while_the_medium_is_busy_pauses_at_once() {
    // The station draws its backoff and then does not count it down, because
    // it cannot: the medium is already in use. Passing cca_busy at start is
    // how the entity expresses that.
    backoff.start(15, true);

    assertTrue(backoff.is_paused(),
        "a backoff started on a busy medium must not be counting down");
  }

  @Test
  @DisplayName("pausing preserves the remaining count - a backoff freezes, it does not restart")
  void pausing_preserves_the_credit_already_earned() {
    // THE property. If a backoff restarted on every interruption, a station
    // on a busy medium would be repeatedly sent back to a fresh random draw
    // and could be starved indefinitely, while a station that happened to
    // arrive during a quiet moment would win. Freezing is what converts
    // "random" into "fair over time".
    backoff.start(15, false);
    double beforePause = backoff.getRemainingInterval().getTimeMs();

    backoff.pause();

    assertEquals(beforePause, backoff.getRemainingInterval().getTimeMs(), 1e-9,
        "pausing must not discard the slots already waited");
    assertTrue(backoff.is_paused());
  }

  @Test
  @DisplayName("resuming costs exactly one slot")
  void resuming_decrements_by_one_slot() {
    // 802.11's counter decrements once per idle slot, and a resume is the
    // station observing one such slot. Pinned as an exact value because the
    // alternative readings - resume as a pure continuation, or as a decrement
    // of something other than one slot - are both plausible from the name and
    // both wrong.
    backoff.start(15, false);
    backoff.pause();
    double beforeResume = backoff.getRemainingInterval().getTimeMs();

    backoff.resume(false);

    assertEquals(beforeResume - SLOT.getTimeMs(),
        backoff.getRemainingInterval().getTimeMs(), 1e-9,
        "one resume is one idle slot observed");
    assertFalse(backoff.is_paused(), "an idle medium means the countdown continues");
  }

  @Test
  @DisplayName("a backoff drawn on a busy medium keeps all its slots")
  void a_backoff_drawn_while_busy_loses_no_slot() {
    // IEEE 802.11 10.23.2: k is uniform over 0..CW, and the station sends k idle
    // slots after the AIFS. Nothing was counted down before the medium became idle.
    Random random = new Random(7);
    for (int i = 0; i < 4000; i++) {
      JE802_11TimerBackoff timer = new JE802_11TimerBackoff(scheduler, random, null, 1, 2,
          "backoff_expired_ind", 0, SLOT, null);
      timer.start(4, true);
      double drawn = timer.getRemainingInterval().getTimeMs();
      timer.resume(false);
      assertEquals(drawn, timer.getRemainingInterval().getTimeMs(), 1e-9, "slots drawn while busy");
      timer.pause();
      timer.resume(false); // from here on, an interruption costs the slot that had started
      assertEquals(Math.max(drawn - 1, 0), timer.getRemainingInterval().getTimeMs(), 1e-9);
      timer.stop();
    }
  }

  @Test
  @DisplayName("a slot interrupted by a busy medium does not count")
  void an_interrupted_slot_is_not_counted_down() {
    // IEEE 802.11: if the medium becomes busy at any time during a slot, the
    // backoff does not decrement for that slot. After 2.5 slots, two are done.
    backoff.start(1023, false);
    double drawn = backoff.getRemainingInterval().getTimeMs();
    assertTrue(drawn > 3, "the seeded draw must outlast the interruption");
    scheduler.queue_event(new kernel.JEEvent("busy", new kernel.JEEventHandler(scheduler, new Random(1)) {
      @Override public void event_handler(kernel.JEEvent event) {
        backoff.pause();
        backoff.resume(false);
        backoff.pause();
      }
    }, new JETime(2.5)));

    scheduler.start();

    assertEquals(drawn - 2 - 1, backoff.getRemainingInterval().getTimeMs(), 1e-9,
        "two whole slots passed, and the resume observes one more");
  }

  @Test
  @DisplayName("resuming onto a still-busy medium re-pauses without spending the slot twice")
  void resuming_while_busy_pauses_again() {
    backoff.start(15, false);
    backoff.pause();

    backoff.resume(true);

    assertTrue(backoff.is_paused(),
        "if the medium is still busy the backoff must stop again immediately");
  }

  @Test
  @DisplayName("the countdown floors at zero rather than going negative")
  void repeated_resumes_settle_at_zero() {
    // A backoff of n slots resumed more than n times must not wrap into a
    // negative interval, which would schedule an expiry in the past and abort
    // the run through JEEventScheduler's "time already ahead of event time"
    // guard.
    backoff.start(2, false);

    for (int i = 0; i < 10; i++) {
      if (!backoff.is_paused()) {
        backoff.pause();
      }
      backoff.resume(false);
      assertTrue(backoff.getRemainingInterval().getTimeMs() >= 0.0,
          "remaining interval went negative on resume " + i);
    }
    assertEquals(0.0, backoff.getRemainingInterval().getTimeMs(), 1e-9);
  }
}
