package layer3_network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import kernel.JEEvent;
import kernel.JEEventScheduler;
import kernel.JETime;
import kernel.JEmulaFatalException;
import layer0_medium.JEWirelessChannel;
import layer2_80211Mac.JE802HopInfo;
import station.JE802Sme;

/**
 * Characterization tests for {@link JE802HybridChannelManager}.
 *
 * <p><b>Why this class had no tests and why that mattered.</b> It is the
 * largest class in the routing layer and runs only when
 * {@code routingEnabled="true"}, which one scenario in the repository sets -
 * so almost none of it was executed by anything, ever. That is also why its
 * constructor once left {@code fixedChannel} and {@code switchableChannel}
 * at their default 0, which is not a real channel number: the first
 * broadcast looked up channel 0, got null, and threw. Enabling routing at all
 * crashed the run, which is very likely why every scenario shipped with it
 * off.
 *
 * <p>These tests exist mainly as the prerequisite GUIDE.md section 1.6
 * attaches to decomposing a large stateful class: {@code handleBroadcastSent}
 * is the last method left on the Phase 15 "worth splitting" list, and the
 * rule is that real decomposition waits until characterization tests cover
 * the key branches. This is that net.
 *
 * <p>{@link JE802Sme} and {@link JEWirelessChannel} are mocked. The latter is
 * {@code final} and its only constructor parses a DOM node, so building real
 * ones would mean assembling scenario XML to test channel arithmetic -
 * Mockito's inline mock maker is the lighter honest option.
 */
class JE802HybridChannelManagerTest {

  private static final int LOW_CHANNEL = 1;
  private static final int MID_CHANNEL = 6;
  private static final int HIGH_CHANNEL = 11;

  private JEEventScheduler scheduler;
  private JE802Sme sme;

  private static JEWirelessChannel channel(int number) {
    JEWirelessChannel channel = mock(JEWirelessChannel.class);
    when(channel.getChannelNumber()).thenReturn(number);
    return channel;
  }

  @BeforeEach
  void setUp() {
    scheduler = new JEEventScheduler();
    scheduler.setEmulationEnd(new JETime(10000.0));

    List<JEWirelessChannel> channels = new ArrayList<>();
    channels.add(channel(LOW_CHANNEL));
    channels.add(channel(MID_CHANNEL));
    channels.add(channel(HIGH_CHANNEL));

    sme = mock(JE802Sme.class);
    when(sme.getAvailableChannels()).thenReturn(channels);
    when(sme.getChannelsInUse()).thenReturn(MID_CHANNEL);
  }

  private JE802HybridChannelManager manager() {
    return new JE802HybridChannelManager(sme, new Random(11), scheduler);
  }

  @Test
  @DisplayName("the fixed channel is the one this station's radio is actually on")
  void the_fixed_channel_follows_the_phy() {
    // Not merely the lowest channel that exists. A first attempt at fixing
    // the uninitialised-channel bug seeded it to the lowest, which left a
    // station whose PHY sat on channel 6 advertising and queueing for
    // channel 1 - a channel nobody was listening on - until the switching
    // logic happened to move it.
    assertEquals(MID_CHANNEL, manager().getFirstChannelNo());
  }

  @Test
  @DisplayName("an unknown PHY channel falls back to the lowest available")
  void an_unrecognised_phy_channel_falls_back() {
    // getChannelsInUse() can report a channel this manager knows nothing
    // about. Falling back beats leaving the field at 0, which is not a
    // channel number at all and was the original crash.
    when(sme.getChannelsInUse()).thenReturn(99);

    assertEquals(LOW_CHANNEL, manager().getFirstChannelNo());
  }

  @Test
  @DisplayName("a null PHY channel falls back rather than throwing")
  void a_null_phy_channel_falls_back() {
    when(sme.getChannelsInUse()).thenReturn(null);

    assertEquals(LOW_CHANNEL, manager().getFirstChannelNo());
  }

  @Test
  @DisplayName("both channels are seeded to real channel numbers, never to zero")
  void neither_channel_is_left_uninitialised() {
    // THE regression. Zero is not a channel number; the per-channel maps are
    // keyed by real channel numbers, so a zero here made the first broadcast
    // look up a key that does not exist and dereference the null it got back.
    JE802HybridChannelManager manager = manager();

    assertNotEquals(0, manager.getFirstChannelNo(),
        "the fixed channel must be a real channel, not the int default");
    // The switchable channel is not exposed directly. It is reachable
    // indirectly: getChannelUsage works per channel and every available
    // channel was given its bookkeeping at construction, which is the same
    // map lookup that used to return null for channel 0 and throw.
    for (int channel : new int[] {LOW_CHANNEL, MID_CHANNEL, HIGH_CHANNEL}) {
      manager.getChannelUsage(channel);
    }
  }

  @Test
  @DisplayName("switchTo is an unimplemented stub and says so loudly")
  void switch_to_aborts_rather_than_pretending() {
    // Found by writing the test above and having it fail: switchTo(int) does
    // nothing but call error(). That is the right shape for an unimplemented
    // method - the two that were NOT (an undefined event, and the per-channel
    // broadcast) printed to stderr and carried on until this session - but it
    // is worth pinning so nobody mistakes it for a working entry point.
    JE802HybridChannelManager manager = manager();

    assertThrows(JEmulaFatalException.class, () -> manager.switchTo(LOW_CHANNEL));
  }

  @Test
  @DisplayName("an undefined event aborts rather than printing and carrying on")
  void an_undefined_event_aborts() {
    // This used to be System.err.println followed by a normal return, so an
    // event this class does not understand produced a full, plausible set of
    // results with one line scrolled off the top of the console - the same
    // failure shape as the missing-algorithm bug made fatal in JE802_11Mlme.
    JE802HybridChannelManager manager = manager();
    JEEvent unknown = new JEEvent("no_such_event", manager.getHandlerId(), scheduler.now());

    assertThrows(JEmulaFatalException.class, () -> manager.event_handler(unknown));
  }

  @Test
  @DisplayName("the unimplemented per-channel broadcast aborts rather than silently doing nothing")
  void per_channel_broadcast_is_not_silently_ignored() {
    // A caller reaching here believes it has broadcast a packet and would go
    // on to wait for responses to a transmission that never happened. An
    // unimplemented method that quietly returns is worse than one that is
    // missing.
    JE802HybridChannelManager manager = manager();

    assertThrows(JEmulaFatalException.class,
        () -> manager.broadcastIPPacketChannel(null, MID_CHANNEL));
  }

  @Test
  @DisplayName("a broadcast is accepted and retired channel by channel without error")
  void a_broadcast_runs_through_its_channels() {
    // Drives all three methods handleBroadcastSent was split into:
    // markBroadcastDoneOn, followBroadcastWithSwitchableRadio and
    // startNextQueuedBroadcast.
    //
    // This is a smoke test and says so. The state machine's observable
    // outputs are channel usage and queued packets, and neither can be read
    // at simulated time zero: getChannelUsage measures a rate over elapsed
    // time, which is zero here, and the queues are private. Two stronger
    // versions were attempted and both were wrong rather than strict - the
    // first compared usage against zero when it was already non-zero, the
    // second against a value that turned out to be Infinity. Asserting a
    // quantity that cannot move is how a test ends up unable to fail.
    //
    // The behavioural check for this method is the golden master's
    // HelloWorld_FourStations_routing scenario, which broadcasts a HELLO
    // from every station on an interval and therefore runs this path
    // thousands of times with a real clock. What this test adds is a
    // per-branch smoke check that survives a refactor of the method.
    when(sme.getHandlerId()).thenReturn(0);
    JE802HybridChannelManager manager = manager();
    JE802IPPacket packet = new JE802IPPacket(
        new JE802HopInfo(1, MID_CHANNEL), new JE802HopInfo(255, MID_CHANNEL), null, 0, 2);

    manager.broadcastIPPacketAll(packet);

    // sendPacket already retired the two channels the radios sit on, so the
    // third is the one handleBroadcastSent has to deal with. Retiring it
    // empties the list and ends the broadcast; retiring a channel that is no
    // longer outstanding must be harmless too.
    for (int channel : new int[] {LOW_CHANNEL, MID_CHANNEL}) {
      List<Object> params = new ArrayList<>();
      params.add(channel);
      manager.event_handler(
          new JEEvent("broadcast_sent", manager.getHandlerId(), scheduler.now(), params));
    }

    // Still usable afterwards rather than wedged in a state that rejects
    // everything.
    manager.unicastIPPacket(packet, new JE802HopInfo(2, MID_CHANNEL));
  }

  @Test
  @DisplayName("a broadcast with no TTL left is not sent at all")
  void an_expired_broadcast_is_dropped() {
    when(sme.getHandlerId()).thenReturn(0);
    JE802HybridChannelManager manager = manager();
    JE802IPPacket expired = new JE802IPPacket(
        new JE802HopInfo(1, MID_CHANNEL), new JE802HopInfo(255, MID_CHANNEL), null, 0, 2);
    while (expired.getTTL() >= 1) {
      expired.decreaseTTL();
    }

    manager.broadcastIPPacketAll(expired);

    assertEquals(0.0, manager.getChannelUsage(MID_CHANNEL), 1e-9,
        "a packet out of TTL must not consume airtime");
  }

  @Test
  @DisplayName("usage recorded at this very instant reports zero, not Infinity")
  void usage_over_zero_elapsed_time_is_not_infinite() {
    // getChannelUsage divides recorded bytes by the time since the oldest
    // retained usage entry. Record usage and ask in the same instant and that
    // divisor is zero, which used to return Infinity.
    //
    // It does not stay contained: broadcast() computes an RREQ's switching
    // cost as (1 - channelUsage) * CHANNEL_SWITCHING_DELAY / 1000, so an
    // infinite usage makes the cost -Infinity and poisons the MCR metric the
    // routing layer ranks paths by. Same shape as the Infinity that used to
    // head every throughput file.
    //
    // Found by a test asking this method a question at time zero, not by
    // reading it - which is why this assertion exists rather than a comment.
    when(sme.getHandlerId()).thenReturn(0);
    JE802HybridChannelManager manager = manager();
    JE802IPPacket packet = new JE802IPPacket(
        new JE802HopInfo(1, MID_CHANNEL), new JE802HopInfo(255, MID_CHANNEL), null, 0, 2);

    manager.broadcastIPPacketAll(packet);
    double usage = manager.getChannelUsage(MID_CHANNEL);

    assertTrue(Double.isFinite(usage),
        "channel usage must be a real number, got " + usage);
    assertEquals(0.0, usage, 1e-9,
        "no elapsed time means no measurable rate");
  }

  @Test
  @DisplayName("channel usage starts at zero for every available channel")
  void usage_starts_empty_and_is_queryable_per_channel() {
    // Every available channel must have its per-channel bookkeeping present
    // from construction - the crash above was precisely a missing entry.
    JE802HybridChannelManager manager = manager();

    for (int channel : new int[] {LOW_CHANNEL, MID_CHANNEL, HIGH_CHANNEL}) {
      assertEquals(0.0, manager.getChannelUsage(channel), 1e-9,
          "channel " + channel + " should start with no recorded usage");
    }
  }

  @Test
  @DisplayName("switching to the next channel lands on an available one")
  void switching_to_the_next_channel_stays_within_the_available_set() {
    JE802HybridChannelManager manager = manager();

    manager.switchToNextChannel();

    // The fixed channel is what the rest of the routing layer reads back, and
    // it must remain a channel that actually exists whatever the switch did.
    int after = manager.getFirstChannelNo();
    boolean known = after == LOW_CHANNEL || after == MID_CHANNEL || after == HIGH_CHANNEL;
    assertEquals(true, known, "landed on channel " + after + ", which is not available");
  }
}
