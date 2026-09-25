package layer4_transport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import kernel.JETime;
import layer2_80211Mac.JE802HopInfo;

/**
 * Tests for TCP's two responses to a retransmission timeout: backing the timer
 * off, and refusing to measure a round trip it cannot attribute.
 *
 * <p>These are the halves of RFC 2988 that this simulator was missing. The
 * congestion window shrank on a timeout, but the sender kept retrying at the
 * same interval - so a link that had genuinely gone away was probed as hard
 * after the tenth failure as after the first - and every acknowledgement fed
 * the round-trip estimator, including the ambiguous ones that arrive after a
 * retransmission.
 */
class JE802TCPRetransmissionTest {

  private static final double NO_MINIMUM = 0.0;

  // ---------------------------------------------------------------
  // RFC 2988 section 5.5 - back off the timer
  // ---------------------------------------------------------------

  @Test
  @DisplayName("each timeout doubles the retransmission timeout")
  void the_timeout_doubles() {
    // The whole point: repeated failure has to produce exponentially less
    // traffic, not the same amount forever.
    assertEquals(2000.0, JE802TCPSender.backedOffRto(1000.0, NO_MINIMUM), 1e-9);
    assertEquals(4000.0, JE802TCPSender.backedOffRto(2000.0, NO_MINIMUM), 1e-9);
    assertEquals(8000.0, JE802TCPSender.backedOffRto(4000.0, NO_MINIMUM), 1e-9);
  }

  @Test
  @DisplayName("doubling stops at the ceiling rather than growing without bound")
  void the_backoff_is_bounded_above() {
    // RFC 2988 section 2.5 permits a maximum of at least 60s. Without one, a
    // connection to a destination that never returns doubles its timeout
    // until the number stops meaning anything.
    double atCeiling = JE802TCPSender.backedOffRto(40000.0, NO_MINIMUM);
    assertEquals(60000.0, atCeiling, 1e-9, "40s doubles to 80s, which must be clamped to 60s");

    assertEquals(60000.0, JE802TCPSender.backedOffRto(atCeiling, NO_MINIMUM), 1e-9,
        "already at the ceiling, it must stay there rather than climbing");
  }

  @Test
  @DisplayName("repeated backing off settles at the ceiling and stays finite")
  void backing_off_forever_terminates() {
    // A connection that never recovers backs off on every timeout for the
    // rest of the run. The value has to converge rather than overflow.
    double rto = 100.0;
    for (int timeout = 0; timeout < 50; timeout++) {
      rto = JE802TCPSender.backedOffRto(rto, NO_MINIMUM);
      assertTrue(Double.isFinite(rto), "RTO stopped being a number after " + timeout + " timeouts");
    }
    assertEquals(60000.0, rto, 1e-9);
  }

  @Test
  @DisplayName("the configured minimum still wins over a tiny doubled value")
  void the_floor_is_respected() {
    // The two bounds are easy to get the wrong way round, and the wrong order
    // only shows at the extremes a normal run never reaches - which is
    // exactly why this is asserted rather than assumed.
    assertEquals(500.0, JE802TCPSender.backedOffRto(1.0, 500.0), 1e-9,
        "2ms doubled is still below a 500ms floor");
  }

  @Test
  void the_ceiling_wins_over_a_higher_floor_only_when_it_should() {
    // A floor above the ceiling is a misconfiguration rather than a state to
    // silently resolve; the floor is applied last, so it wins. Pinned so the
    // order of the two clamps is a decision rather than an accident.
    assertEquals(90000.0, JE802TCPSender.backedOffRto(50000.0, 90000.0), 1e-9);
  }

  // ---------------------------------------------------------------
  // RFC 2988 section 3 - Karn's algorithm
  // ---------------------------------------------------------------

  private static JE802TCPBufferRecord record() {
    ArrayList<JE802HopInfo> route = new ArrayList<>();
    route.add(new JE802HopInfo(2, 6));
    JE802TCPPacket packet =
        new JE802TCPPacket(1L, 1000, 80, new JETime(0.0), true, false, 0, route);
    return new JE802TCPBufferRecord(null, packet, 2, route);
  }

  @Test
  @DisplayName("a packet sent once yields a usable round-trip sample")
  void a_first_transmission_is_measurable() {
    JE802TCPBufferRecord sentOnce = record();
    sentOnce.noteTransmission();

    assertFalse(sentOnce.wasRetransmitted(),
        "an ACK for a packet sent exactly once is unambiguous and must be measured");
  }

  @Test
  @DisplayName("a packet sent twice yields no usable sample - Karn's algorithm")
  void a_retransmitted_packet_is_not_measurable() {
    // THE property. An ACK for a retransmitted packet cannot be attributed to
    // a particular transmission. Measuring it anyway takes the time from the
    // latest send, so it reads short, which shortens the RTO that caused the
    // retransmission - the estimator chases its own tail exactly when the
    // network is worst.
    JE802TCPBufferRecord retransmitted = record();
    retransmitted.noteTransmission();
    retransmitted.noteTransmission();

    assertTrue(retransmitted.wasRetransmitted(),
        "an ACK for a packet sent twice is ambiguous and must not be measured");
  }

  @Test
  @DisplayName("a fresh record has not been transmitted at all")
  void a_record_starts_untransmitted() {
    assertFalse(record().wasRetransmitted());
  }

  @Test
  @DisplayName("the transmission count is independent of the in-flight flag")
  void clearing_the_sent_flag_does_not_forget_a_retransmission() {
    // The trap this test exists for. `sent` means "currently counted as in
    // flight" and is cleared on a timeout and on a duplicate ACK so the
    // packet can go out again - so deriving "was retransmitted" from it would
    // have answered false for most genuine retransmissions, since they are
    // sent precisely after that flag was cleared.
    JE802TCPBufferRecord rec = record();
    rec.noteTransmission();
    rec.setSent(true);

    rec.setSent(false); // what a timeout does to every record
    rec.noteTransmission();

    assertTrue(rec.wasRetransmitted(),
        "a retransmission after a timeout cleared the in-flight flag still counts");
  }
}
