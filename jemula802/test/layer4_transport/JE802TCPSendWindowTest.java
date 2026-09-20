package layer4_transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for {@link JE802TCPSender#isInSendWindow}.
 *
 * <p>Sequence numbers index a fixed-size retransmission buffer modulo its
 * length, so the send window is an arc on a circle and can wrap past the end
 * of the buffer. Whether a packet is inside it decides whether it is sent at
 * all, which makes this the gate in front of every transmission the sender
 * makes.
 *
 * <p>It replaced a three-way disjunction carrying a comment that it "looks
 * nearly always true". It was: the last of its three terms compared the slot
 * against {@code cwMin + cwSize} without reducing modulo the buffer length,
 * so for any window not near the end of the buffer it admitted essentially
 * everything and the window stopped limiting anything.
 */
class JE802TCPSendWindowTest {

  private static final int BUFFER = 16;

  private static boolean inWindow(long seqNo, int cwMin, int cwSize) {
    return JE802TCPSender.isInSendWindow(seqNo, cwMin, cwSize, BUFFER);
  }

  @Test
  @DisplayName("a window that does not wrap admits exactly its own slots")
  void an_unwrapped_window_admits_only_its_own_slots() {
    // Window [4, 8): slots 4,5,6,7 in, everything else out.
    for (int slot = 0; slot < BUFFER; slot++) {
      boolean expected = slot >= 4 && slot < 8;
      assertEquals(expected, inWindow(slot, 4, 4),
          "slot " + slot + " against window [4,8)");
    }
  }

  @Test
  @DisplayName("a window that wraps past the end of the buffer admits both arcs")
  void a_wrapped_window_admits_both_ends() {
    // Window [14, 18) on a 16-slot buffer: slots 14, 15, 0, 1.
    //
    // This is the case the two halves of the old condition were groping at,
    // and the reason a single range check is not enough.
    for (int slot = 0; slot < BUFFER; slot++) {
      boolean expected = slot >= 14 || slot < 2;
      assertEquals(expected, inWindow(slot, 14, 4),
          "slot " + slot + " against wrapped window [14,18)");
    }
  }

  @Test
  @DisplayName("slots outside a mid-buffer window are excluded - the case the old test let through")
  void the_window_actually_excludes_something() {
    // THE regression. Under the old condition the third disjunct was
    // `slot < cwMin + cwSize` with no modulo, so with cwMin=4, cwSize=4 every
    // slot below 8 was admitted regardless of the other terms, and slots
    // 8..15 were admitted by the first term `slot >= cwMin`. The window
    // excluded nothing at all.
    assertFalse(inWindow(0, 4, 4), "slot 0 is below the window");
    assertFalse(inWindow(3, 4, 4), "slot 3 is just below the window");
    assertFalse(inWindow(8, 4, 4), "slot 8 is just above the window");
    assertFalse(inWindow(15, 4, 4), "slot 15 is well above the window");
  }

  @Test
  void sequence_numbers_beyond_the_buffer_wrap_onto_their_slot() {
    // Sequence numbers grow without bound; the buffer does not. A sequence
    // number maps to a slot, and the window is expressed in slots.
    assertEquals(inWindow(5, 4, 4), inWindow(5 + BUFFER, 4, 4));
    assertEquals(inWindow(5, 4, 4), inWindow(5 + 10L * BUFFER, 4, 4));
    assertTrue(inWindow(BUFFER + 4L, 4, 4), "slot 4 reached by a wrapped sequence number");
  }

  @Test
  @DisplayName("a window at least as large as the buffer admits everything")
  void a_full_window_admits_every_slot() {
    // Reachable: cwSize is clamped to buffer.length elsewhere in the sender.
    // Without the early return the modulo arithmetic would compute
    // start == end and answer the opposite.
    for (int slot = 0; slot < BUFFER; slot++) {
      assertTrue(inWindow(slot, 0, BUFFER), "slot " + slot + " with a full window");
      assertTrue(inWindow(slot, 7, BUFFER), "slot " + slot + " with a full window offset to 7");
    }
  }

  @Test
  void an_empty_window_admits_nothing() {
    // The degenerate counterpart of the full window, and the other case where
    // start == end would otherwise give the wrong answer.
    for (int slot = 0; slot < BUFFER; slot++) {
      assertFalse(inWindow(slot, 4, 0), "an empty window must admit nothing");
    }
  }

  @Test
  @DisplayName("the window admits exactly cwSize slots, wherever it sits")
  void the_window_size_is_respected_at_every_offset() {
    // The invariant that ties the two branches together: however the window
    // is positioned, it admits its own size and no more. An off-by-one in
    // either branch shows up here even if the branch-specific tests above
    // were written to agree with the same mistake.
    for (int cwMin = 0; cwMin < BUFFER; cwMin++) {
      for (int cwSize = 1; cwSize < BUFFER; cwSize++) {
        int admitted = 0;
        for (int slot = 0; slot < BUFFER; slot++) {
          if (inWindow(slot, cwMin, cwSize)) {
            admitted++;
          }
        }
        assertEquals(cwSize, admitted,
            "window [" + cwMin + "," + (cwMin + cwSize) + ") admitted " + admitted + " slots");
      }
    }
  }
}
