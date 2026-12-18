package layer2_80211Mac;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
import layer1_80211Phy.JE802_11Phy;

/**
 * Characterization tests for {@link JE802_11Vch}, the virtual channel that
 * arbitrates between one station's <em>own</em> access categories.
 *
 * <p><b>What this class is for, and why it is easy to misread.</b> A station
 * running EDCA has four independent backoff entities, one per access
 * category, each counting down separately. Nothing stops two of them
 * reaching zero in the same slot - and a station has one radio. That is a
 * <em>virtual</em> collision: it happens inside the station, costs no
 * airtime, and nobody else can see it. This class resolves it.
 *
 * <p>The rule is one line in {@code checkcollision}:
 * {@code if (anMpdu.getAC() < this.theTxMpdu.getAC())} - <b>the lower access
 * category number wins</b>. Voice (AC 0/1) beats best-effort beats background
 * (AC 3). The loser is told it lost and backs off again as though it had
 * collided on the air, which is what keeps the four categories' contention
 * windows honest.
 *
 * <p>Its {@code event_handler} was split into named handlers in Phase 15
 * without any test covering it. The state enum is public, which makes the
 * transitions directly observable - unusually good for this codebase.
 */
class JE802_11VchTest {

  @Test void beaconsBeatDataButNotImmediateControlResponses() {
    var beacon = new JE802_11Mpdu();
    beacon.setType(JE802_11Mpdu.JE80211MpduType.beacon);
    beacon.setAC(0);
    var other = new JE802_11Mpdu();
    other.setAC(1);
    assertTrue(JE802_11Vch.higherPriority(beacon, other));
    for (var type : List.of(JE802_11Mpdu.JE80211MpduType.ack, JE802_11Mpdu.JE80211MpduType.cts)) {
      other.setType(type);
      assertTrue(JE802_11Vch.higherPriority(other, beacon));
      org.junit.jupiter.api.Assertions.assertFalse(JE802_11Vch.higherPriority(beacon, other));
    }
  }

  private JEEventScheduler scheduler;
  private JE802_11Vch vch;
  private CapturingSink phySink;

  /**
   * Stands in for the PHY and records what it is handed. The winner of an
   * internal contention is only observable this way - it is not exposed by
   * any getter, it is simply the MPDU that gets sent onward.
   */
  private static final class CapturingSink extends kernel.JEEventHandler {
    private final List<JEEvent> received = new ArrayList<>();
    CapturingSink(JEEventScheduler s, Random r) { super(s, r); }
    @Override public void event_handler(JEEvent anEvent) { received.add(anEvent); }
    JE802_11Mpdu lastMpdu() {
      for (int i = received.size() - 1; i >= 0; i--) {
        JEEvent e = received.get(i);
        if ("PHY_TxStart_req".equals(e.getName()) && e.getParameterList() != null) {
          return (JE802_11Mpdu) e.getParameterList().get(0);
        }
      }
      return null;
    }
  }

  @BeforeEach
  void setUp() {
    scheduler = new JEEventScheduler();
    scheduler.setEmulationEnd(new JETime(10000.0));

    phySink = new CapturingSink(scheduler, new Random(9));

    JE802_11Phy phy = mock(JE802_11Phy.class);
    when(phy.getHandlerId()).thenReturn(phySink.getHandlerId());
    JE802_11Mac mac = mock(JE802_11Mac.class);
    when(mac.getMacAddress()).thenReturn(1);
    when(mac.getHandlerId()).thenReturn(phySink.getHandlerId());

    vch = new JE802_11Vch(scheduler, new Random(5), phy, mac);
  }

  /** A transmit attempt from one access category. */
  private JEEvent txAttempt(int accessCategory) {
    JE802_11Mpdu mpdu = new JE802_11Mpdu();
    mpdu.setAC(accessCategory);
    List<Object> params = new ArrayList<>();
    params.add(mpdu);
    return new JEEvent("txattempt_req", vch.getHandlerId(), scheduler.now(), params);
  }

  private JEEvent named(String name) {
    return new JEEvent(name, vch.getHandlerId(), scheduler.now());
  }

  @Test
  void it_starts_idle() {
    assertEquals(JE802_11Vch.vchState.idle, vch.getTheVchState());
  }

  @Test
  void start_req_activates_it_and_stop_req_stands_it_down() {
    vch.event_handler(named("start_req"));
    assertEquals(JE802_11Vch.vchState.active, vch.getTheVchState());

    vch.event_handler(named("stop_req"));
    assertEquals(JE802_11Vch.vchState.idle, vch.getTheVchState());
  }

  @Test
  @DisplayName("a transmit attempt opens a collision-check window rather than transmitting at once")
  void a_first_attempt_moves_to_checkcollision() {
    // The window is the point. If the first attempt transmitted immediately,
    // a second category reaching zero in the same slot would have nothing to
    // contend with and would simply be lost. Collecting contenders first is
    // what makes the arbitration possible at all.
    vch.event_handler(named("start_req"));

    vch.event_handler(txAttempt(2));

    assertEquals(JE802_11Vch.vchState.checkcollision, vch.getTheVchState());
  }

  @Test
  @DisplayName("the lower access category wins an internal contention")
  void a_higher_priority_category_displaces_the_incumbent() {
    // EDCA's priority rule, asserted on the thing that actually matters:
    // which frame gets handed to the radio.
    //
    // An earlier version of this test asserted
    // `afterBackground == null || !x.equals(y) || x.equals(y)`, which is
    // `A || !B || B` - true for every possible input. It passed, proved
    // nothing, and is exactly the vacuous-assertion trap this project has
    // hit before. The winner is not exposed by any getter, so the honest way
    // to observe it is to capture what the PHY is sent.
    vch.event_handler(named("start_req"));
    vch.event_handler(txAttempt(3));            // background arrives first
    vch.event_handler(txAttempt(1));            // voice arrives in the same slot

    // Let the scheduler deliver. handleTxAttemptReq already queued a
    // checkdone_ind for the instant the window closes; injecting one by hand
    // would bypass the queue and the PHY would never actually be sent
    // anything, because send() enqueues rather than delivers.
    scheduler.start();

    JE802_11Mpdu transmitted = phySink.lastMpdu();
    assertTrue(transmitted != null, "the PHY should have been handed a frame");
    assertEquals(1, transmitted.getAC(),
        "voice (AC 1) must beat background (AC 3) in an internal contention");
  }

  @Test
  @DisplayName("a lower-priority latecomer does not displace the incumbent")
  void a_lower_priority_category_loses_to_the_incumbent() {
    // The mirror of the rule. `<` rather than `<=` means a later arrival at
    // the SAME priority also does not displace - first come wins a tie, which
    // is worth pinning because flipping the comparison would silently hand
    // ties to whoever happened to be scheduled last.
    vch.event_handler(named("start_req"));
    vch.event_handler(txAttempt(1));            // voice first
    vch.event_handler(txAttempt(3));            // background second

    scheduler.start();

    JE802_11Mpdu transmitted = phySink.lastMpdu();
    assertTrue(transmitted != null, "the PHY should have been handed a frame");
    assertEquals(1, transmitted.getAC(),
        "the incumbent voice frame must keep the radio; order of arrival must not decide");
  }

  @Test
  void an_undefined_event_aborts_rather_than_being_ignored() {
    vch.event_handler(named("start_req"));

    boolean threw;
    try {
      vch.event_handler(named("no_such_event"));
      threw = false;
    } catch (kernel.JEmulaFatalException expected) {
      threw = true;
    }
    assertTrue(threw, "an unrecognised event in the active state should abort");
  }

  @Test
  void a_stop_request_while_idle_is_ignored_not_rejected() {
    // Idle + stop_req is a no-op, not an error - shutting down something
    // already shut down is legitimate. Distinguishing that from the
    // undefined-event branch above is the whole content of this test.
    vch.event_handler(named("stop_req"));

    assertEquals(JE802_11Vch.vchState.idle, vch.getTheVchState());
  }
}
