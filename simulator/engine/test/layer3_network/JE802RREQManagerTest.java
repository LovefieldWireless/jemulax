package layer3_network;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Random;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import kernel.JEEventScheduler;
import kernel.JETime;
import layer2_80211Mac.JE802HopInfo;

/**
 * Tests for {@link JE802RREQManager}'s duplicate suppression.
 *
 * <p>Route discovery is a flood, and this class is what stops it becoming an
 * infinite one. Two things must be treated as duplicates: a request already
 * seen (same originator and request id, still within its lifetime), and
 * <em>this station's own</em> request coming back around a cycle.
 *
 * <p>The owning {@link JE802RouteManager} is passed as {@code null} here. It
 * is only dereferenced by {@code event_handler}, which these tests do not
 * reach - so a null keeps the setup honest about what is actually under test
 * rather than dragging a whole station in to satisfy a constructor.
 */
class JE802RREQManagerTest {

  private static final int CHANNEL = 6;

  private JEEventScheduler scheduler;
  private JE802HopInfo self;
  private JE802RREQManager manager;

  private static JE802HopInfo hop(int address) {
    return new JE802HopInfo(address, CHANNEL);
  }

  @BeforeEach
  void setUp() {
    scheduler = new JEEventScheduler();
    scheduler.setEmulationEnd(new JETime(100000.0));
    self = hop(1);
    manager = new JE802RREQManager(null, scheduler, new Random(4), self);
  }

  /** A request originated by {@code source} looking for {@code destination}. */
  private JE802RREQPacket request(JE802HopInfo source, JE802HopInfo destination, long rreqId) {
    return new JE802RREQPacket(source, destination, 0, rreqId, 1L, 0L);
  }

  @Test
  @DisplayName("this station's own request coming back is always a duplicate")
  void a_station_never_re_floods_its_own_request() {
    // THE regression, and the reason this test class exists.
    //
    // The self-check used to be the right-hand side of an || whose left-hand
    // side was a three-term &&, all inside the loop over remembered
    // requests. Because && binds tighter than ||, the condition read
    // (seenBefore && sameOriginator && unexpired) || isMine - so for this
    // station's own request the body ran against whatever entry the
    // iteration happened to be on and returned a verdict computed from an
    // UNRELATED request's hop count.
    //
    // With nothing remembered the loop did not run at all and the method
    // answered "not a duplicate", which is this case: a station re-floods
    // its own request, and every neighbour that hears it floods again.
    JE802RREQPacket mine = request(self, hop(9), 1L);

    assertTrue(manager.isDuplicateRREQ(mine),
        "a station must never re-flood a request it originated itself");
  }

  @Test
  @DisplayName("the self-check does not depend on what else has been seen")
  void an_own_request_is_a_duplicate_even_with_other_requests_remembered() {
    // The same property with the list non-empty, which is the other half of
    // the old bug: the answer used to come from an unrelated entry's hop
    // count, so it depended on what happened to be remembered.
    manager.addRREQ(request(hop(7), hop(9), 1L));
    manager.addRREQ(request(hop(8), hop(9), 2L));

    assertTrue(manager.isDuplicateRREQ(request(self, hop(9), 3L)),
        "whether a station re-floods its own request must not depend on the buffer contents");
  }

  @Test
  void a_request_never_seen_before_is_not_a_duplicate() {
    // The other side of the coin - suppression that suppressed everything
    // would stop route discovery working at all.
    assertFalse(manager.isDuplicateRREQ(request(hop(7), hop(9), 1L)));
  }

  @Test
  @DisplayName("a request already seen is a duplicate when it arrives by a longer path")
  void a_repeat_of_a_remembered_request_is_suppressed() {
    // Same originator and request id. The copy arriving second has travelled
    // further, so it is suppressed - that is how a flood collapses to a tree
    // rather than circulating around every cycle in the topology.
    JE802RREQPacket first = request(hop(7), hop(9), 1L);
    manager.addRREQ(first);

    JE802RREQPacket sameRequestLongerPath = request(hop(7), hop(9), 1L);
    sameRequestLongerPath.incrementHopCount();

    assertTrue(manager.isDuplicateRREQ(sameRequestLongerPath));
  }

  @Test
  @DisplayName("a different originator with the same request id is not a duplicate")
  void request_ids_are_only_unique_per_originator() {
    // Each station numbers its own requests from 1, so an id alone means
    // nothing - the pair (originator, id) is the identity. Treating the id
    // as globally unique would make one station's discovery silently
    // suppress another's.
    manager.addRREQ(request(hop(7), hop(9), 1L));

    assertFalse(manager.isDuplicateRREQ(request(hop(8), hop(9), 1L)),
        "station 8's request 1 is a different request from station 7's request 1");
  }

  @Test
  @DisplayName("route discovery gives up after the configured number of attempts")
  void retries_are_bounded() {
    // RFC 3561 section 6.3. Discovery used to retry forever: an expiring
    // request scheduled another with nothing counting attempts, so a
    // destination that simply is not there produced a flood every
    // PATH_DISCOVERY_TIME for the whole run - and since each attempt built a
    // JETimer, and this kernel registers handlers permanently with no way to
    // deregister one, an unbounded retry was an unbounded handler leak too.
    // RREQ_RETRIES counts retries BEYOND the first attempt, so the budget is
    // one original broadcast plus that many more.
    int broadcastsAllowed = JE802RoutingConstants.RREQ_RETRIES + 1;
    JE802HopInfo unreachable = hop(99);

    for (int broadcast = 1; broadcast <= broadcastsAllowed; broadcast++) {
      assertTrue(manager.mayRetryRREQ(unreachable),
          "broadcast " + broadcast + " of " + broadcastsAllowed + " should be allowed");
      manager.addRREQ(request(self, unreachable, (long) broadcast));
    }

    assertFalse(manager.mayRetryRREQ(unreachable),
        "after the original request and " + JE802RoutingConstants.RREQ_RETRIES
            + " retries the station must give up");
  }

  @Test
  @DisplayName("finding the destination restores a full retry budget")
  void resolving_a_destination_clears_its_attempt_count() {
    // Otherwise a destination that was once unreachable could never be
    // looked for again, even after it came back.
    JE802HopInfo destination = hop(99);
    for (int broadcast = 1; broadcast <= JE802RoutingConstants.RREQ_RETRIES + 1; broadcast++) {
      manager.addRREQ(request(self, destination, (long) broadcast));
    }
    assertFalse(manager.mayRetryRREQ(destination));

    manager.removeRREQs(destination);

    assertTrue(manager.mayRetryRREQ(destination),
        "a resolved or abandoned destination starts again with a full budget");
  }

  @Test
  void attempts_are_counted_per_destination() {
    // Exhausting the budget for one destination must not stop discovery for
    // another - a single unreachable node would otherwise disable routing.
    JE802HopInfo unreachable = hop(99);
    for (int broadcast = 1; broadcast <= JE802RoutingConstants.RREQ_RETRIES + 1; broadcast++) {
      manager.addRREQ(request(self, unreachable, (long) broadcast));
    }

    assertFalse(manager.mayRetryRREQ(unreachable));
    assertTrue(manager.mayRetryRREQ(hop(50)), "a different destination has its own budget");
  }
}
