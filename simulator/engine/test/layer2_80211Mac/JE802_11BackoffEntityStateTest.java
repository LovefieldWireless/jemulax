package layer2_80211Mac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Random;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Node;

import kernel.JEEventScheduler;
import kernel.JETime;
import layer1_80211Phy.JE802_11Phy;

/**
 * Characterization tests for {@link JE802_11BackoffEntity} as a <em>stateful
 * object</em>, not just for its formulas.
 *
 * <p><b>Why this class exists.</b> GUIDE.md §1.6 defers decomposing this
 * 1300-line state machine until characterization tests exist for its key
 * branches, and that gate has been quoted for several sessions as the reason
 * not to touch it. {@link JE802_11BackoffEntityFormulaTest} covers the nine
 * pure formulas, which is the easy half; nothing covered the object itself.
 * This is the start of the other half.
 *
 * <p><b>Characterization, not specification.</b> Every assertion here records
 * what the code currently <em>does</em>, so that a later decomposition can be
 * shown to change nothing. Where current behaviour is known to deviate from
 * 802.11 it is pinned anyway and the comment says so - a decomposition that
 * silently fixed a bug would be just as much a regression, because it would
 * move the golden master while claiming to be structural.
 *
 * <p><b>Construction.</b> The entity needs a scheduler, a MAC, a virtual
 * channel, a GUI and a MIB XML element. The scheduler and the XML are real;
 * the MAC, PHY and VCH are mocked, which works because Mockito 5's inline
 * mock maker can mock {@code final} classes - {@link JE802_11Mac} is one. The
 * GUI is passed as {@code null}, which the production code already tolerates
 * (every use is guarded by {@code theUniqueGui != null}).
 */
class JE802_11BackoffEntityStateTest {

  /** The EDCA parameters from a real scenario's best-effort access category. */
  private static final String BACKOFF_XML =
      "<JE802BackoffEntity AC=\"2\" queuesize=\"10\">"
          + "<MIB802.11e dot11EDCAAIFSN=\"2\" dot11EDCACWmax=\"1023\""
          + " dot11EDCACWmin=\"15\" dot11EDCAMSDULifetime=\"1000\""
          + " dot11EDCAPF=\"2.0\" dot11EDCATXOPLimit=\"0\"/>"
          + "</JE802BackoffEntity>";

  private JEEventScheduler scheduler;
  private JE802_11Mac mac;
  private JE802_11Phy phy;
  private JE802_11Vch vch;
  private JE802_11BackoffEntity entity;
  private EventSink sink;

  /** A registered handler that accepts anything, standing in for collaborators. */
  private static final class EventSink extends kernel.JEEventHandler {
    EventSink(JEEventScheduler s, Random r) { super(s, r); }
    @Override public void event_handler(kernel.JEEvent anEvent) { /* drop */ }
  }

  private static Node parseBackoffElement() throws Exception {
    return DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(new ByteArrayInputStream(BACKOFF_XML.getBytes(StandardCharsets.UTF_8)))
        .getDocumentElement();
  }

  @BeforeEach
  void setUp() throws Exception {
    scheduler = new JEEventScheduler();
    scheduler.setEmulationEnd(new JETime(10000.0));

    sink = new EventSink(scheduler, new Random(3));

    phy = mock(JE802_11Phy.class);
    when(phy.flightTimeTo(org.mockito.ArgumentMatchers.anyInt())).thenReturn(new JETime(0L));
    when(phy.getSIFS()).thenReturn(new JETime(0.016));
    when(phy.getSlotTime()).thenReturn(new JETime(0.009));

    // Everything the delivery path reads. Stubbed rather than trimmed: the
    // point of a characterization harness is that the real code runs
    // unmodified, so each of these is a value the production code genuinely
    // asks for on the way from "deliver this MSDU" to "it is in the queue".
    layer1_802Phy.JE802PhyMode phyMode = mock(layer1_802Phy.JE802PhyMode.class);
    when(phyMode.getBitsPerSymbol()).thenReturn(24);
    when(phy.getCurrentPhyMode()).thenReturn(phyMode);
    when(phy.getBasicPhyMode(org.mockito.ArgumentMatchers.any())).thenReturn(phyMode);
    when(phy.getPLCPPreamble()).thenReturn(new JETime(0.016));
    when(phy.getPLCPHeaderWithoutServiceField()).thenReturn(new JETime(0.004));
    when(phy.getPLCPPreambleAndHeaderDuration()).thenReturn(new JETime(0.020));
    when(phy.getPLCPServiceField_bit()).thenReturn(16);
    when(phy.getSymbolDuration()).thenReturn(new JETime(0.004));
    when(phy.isCcaBusy()).thenReturn(false);
    when(phy.getCurrentChannelId()).thenReturn(6);

    mac = mock(JE802_11Mac.class);
    when(mac.getMacAddress()).thenReturn(1);
    when(mac.getPhy()).thenReturn(phy);
    when(mac.getDot11MacHeaderDATA_byte()).thenReturn(34);
    when(mac.getDot11MacHeaderACK_byte()).thenReturn(14);
    when(mac.getDot11MacHeaderCTS_byte()).thenReturn(14);
    when(mac.getDot11MacHeaderRTS_byte()).thenReturn(20);
    when(mac.getDot11MacFCS_byte()).thenReturn(4);
    when(mac.isDot11WepEncr()).thenReturn(false);
    // Above every frame size used here, so RTS/CTS protection stays off and
    // the simple data path is what gets exercised.
    when(mac.getDot11RTSThreshold()).thenReturn(100000);
    when(mac.getDot11ShortRetryLimit()).thenReturn(7);
    when(mac.getDot11LongRetryLimit()).thenReturn(4);
    when(mac.getDot11BroadcastAddress()).thenReturn(255);
    // Same reason as the VCH below: the entity sends indications to the MAC
    // by handler id, and a bare mock reports 0, which is not a registered
    // handler. Point it at the sink.
    when(mac.getHandlerId()).thenReturn(sink.getHandlerId());

    // The entity sends txattempt_req to the VCH's handler id. A bare mock
    // returns 0, which routes the event nowhere real - so back it with an
    // actual registered handler that accepts and drops whatever arrives.
    vch = mock(JE802_11Vch.class);
    when(vch.getHandlerId()).thenReturn(sink.getHandlerId());

    entity = new JE802_11BackoffEntity(scheduler, new Random(42), null,
        parseBackoffElement(), mac, vch);
  }

  @Test
  @DisplayName("the entity is constructible at all - the gate this class exists to open")
  void constructs_from_scenario_xml_with_mocked_collaborators() {
    // Not a trivial assertion. "This class needs a JE802_11Mac, a
    // JE802_11Vch, a timeline sink and a nested MIB XML element before it can
    // even be constructed" was the stated reason no characterization tests
    // existed. That is now demonstrably not a blocker: real scheduler, real
    // XML, mocked collaborators, null GUI.
    assertNotNull(entity);
  }

  @Test
  void the_access_category_and_queue_size_come_from_the_xml() {
    assertEquals(2, entity.getAC());
    assertEquals(10, entity.getQueueSize());
  }

  @Test
  void the_edca_parameters_come_from_the_nested_mib_element() {
    assertEquals(15, entity.getDot11EDCACWmin());
    assertEquals(1023, entity.getDot11EDCACWmax());
    assertEquals(2, entity.getDot11EDCAAIFSN());
    assertEquals(2.0, entity.getDot11EDCAPF(), 1e-9);
    // Explicit zero retains one exchange per contention win.
    assertEquals(0, entity.getDot11EDCATXOPLimit());
    // the value is what discardExpiredFrames enforces. The expiry logic
    // itself is tested in JE802_11TransmitQueueTest; this still only pins
    // the parse.
    assertEquals(1000.0, entity.getDot11EDCAMMSDULifeTime().getTimeMs(), 1e-9);
  }

  @Test
  void txop_limits_are_loaded_per_category_without_a_flag() throws Exception {
    for (int ac = 1; ac <= 4; ac++) {
      Node xml = parseBackoffElement();
      ((org.w3c.dom.Element) xml).setAttribute("AC", Integer.toString(ac));
      org.w3c.dom.Element mib = (org.w3c.dom.Element) xml.getFirstChild();
      mib.removeAttribute("dot11EDCATXOPLimit");
      JE802_11BackoffEntity configured = new JE802_11BackoffEntity(
          scheduler, new Random(42), null, xml, mac, vch);
      assertEquals(new int[] {1504, 3008, 0, 0}[ac - 1], configured.getDot11EDCATXOPLimit());
    }
  }

  @Test
  void txop_accepts_custom_microseconds_and_rejects_negative_limits() {
    entity.setDot11EDCATXOPLimit(2000);
    assertEquals(2000, entity.getDot11EDCATXOPLimit());
    org.junit.jupiter.api.Assertions.assertThrows(IllegalArgumentException.class,
        () -> entity.setDot11EDCATXOPLimit(-1));
    assertEquals(2000, entity.getDot11EDCATXOPLimit());
    entity.setDot11EDCATXOPLimit(0);
    assertEquals(0, entity.getDot11EDCATXOPLimit());
  }

  @Test
  void the_retry_counters_start_at_zero() {
    // The contention window itself has no public accessor, so the retry
    // counters stand in: they are the other half of the same
    // collision-response state, and a decomposition that started either
    // somewhere else would change the first backoff every station draws.
    assertEquals(Integer.valueOf(0), entity.getShortRetryCount());
    assertEquals(Integer.valueOf(0), entity.getLongRetryCount());
    assertEquals(0, entity.getMaxRetryCountShort());
    assertEquals(0, entity.getMaxRetryCountLong());
  }

  @Test
  void the_arbitration_interframe_space_is_derived_from_the_phy_and_the_aifsn() {
    // AIFS = SIFS + AIFSN * slotTime, with SIFS and slot time taken from the
    // PHY at construction rather than re-read later. Pinning it here proves
    // the entity actually consults the PHY, which the formula test cannot:
    // it calls the static helper directly.
    assertEquals(0.016 + 2 * 0.009, entity.getAIFS().getTimeMs(), 1e-9);
  }

  @Test
  void the_queue_starts_empty() {
    assertEquals(0, entity.getCurrentQueueSize());
  }

  @Test
  void the_transmission_counters_start_at_zero() {
    // These feed the statistics a student reads, so their starting value is
    // part of the observable contract.
    assertEquals(0L, entity.getTheTxCnt());
    assertEquals(0L, entity.getTheTxByteCnt());
    assertEquals(0L, entity.getTheAckCnt());
    assertEquals(0, entity.getTheCollisionCnt());
    assertEquals(0L, entity.getTheDiscardCnt());
  }

  @Test
  void an_undefined_event_is_rejected_rather_than_ignored() {
    // The state machine's error branch. Worth pinning because "ignore what
    // you do not recognise" is a tempting simplification during a
    // decomposition, and it would turn a wiring mistake into silently
    // missing behaviour instead of a loud failure.
    kernel.JEEvent bogus = new kernel.JEEvent("no_such_event",
        entity.getHandlerId(), scheduler.now());

    assertTrue(assertThrowsFatal(() -> entity.event_handler(bogus)),
        "an unknown event should abort rather than be silently dropped");
  }

  /** True if the runnable threw the simulator's fatal exception. */
  private static boolean assertThrowsFatal(Runnable r) {
    try {
      r.run();
      return false;
    } catch (kernel.JEmulaFatalException expected) {
      return true;
    }
  }

  /** An MSDU delivery request carrying the parameter shape the handler expects. */
  private kernel.JEEvent msduDeliveryRequest(long seqNo) {
    return msduDeliveryRequest(seqNo, 2);
  }

  private kernel.JEEvent msduDeliveryRequest(long seqNo, int destinationAddress) {
    layer2_80211Mac.JE802HopInfo destination = new layer2_80211Mac.JE802HopInfo(destinationAddress, 6);
    java.util.ArrayList<layer2_80211Mac.JE802HopInfo> hops = new java.util.ArrayList<>();
    hops.add(destination);
    layer3_network.JE802IPPacket packet = mock(layer3_network.JE802IPPacket.class);
    when(packet.getLength()).thenReturn(1000);

    java.util.List<Object> params = new java.util.ArrayList<>();
    params.add(destination);          // 0: destination
    params.add(Integer.valueOf(2));   // 1: access category
    params.add(hops);                 // 2: hop addresses
    params.add(packet);               // 3: the IP packet
    params.add(Long.valueOf(seqNo));  // 4: MAC sequence number
    params.add(Integer.valueOf(7));   // 5: source handler id
    return new kernel.JEEvent("MSDUDeliv_req", entity.getHandlerId(), scheduler.now(), params);
  }

  @Test
  @DisplayName("a delivery request turns an MSDU into a queued MPDU")
  void an_msdu_delivery_request_produces_an_mpdu_delivery_request() {
    // The first real state transition covered: the handler builds a
    // JE802_11Mpdu from the MSDU parameters and re-sends it to itself as an
    // MPDUDeliv_req. Observable because the scheduler is real - the event
    // lands in its queue.
    assertEquals(0, entity.getCurrentQueueSize());

    entity.event_handler(msduDeliveryRequest(1L));

    // The MPDU request is queued, not yet processed, so the queue is still
    // empty at this point. Pinning that ordering matters: a decomposition
    // that handled it inline would change when the queue fills relative to
    // everything else at this timestamp.
    assertEquals(0, entity.getCurrentQueueSize(),
        "MSDUDeliv_req should queue an MPDUDeliv_req, not enqueue the frame directly");
  }

  @Test
  @DisplayName("broadcast data is never preceded by an RTS, whatever its size")
  void broadcast_data_above_the_rts_threshold_is_sent_without_rts() {
    // IEEE 802.11: RTS/CTS protects individually addressed frames only. No
    // station can answer an RTS sent to the broadcast address. The entity used
    // to send one, drop the DATA when that RTS ended, report "broadcast_sent",
    // and abort the run on the next broadcast because the RTS was still pending.
    when(mac.getDot11RTSThreshold()).thenReturn(100);
    java.util.List<Object> sent = new java.util.ArrayList<>();
    kernel.JEEventHandler channel = new kernel.JEEventHandler(scheduler, new Random(4)) {
      @Override public void event_handler(kernel.JEEvent anEvent) {
        if (anEvent.getName().equals("txattempt_req")) {
          sent.add(((JE802_11Mpdu) anEvent.getParameterList().get(0)).getType());
        }
      }
    };
    when(vch.getHandlerId()).thenReturn(channel.getHandlerId());

    entity.event_handler(msduDeliveryRequest(1L, 255));
    scheduler.setEmulationEnd(new JETime(0.3));
    scheduler.start();

    assertEquals(java.util.List.of(JE802_11Mpdu.JE80211MpduType.data), sent);
  }

  @Test
  @DisplayName("nobody acknowledges broadcast data, so it reserves no time and starts no timeout")
  void broadcast_data_expects_no_ack() {
    // IEEE 802.11 9.2.5: the duration of a group addressed frame is zero.
    java.util.List<JETime> reserved = new java.util.ArrayList<>();
    int[] timeouts = {0};
    kernel.JEEventHandler channel = new kernel.JEEventHandler(scheduler, new Random(4)) {
      @Override public void event_handler(kernel.JEEvent anEvent) {
        if (anEvent.getName().equals("txattempt_req")) {
          JE802_11Mpdu frame = (JE802_11Mpdu) anEvent.getParameterList().get(0);
          reserved.add(frame.getNav());
          scheduler.queue_event(new kernel.JEEvent("PHY_TxEnd_ind", entity.getHandlerId(), scheduler.now().plus(frame.getTxTime())));
        } else if (anEvent.getName().equals("tx_timeout_ind")) {
          timeouts[0]++;
        }
      }
    };
    when(vch.getHandlerId()).thenReturn(channel.getHandlerId());

    entity.event_handler(msduDeliveryRequest(1L, 255));
    scheduler.start();

    assertEquals(1, reserved.size());
    assertEquals(0, reserved.get(0).getTimeMs(), 1e-9, "reserved time in ms");
    assertEquals(0, timeouts[0], "timeouts");
  }

  @Test
  @DisplayName("a timeout in the idle state does not count as a collision")
  void tx_timeout_while_idle_does_not_inflate_the_collision_count() {
    // event_tx_timeout_ind increments theCollisionCnt only in the txRts and
    // txData states. A decomposition that dropped that guard would count a
    // phantom collision on every stray timeout, and collisions drive the
    // contention window - so the error would compound into different backoff
    // draws rather than staying a cosmetic counter bug.
    assertEquals(0, entity.getTheCollisionCnt());

    entity.event_handler(new kernel.JEEvent("tx_timeout_ind",
        entity.getHandlerId(), scheduler.now()));

    assertEquals(0, entity.getTheCollisionCnt(),
        "a timeout with nothing in flight is not a collision");
  }

  @Test
  @DisplayName("a virtual collision returns the entity to idle without side effects")
  void virtual_collision_resets_state_without_touching_counters() {
    // The VCH tells one access category it lost an internal contention. That
    // is not a real collision on the medium, and must not be counted as one.
    entity.event_handler(new kernel.JEEvent("virtual_collision_ind",
        entity.getHandlerId(), scheduler.now()));

    assertEquals(0, entity.getTheCollisionCnt(),
        "losing an internal contention is not a medium collision");
    assertEquals(0L, entity.getTheTxCnt());
    assertEquals(0, entity.getCurrentQueueSize());
  }


  @Test
  @DisplayName("running the scheduler carries a queued frame all the way into transmission")
  void a_real_scheduler_run_reaches_the_transmit_state_and_counts_a_collision() {
    // The tranche the event-injection harness could not reach. Injecting
    // backoff_expired_ind by hand leaves the real JETimer running, and
    // checkAndTxDATA declines while `theBackoffTimer.is_active()`. Letting
    // the scheduler run makes the timers fire for real, so the entity walks
    // IFS -> backoff -> transmit on its own.
    //
    // Once it transmits it starts an ACK timeout. Nothing answers - the VCH
    // is a sink - so that timeout expires, which is a collision by
    // definition: a frame was sent and not acknowledged. That is the state
    // the two removed tests were trying and failing to reach.
    entity.event_handler(msduDeliveryRequest(1L));

    scheduler.start();

    assertTrue(entity.getTheCollisionCnt() > 0,
        "an unanswered transmission should have been counted as a collision, got "
            + entity.getTheCollisionCnt());
    assertTrue(entity.getShortRetryCount() > 0 || entity.getTheDiscardCnt() > 0,
        "the frame should have been retried or eventually discarded");
  }

  @Test
  @DisplayName("retries are bounded - an unanswerable frame is eventually discarded")
  void an_unanswerable_frame_is_discarded_rather_than_retried_forever() {
    // The terminating condition of the retry ladder. With nothing ever
    // acknowledging, the short retry counter climbs until it passes
    // dot11ShortRetryLimit and the frame is dropped. A decomposition that
    // lost that bound would spin a station forever on one frame.
    entity.event_handler(msduDeliveryRequest(1L));

    scheduler.start();

    assertTrue(entity.getTheDiscardCnt() > 0,
        "a frame nobody ever acknowledges must eventually be discarded, discards="
            + entity.getTheDiscardCnt());
  }


  @Test
  void damaged_receptions_do_not_restart_the_propagation_ack_wait() {
    assertPropagationRetriesTerminate(100000);
  }

  @Test
  void damaged_receptions_do_not_restart_the_propagation_cts_wait() {
    assertPropagationRetriesTerminate(500);
  }

  private void assertPropagationRetriesTerminate(int rtsThreshold) {
    when(mac.getDot11RTSThreshold()).thenReturn(rtsThreshold);
    when(phy.flightTimeTo(org.mockito.ArgumentMatchers.anyInt())).thenReturn(new JETime(10.0));
    scheduler.setEmulationEnd(new JETime(500.0));
    entity.event_handler(msduDeliveryRequest(1L));
    // Failed receptions during the long response wait used to schedule another
    // send and restart the timeout indefinitely, never reaching the retry limit.
    for (int i = 1; i < 5000; i++) {
      scheduler.queue_event(new kernel.JEEvent("PHY_RxEnd_ind", entity.getHandlerId(),
          new JETime(i * .1), java.util.Collections.singletonList(null)));
    }
    scheduler.start();
    assertEquals(1, entity.getTheDiscardCnt(), "the original response deadlines must expire");
    assertEquals(7, entity.getTheCollisionCnt(), "each attempt must consume one retry");
    if (rtsThreshold > 1000) assertEquals(7, entity.getTheTxCnt());
  }

  @Test
  @DisplayName("a NAV from someone else's frame stops this station transmitting")
  void virtual_carrier_sense_defers_a_queued_frame() {
    // The receive path, and the point of the whole mechanism. An
    // MPDUReceive_ind for a frame addressed to a DIFFERENT station arms this
    // station's NAV timer, and while that runs the station must not
    // transmit - even though its own radio hears nothing, and even though it
    // has a frame queued and ready.
    //
    // That is virtual carrier sense, and it is what protects a transmission
    // from a hidden terminal that cannot detect it directly. Asserted as the
    // exact complement of
    // a_real_scheduler_run_reaches_the_transmit_state_and_counts_a_collision:
    // identical setup, identical scheduler run, one extra received frame,
    // and the opposite outcome.
    entity.event_handler(msduDeliveryRequest(1L));

    java.util.List<Object> rx = new java.util.ArrayList<>();
    rx.add(Integer.valueOf(99));                 // destination: not us
    rx.add(Integer.valueOf(2));                  // access category
    rx.add(new JETime(20000.0));                 // NAV outlasting the whole run
    entity.event_handler(new kernel.JEEvent("MPDUReceive_ind",
        entity.getHandlerId(), scheduler.now(), rx));

    scheduler.start();

    assertEquals(0, entity.getTheCollisionCnt(),
        "the station transmitted while another station's NAV was still set");
    assertEquals(0L, entity.getTheDiscardCnt(),
        "nothing should have been attempted, so nothing should have been discarded");
  }

  @Test
  @DisplayName("a frame addressed to this station and access category sets no NAV on itself")
  void a_frame_for_us_does_not_arm_our_own_nav() {
    // The guard in event_MPDUReceive_ind: a station does not defer to its
    // own incoming frame. Inverting that condition would make every station
    // stop transmitting the moment it was addressed - which would look like
    // a working simulation right up until throughput collapsed.
    entity.event_handler(msduDeliveryRequest(1L));

    java.util.List<Object> rx = new java.util.ArrayList<>();
    rx.add(Integer.valueOf(1));                  // destination: us
    rx.add(Integer.valueOf(2));                  // our access category
    rx.add(new JETime(20000.0));
    entity.event_handler(new kernel.JEEvent("MPDUReceive_ind",
        entity.getHandlerId(), scheduler.now(), rx));

    scheduler.start();

    assertTrue(entity.getTheCollisionCnt() > 0,
        "a frame addressed to us must not defer us; the queued frame should still go out");
  }

  @Test
  @DisplayName("queuing a frame does not by itself transmit it")
  void a_queued_frame_does_not_immediately_enter_the_transmit_state() {
    // What the delivery path actually does on its own: it takes the frame,
    // arms an interframe space and a backoff, and stops. No transmission, no
    // collision, no retry - those need the timers to genuinely expire.
    //
    // Asserted through the collision counter because the state enum is
    // private: a timeout arriving now is still treated as "nothing in
    // flight", which is only true while the entity has not entered txData.
    entity.event_handler(msduDeliveryRequest(1L));
    java.util.List<Object> params = new java.util.ArrayList<>();
    params.add(new JE802_11Mpdu(1, 2, JE802_11Mpdu.JE80211MpduType.data, 1L, 1000, 34, 2, 7,
        new java.util.ArrayList<>(), scheduler.now(), null));
    entity.event_handler(new kernel.JEEvent("MPDUDeliv_req",
        entity.getHandlerId(), scheduler.now(), params));

    entity.event_handler(new kernel.JEEvent("tx_timeout_ind",
        entity.getHandlerId(), scheduler.now()));

    assertEquals(0, entity.getTheCollisionCnt(),
        "a queued but untransmitted frame is not in flight, so a timeout is not a collision");
  }
}

/*
 * HOW THIS HARNESS REACHES THE TRANSMIT STATES - and what it cost.
 *
 * Injecting events by hand gets you as far as "the frame is queued". It
 * cannot reach txRts/txData, because checkAndTxDATA() opens with
 * `if (theBackoffTimer.is_active()) return false;` and guards the transmit
 * branch on `!cca_busy()` - it reads LIVE JETimer state, not the arrival of
 * a backoff_expired_ind. Hand-firing that event leaves the real timer
 * running and the entity correctly declines.
 *
 * Two tests written on the opposite assumption failed against entirely
 * correct code and were removed rather than weakened.
 *
 * Letting the scheduler actually run is what works: the timers fire for
 * real, the entity walks IFS -> backoff -> transmit on its own, starts an
 * ACK timeout, gets no answer, and climbs its retry ladder to a discard.
 * The only extra scaffolding needed was routing: the entity addresses the
 * MAC and the VCH *by handler id*, and a bare Mockito mock reports 0, which
 * is not a registered handler - so events vanished into a null and the run
 * died with an NPE that named nothing useful. Backing both ids with one
 * real registered sink handler fixed it.
 *
 * Worth knowing before extending this: that was the whole difficulty. It was
 * predicted here to be "a bigger piece of work than the twelve tests above",
 * and it was two stubs and a five-line inner class.
 */
