package layer3_network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import kernel.JETime;
import layer2_80211Mac.JE802HopInfo;

/**
 * Tests for {@link JE802RoutingTableEntry}, one row of an AODV routing table.
 *
 * <p>Most of this class is accessors and is not worth pinning. Four methods
 * are not: {@code updateExpiryTime} is monotonic rather than a plain
 * assignment, {@code increaseLinkLostCount} decides when a link counts as
 * broken, {@code addPrecursor} de-duplicates, and
 * {@code setDestinationChannel} replaces the address object instead of
 * mutating it. Each is a one-liner that reads like a setter and is not one,
 * which is exactly the kind of thing a cleanup pass flattens by accident.
 */
class JE802RoutingTableEntryTest {

  private static final int CHANNEL = 6;

  private static JE802HopInfo hop(int address) {
    return new JE802HopInfo(address, CHANNEL);
  }

  private static JE802RoutingTableEntry entryExpiringAt(double expiry_ms) {
    return new JE802RoutingTableEntry(hop(9), 5L, hop(2), new JETime(expiry_ms), 3);
  }

  @Test
  @DisplayName("a later expiry time extends the route's life")
  void updateExpiryTime_accepts_a_later_time() {
    JE802RoutingTableEntry entry = entryExpiringAt(1000.0);

    entry.updateExpiryTime(new JETime(2000.0));

    assertEquals(2000.0, entry.getExpiryTime().getTimeMs(), 1e-9,
        "traffic over a route should push its expiry out");
  }

  @Test
  @DisplayName("an earlier expiry time is ignored - a lifetime is never shortened")
  void updateExpiryTime_refuses_to_move_the_deadline_backwards() {
    // THE reason this method is not `this.expiryTime = newExpiryTime`.
    //
    // Several unrelated code paths call it, and they do not agree on how far
    // ahead they are looking: a data packet extends a route by
    // ACTIVE_ROUTE_TIMEOUT from now, while a route reply may carry a lifetime
    // computed at a node several hops away and therefore already partly
    // spent. Without the guard, a short-lived update arriving after a
    // long-lived one would pull a healthy route's deadline back in and could
    // expire a route that is demonstrably in use - the opposite of what the
    // caller intended by touching it at all.
    JE802RoutingTableEntry entry = entryExpiringAt(2000.0);

    entry.updateExpiryTime(new JETime(1000.0));

    assertEquals(2000.0, entry.getExpiryTime().getTimeMs(), 1e-9,
        "a shorter lifetime must not overwrite a longer one already granted");
  }

  @Test
  @DisplayName("an equal expiry time is a no-op, not an extension")
  void updateExpiryTime_uses_strictly_later() {
    // `isLaterThan` rather than `!isEarlierThan`. Indistinguishable in
    // outcome here, but it pins the comparison so that a rewrite to
    // `>=` semantics is visible rather than silent.
    JE802RoutingTableEntry entry = entryExpiringAt(1500.0);

    entry.updateExpiryTime(new JETime(1500.0));

    assertEquals(1500.0, entry.getExpiryTime().getTimeMs(), 1e-9);
  }

  @Test
  @DisplayName("a link is declared broken on the configured loss, not before")
  void increaseLinkLostCount_fires_exactly_at_the_threshold() {
    // Returning true is what triggers route invalidation and a RERR flood, so
    // an off-by-one here either tears down routes a transmission early or
    // keeps forwarding into a link that is already gone. Read from the
    // constant rather than hardcoded, because it is public mutable state that
    // a scenario can change.
    int threshold = JE802RoutingConstants.LINK_BREAK_AFTER_LOSS;
    JE802RoutingTableEntry entry = entryExpiringAt(1000.0);

    for (int loss = 1; loss < threshold; loss++) {
      assertFalse(entry.increaseLinkLostCount(),
          "loss " + loss + " of " + threshold + " must not yet declare the link broken");
    }

    assertTrue(entry.increaseLinkLostCount(),
        "the " + threshold + "th consecutive loss declares the link broken");
  }

  @Test
  @DisplayName("a successful transmission clears the loss count")
  void resetLinkLostCount_puts_the_entry_back_to_zero() {
    // Losses must be *consecutive*. Without the reset, a route that loses one
    // frame every thousand would eventually be torn down despite working.
    int threshold = JE802RoutingConstants.LINK_BREAK_AFTER_LOSS;
    JE802RoutingTableEntry entry = entryExpiringAt(1000.0);
    for (int loss = 1; loss < threshold; loss++) {
      entry.increaseLinkLostCount();
    }

    entry.resetLinkLostCount();

    assertFalse(entry.increaseLinkLostCount(),
        "after a success the count starts again, so the next loss is the first");
  }

  @Test
  @DisplayName("the same precursor is only recorded once")
  void addPrecursor_deduplicates() {
    // The precursor list is who gets told when this route breaks. A duplicate
    // means a duplicate RERR to the same neighbour.
    JE802RoutingTableEntry entry = entryExpiringAt(1000.0);

    entry.addPrecursor(hop(4));
    entry.addPrecursor(hop(4));

    assertEquals(1, entry.getPrecursorList().size());
  }

  @Test
  @DisplayName("precursors are distinguished by channel as well as address")
  void addPrecursor_treats_a_different_channel_as_a_different_precursor() {
    // Falls out of JE802HopInfo.equals comparing both fields. Worth pinning
    // because it is not obviously right: in a multi-channel scenario the same
    // physical station reached on two channels occupies two slots here and
    // would receive two route errors. That is current behaviour, not an
    // endorsement of it.
    JE802RoutingTableEntry entry = entryExpiringAt(1000.0);

    entry.addPrecursor(new JE802HopInfo(4, 1));
    entry.addPrecursor(new JE802HopInfo(4, 11));

    assertEquals(2, entry.getPrecursorList().size(),
        "de-duplication is by (address, channel), not by address alone");
  }

  @Test
  @DisplayName("changing the destination channel replaces the address object")
  void setDestinationChannel_does_not_mutate_the_original_hop_info() {
    // JE802HopInfo is immutable, so this setter cannot edit in place - it
    // builds a new one. Anything still holding the old reference keeps seeing
    // the old channel, which is the intended consequence of the immutability
    // and the reason this is not a plain field assignment.
    JE802HopInfo original = hop(9);
    JE802RoutingTableEntry entry =
        new JE802RoutingTableEntry(original, 5L, hop(2), new JETime(1000.0), 3);

    entry.setDestinationChannel(11);

    assertEquals(11, entry.getDA().getChannel(), "the entry sees the new channel");
    assertEquals(9, entry.getDA().getAddress(), "the address is carried over unchanged");
    assertEquals(CHANNEL, original.getChannel(), "the caller's own object is untouched");
  }

  @Test
  @DisplayName("a new entry is invalid until something vouches for it")
  void a_fresh_entry_starts_invalid_with_no_trusted_sequence_number() {
    // The constructor takes a destination sequence number but does not mark
    // it trusted: `validDestSeqNo` stays false until a caller says otherwise.
    // That is what lets AODV store "I have heard of this node" separately
    // from "I know how fresh my information about it is".
    JE802RoutingTableEntry entry = entryExpiringAt(1000.0);

    assertFalse(entry.isValid(), "an entry must be explicitly validated");
    assertFalse(entry.isValidDestSeqNo(), "a supplied sequence number is not automatically trusted");
    assertTrue(entry.isRepairable(), "but a route is assumed repairable until proven otherwise");
  }
}
