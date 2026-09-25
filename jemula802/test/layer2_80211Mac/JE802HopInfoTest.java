package layer2_80211Mac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Contract tests for {@link JE802HopInfo}, the (address, channel) pair used
 * as a routing hop identifier.
 *
 * <p>The class carries a hand-written {@code equals}/{@code hashCode} pair.
 * Nothing puts it in a hash-based collection today, which is exactly why the
 * contract is worth locking down now: the failure mode of a broken
 * {@code hashCode} is not a compile error or an exception, it is routes
 * silently going missing the first time someone writes
 * {@code new HashSet<JE802HopInfo>()}.
 */
class JE802HopInfoTest {

  @Test
  void equal_hops_are_equal_and_share_a_hash_code() {
    JE802HopInfo first = new JE802HopInfo(5, 6);
    JE802HopInfo second = new JE802HopInfo(5, 6);

    assertEquals(first, second);
    assertEquals(first.hashCode(), second.hashCode(),
        "equal objects MUST have equal hash codes - this is the half that breaks silently");
  }

  @Test
  void hops_differing_in_either_field_are_not_equal() {
    JE802HopInfo reference = new JE802HopInfo(5, 6);

    assertNotEquals(reference, new JE802HopInfo(5, 11), "same address, different channel");
    assertNotEquals(reference, new JE802HopInfo(7, 6), "different address, same channel");
  }

  @Test
  void equals_is_reflexive_symmetric_and_null_safe() {
    JE802HopInfo hop = new JE802HopInfo(5, 6);
    JE802HopInfo same = new JE802HopInfo(5, 6);

    assertEquals(hop, hop);
    assertTrue(hop.equals(same) && same.equals(hop));
    assertFalse(hop.equals(null));
    assertFalse(hop.equals("not a hop"));
  }

  @Test
  void behaves_correctly_as_a_hash_set_member() {
    // The scenario the hashCode exists for. If address and channel were not
    // both mixed in, distinct hops would collide or duplicates would survive.
    Set<JE802HopInfo> hops = new HashSet<>();
    hops.add(new JE802HopInfo(5, 6));
    hops.add(new JE802HopInfo(5, 6)); // duplicate, must not grow the set
    hops.add(new JE802HopInfo(5, 11));
    hops.add(new JE802HopInfo(7, 6));

    assertEquals(3, hops.size());
    assertTrue(hops.contains(new JE802HopInfo(5, 6)),
        "lookup by an equal-but-distinct instance must succeed");
  }

  @Test
  void behaves_correctly_as_a_hash_map_key() {
    Map<JE802HopInfo, String> routes = new HashMap<>();
    routes.put(new JE802HopInfo(5, 6), "via A");
    routes.put(new JE802HopInfo(5, 6), "via B"); // same key: replaces

    assertEquals(1, routes.size());
    assertEquals("via B", routes.get(new JE802HopInfo(5, 6)));
  }

  @Test
  void the_two_fields_do_not_cancel_each_other_out_in_the_hash() {
    // 31*address + channel: a weaker mix (say address + channel) would make
    // (5,6) and (6,5) collide. Not fatal for a HashMap, but worth pinning
    // since these are small adjacent integers, precisely the input pattern
    // that makes weak hashes degenerate.
    assertNotEquals(new JE802HopInfo(5, 6).hashCode(), new JE802HopInfo(6, 5).hashCode());
  }

  @Test
  void equalsAddr_compares_only_the_address() {
    // A deliberately looser comparison than equals(), used where any channel
    // on the right station counts as the same next hop.
    JE802HopInfo onChannel6 = new JE802HopInfo(5, 6);
    JE802HopInfo onChannel11 = new JE802HopInfo(5, 11);

    assertTrue(onChannel6.equalsAddr(onChannel11), "same station, different channel");
    assertNotEquals(onChannel6, onChannel11, "...but they are NOT fully equal");
    assertFalse(onChannel6.equalsAddr(new JE802HopInfo(9, 6)));
  }

  @Test
  void accessors_return_what_was_constructed() {
    JE802HopInfo hop = new JE802HopInfo(42, 11);

    assertEquals(42, hop.getAddress());
    assertEquals(11, hop.getChannel());
  }

  @Test
  void toString_shows_both_fields() {
    // Appears in routing debug output, where an ambiguous rendering would
    // make traces harder to read.
    assertEquals("(5,6)", new JE802HopInfo(5, 6).toString());
  }
}
