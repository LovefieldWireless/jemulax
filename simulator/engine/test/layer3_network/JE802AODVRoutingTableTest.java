package layer3_network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import kernel.JEEventScheduler;
import kernel.JETime;
import layer2_80211Mac.JE802HopInfo;

/**
 * Tests for {@link JE802AODVRoutingTable}.
 *
 * <p>The routing layer was the largest completely untested subsystem left in
 * the engine (~3000 lines), and this class is the right place to start: it is
 * a data structure, so it needs no mocks, and what it encodes is the part of
 * AODV students are actually taught — that a route is not just a next hop,
 * it is a next hop <em>plus a freshness claim</em>, and that stale routes
 * must stop being used rather than quietly persisting.
 *
 * <p>Worth knowing while reading these: the routing layer is reachable only
 * with {@code routingEnabled="true"}, which one scenario in the repository
 * sets - so for most of this simulator's life none of this code ran at all.
 * The robustness defects that hid behind that (unguarded RERR lookups, a
 * mutated live precursor list, an operator-precedence bug that made a station
 * re-flood its own route request, unbounded retries) are recorded as item 8
 * in {@code _project/notes/correctness-defects-and-fixes.md} and are fixed.
 */
class JE802AODVRoutingTableTest {

  private static final int CHANNEL = 6;

  private JEEventScheduler scheduler;
  private JE802HopInfo self;
  private JE802AODVRoutingTable table;

  /**
   * A registered handler used only to give the scheduler something to run.
   * Simulated time advances by dispatching events, and {@code schedule()} is
   * private - so aging a route means scheduling a wake-up and letting
   * {@code start()} run to it.
   */
  private static final class Clock extends kernel.JEEventHandler {
    Clock(JEEventScheduler s) { super(s, new java.util.Random(1)); }
    @Override public void event_handler(kernel.JEEvent anEvent) { /* just advances time */ }
    void wakeAt(JETime when) {
      send(new kernel.JEEvent("tick", getHandlerId(), when));
    }
  }

  private static JE802HopInfo hop(int address) {
    return new JE802HopInfo(address, CHANNEL);
  }

  @BeforeEach
  void setUp() {
    scheduler = new JEEventScheduler();
    scheduler.setEmulationEnd(new JETime(100000.0));
    self = hop(1);
    table = new JE802AODVRoutingTable(scheduler, self);
  }

  @Test
  @DisplayName("a station always knows a zero-hop route to itself")
  void the_table_seeds_a_route_to_its_own_address() {
    // Seeded at construction so that update handling does not need a special
    // case for "the destination is me". A decomposition that dropped it would
    // not fail loudly - it would make a station unable to recognise traffic
    // addressed to itself as already delivered.
    JE802RoutingTableEntry own = table.lookupRoute(self);

    assertNotNull(own, "a station must have a route to itself");
    assertEquals(0, own.getHopCount(), "zero hops to oneself");
  }

  @Test
  void an_unknown_destination_has_no_route() {
    assertNull(table.lookupRoute(hop(42)));
    assertNull(table.lookupValidRoute(hop(42)));
  }

  @Test
  @DisplayName("a route reply installs a route to the destination and to the node it came from")
  void a_route_reply_installs_both_the_destination_and_the_previous_hop() {
    // AODV's reverse-path trick: forwarding a reply teaches you not only
    // where the destination is, but that the neighbour who handed it to you
    // is one hop away. Both routes come out of one packet.
    JE802HopInfo destination = hop(9);
    JE802HopInfo neighbour = hop(2);
    JE802RREPPacket reply = new JE802RREPPacket(destination, self, self, destination, 5L, 0, 3, 0.0);

    table.update(reply, neighbour);

    JE802RoutingTableEntry toDestination = table.lookupRoute(destination);
    assertNotNull(toDestination, "the reply should have installed a route to the destination");
    assertEquals(3, toDestination.getHopCount());
    assertEquals(neighbour.getAddress(), toDestination.getNextHop().getAddress(),
        "traffic for the destination goes via whoever delivered the reply");

    JE802RoutingTableEntry toNeighbour = table.lookupRoute(neighbour);
    assertNotNull(toNeighbour, "the neighbour that forwarded the reply is one hop away");
    assertEquals(1, toNeighbour.getHopCount());
  }

  @Test
  @DisplayName("an expired route is still stored but is no longer usable")
  void lookupValidRoute_rejects_a_route_whose_lifetime_has_passed() {
    // THE distinction this class exists to make, and the reason there are two
    // lookup methods rather than one. A route does not vanish when it
    // expires - AODV keeps it around, because the sequence number it carries
    // is still useful for judging whether a later reply is fresher. But it
    // must stop being *used*.
    //
    // Conflating the two would mean a station keeps forwarding into a
    // topology that has moved on, which is exactly the failure AODV's
    // lifetimes exist to prevent.
    JE802HopInfo destination = hop(9);
    JE802RREPPacket reply = new JE802RREPPacket(destination, self, self, destination, 5L, 0, 3, 0.0);
    table.update(reply, hop(2));

    assertNotNull(table.lookupValidRoute(destination), "fresh route should be usable now");

    // Age the route by actually advancing simulated time past its lifetime.
    JETime expiry = table.lookupRoute(destination).getExpiryTime();
    JETime afterExpiry = new JETime(expiry.getTimeMs() + 1.0);
    scheduler.setEmulationEnd(new JETime(expiry.getTimeMs() + 100.0));
    new Clock(scheduler).wakeAt(afterExpiry);
    scheduler.start();

    assertTrue(!scheduler.now().isEarlierThan(expiry),
        "the clock should have advanced past the route's expiry, now=" + scheduler.now());
    assertNull(table.lookupValidRoute(destination),
        "an expired route must not be handed out for forwarding");
    assertNotNull(table.lookupRoute(destination),
        "but it is still stored - its sequence number still judges later replies");
  }

  @Test
  @DisplayName("invalidating a route keeps the entry but withdraws it from use")
  void invalidating_a_route_withdraws_it_without_deleting_it() {
    // What happens when a link breaks. Same principle as expiry: the entry
    // survives so its sequence number can still order future replies, but
    // lookupValidRoute stops returning it.
    JE802HopInfo destination = hop(9);
    JE802RREPPacket reply = new JE802RREPPacket(destination, self, self, destination, 5L, 0, 3, 0.0);
    table.update(reply, hop(2));
    assertNotNull(table.lookupValidRoute(destination));

    table.invalidateSingleRoute(destination);

    assertNull(table.lookupValidRoute(destination),
        "an invalidated route must not be used for forwarding");
    assertNotNull(table.lookupRoute(destination),
        "the entry itself is retained");
  }

  @Test
  @DisplayName("a HELLO teaches the neighbour, not a route to the broadcast address")
  void a_hello_does_not_install_a_route_to_the_broadcast_address() {
    // A HELLO is built as a RREP addressed to 255 whose rreqDestAddr is the
    // sender's own address (see JE802RouteManager.sendHello), so it teaches
    // the receiver "this neighbour is one hop away" using the ordinary
    // reverse-path machinery.
    //
    // This is pinned because a route to 255 would be a phantom neighbour:
    // getNeighborhoodChannelUsages() counts every entry within two hops and
    // feeds the result to the fixed-channel switch decision, so an entry for
    // the broadcast address would silently bias which channel every station
    // settles on. A defect note recorded that as happening; it does not, and
    // this test is what keeps that true.
    JE802HopInfo neighbour = hop(2);
    JE802HopInfo broadcast = new JE802HopInfo(255, 1);
    JE802RREPPacket hello =
        new JE802RREPPacket(neighbour, broadcast, broadcast, neighbour, 5L, 0, 0, 0.0);

    table.update(hello, neighbour);

    assertNull(table.lookupRoute(broadcast),
        "the broadcast address must never get a routing table entry");
    assertNotNull(table.lookupRoute(neighbour),
        "but the neighbour that sent the HELLO should now be known");
  }

  @Test
  void clearing_the_table_removes_every_learned_route() {
    table.update(new JE802RREPPacket(hop(9), self, self, hop(9), 5L, 0, 3, 0.0), hop(2));
    assertNotNull(table.lookupRoute(hop(9)));

    table.clear();

    assertNull(table.lookupRoute(hop(9)), "clear() should drop learned routes");
  }

  @Test
  @DisplayName("active routes are reported, invalidated ones are not")
  void getActiveRoutes_reflects_validity() {
    JE802HopInfo destination = hop(9);
    table.update(new JE802RREPPacket(destination, self, self, destination, 5L, 0, 3, 0.0), hop(2));

    int activeWhileValid = table.getActiveRoutes().size();
    table.invalidateSingleRoute(destination);

    assertTrue(table.getActiveRoutes().size() < activeWhileValid,
        "invalidating a route should remove it from the active set, was "
            + activeWhileValid + " now " + table.getActiveRoutes().size());
  }
}
