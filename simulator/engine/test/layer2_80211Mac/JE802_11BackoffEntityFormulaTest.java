package layer2_80211Mac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import kernel.JETime;

/**
 * Tests for the pure formulas inside {@link JE802_11BackoffEntity}.
 *
 * <p>The class itself is a ~1300-line stateful machine that needs a
 * {@code JE802_11Mac}, a {@code JE802_11Vch}, a timeline sink and a nested
 * MIB XML element before it can even be constructed, which is why GUIDE.md
 * defers decomposing it until characterization tests exist. Extracting its
 * formulas - expressions unchanged, so the golden master stays byte-identical
 * - is that gate being built one piece at a time. Nine so far, and
 * deliberately the nine a student is being taught rather than the nine
 * easiest to lift out:
 *
 * <ul>
 *   <li>the EDCA contention-window growth rule,</li>
 *   <li>the OFDM symbol count,</li>
 *   <li>the on-air frame size,</li>
 *   <li>the transmission duration, i.e. the airtime calculation,</li>
 *   <li>the three-part RTS/CTS/ACK NAV chain,</li>
 *   <li>the response timeout that decides whether a transmission failed,</li>
 *   <li>the EDCA arbitration inter-frame space,</li>
 *   <li>and the RTS threshold predicate.</li>
 * </ul>
 *
 * <p>Each was unreachable from a test while it sat inline in a method that
 * needed a whole station around it, which is how the CTS NAV came to
 * over-reserve the medium (see {@code NavChain}) without anything noticing.
 */
class JE802_11BackoffEntityFormulaTest {

  @Nested
  @DisplayName("EDCA contention window growth")
  class ContentionWindow {

    /** The persistence factor legacy DCF behavior corresponds to. */
    private static final double DOUBLING = 2.0;

    @Test
    void a_persistence_factor_of_two_reproduces_the_classic_doubling_ladder() {
      // 15 -> 31 -> 63 -> 127 ... the sequence in every 802.11 textbook.
      // It only comes out this cleanly because the +1/-1 pair converts
      // between "window size" and the all-ones "CW" representation.
      int cwMax = 1023;

      assertEquals(31, JE802_11BackoffEntity.nextContentionWindow(15, DOUBLING, cwMax));
      assertEquals(63, JE802_11BackoffEntity.nextContentionWindow(31, DOUBLING, cwMax));
      assertEquals(127, JE802_11BackoffEntity.nextContentionWindow(63, DOUBLING, cwMax));
      assertEquals(255, JE802_11BackoffEntity.nextContentionWindow(127, DOUBLING, cwMax));
    }

    @Test
    void growth_saturates_at_cw_max_and_stays_there() {
      // Retrying forever must not grow the window without bound.
      int cwMax = 1023;
      int cw = 1023;

      for (int retry = 0; retry < 10; retry++) {
        cw = JE802_11BackoffEntity.nextContentionWindow(cw, DOUBLING, cwMax);
        assertEquals(cwMax, cw, "window escaped its ceiling on retry " + retry);
      }
    }

    @Test
    void a_window_below_the_ceiling_is_clamped_rather_than_overshooting() {
      // 511 would double to 1023 exactly; 600 would overshoot to 1201 and
      // must come back as the ceiling.
      assertEquals(1023, JE802_11BackoffEntity.nextContentionWindow(511, DOUBLING, 1023));
      assertEquals(1023, JE802_11BackoffEntity.nextContentionWindow(600, DOUBLING, 1023));
    }

    @Test
    void a_fractional_persistence_factor_grows_more_gently_than_doubling() {
      // This is what EDCA adds over legacy DCF: different access categories
      // can back off at different rates, so a high-priority category with a
      // smaller PF recovers faster after a collision.
      int gentle = JE802_11BackoffEntity.nextContentionWindow(15, 1.5, 1023);
      int aggressive = JE802_11BackoffEntity.nextContentionWindow(15, DOUBLING, 1023);

      assertEquals(23, gentle); // round(16 * 1.5) - 1
      assertTrue(gentle < aggressive);
    }

    @Test
    void a_persistence_factor_of_one_leaves_the_window_unchanged() {
      // The identity case - useful as a sanity anchor on the +1/-1 pairing,
      // which would be off by one if either half were dropped.
      for (int cw : new int[] {0, 15, 31, 255}) {
        assertEquals(cw, JE802_11BackoffEntity.nextContentionWindow(cw, 1.0, 1023));
      }
    }

    @Test
    void the_zero_floor_is_actually_exercised() {
      // Deliberately chosen to make the raw expression go negative:
      // round((0 + 1) * 0.4) - 1 = round(0.4) - 1 = -1, which the floor
      // must clamp to 0. An earlier version of this test used PF 0.5, where
      // round(0.5) = 1 gives grown = 0 - so the guard was never reached and
      // deleting `if (grown < 0) return 0;` passed the whole suite.
      assertEquals(0, JE802_11BackoffEntity.nextContentionWindow(0, 0.4, 1023));
      assertEquals(0, JE802_11BackoffEntity.nextContentionWindow(0, 0.0, 1023));
    }

    @Test
    void the_window_never_goes_negative_for_any_shrinking_factor() {
      for (double pf = 0.0; pf <= 1.0; pf += 0.05) {
        for (int cw : new int[] {0, 1, 3, 7, 15}) {
          int result = JE802_11BackoffEntity.nextContentionWindow(cw, pf, 1023);
          assertTrue(result >= 0,
              "negative contention window " + result + " from cw=" + cw + " pf=" + pf);
        }
      }
    }

    @Test
    void repeated_shrinking_settles_at_zero_rather_than_oscillating() {
      int cw = 31;
      for (int i = 0; i < 20; i++) {
        cw = JE802_11BackoffEntity.nextContentionWindow(cw, 0.5, 1023);
        assertTrue(cw >= 0, "went negative on step " + i);
      }
      assertEquals(0, cw);
    }
  }

  @Nested
  @DisplayName("OFDM symbol count")
  class SymbolCount {

    @Test
    void an_exact_multiple_needs_no_padding_symbol() {
      assertEquals(1, JE802_11BackoffEntity.symbolsForPayload(24, 24));
      assertEquals(10, JE802_11BackoffEntity.symbolsForPayload(240, 24));
    }

    @Test
    void a_partial_symbol_is_rounded_up() {
      // The last symbol is padded, never shared - getting this wrong would
      // under-count transmission time for almost every frame.
      assertEquals(2, JE802_11BackoffEntity.symbolsForPayload(25, 24));
      assertEquals(2, JE802_11BackoffEntity.symbolsForPayload(47, 24));
      assertEquals(11, JE802_11BackoffEntity.symbolsForPayload(241, 24));
    }

    @Test
    void a_single_bit_still_costs_a_whole_symbol() {
      assertEquals(1, JE802_11BackoffEntity.symbolsForPayload(1, 24));
    }

    @Test
    void an_empty_payload_costs_no_symbols() {
      assertEquals(0, JE802_11BackoffEntity.symbolsForPayload(0, 24));
    }

    @Test
    void matches_a_reference_ceiling_division_across_the_realistic_range() {
      // Cross-checks the integer trick against floating-point ceil for every
      // 802.11a/g bits-per-symbol value, over frame sizes spanning the legal
      // MTU range.
      for (int bitsPerSymbol : new int[] {24, 36, 48, 72, 96, 144, 192, 216}) {
        for (int payloadBits = 0; payloadBits <= 12000; payloadBits += 7) {
          assertEquals((int) Math.ceil(payloadBits / (double) bitsPerSymbol),
              JE802_11BackoffEntity.symbolsForPayload(payloadBits, bitsPerSymbol),
              "mismatch at " + payloadBits + " bits / " + bitsPerSymbol + " bps");
        }
      }
    }

  }

  @Nested
  @DisplayName("On-air frame size")
  class FrameSize {

    @Test
    void adds_the_mac_header_and_the_frame_check_sequence_to_the_body() {
      assertEquals(1500 + 34 + 4,
          JE802_11BackoffEntity.frameSizeBytes(1500, 34, 4, false));
    }

    @Test
    void an_empty_body_still_costs_its_header_and_fcs() {
      // Control frames - ACK, CTS, RTS - are all header and no body.
      assertEquals(14 + 4, JE802_11BackoffEntity.frameSizeBytes(0, 14, 4, false));
    }

    @Test
    @DisplayName("WEP costs 8 bytes per frame - a 4-byte IV and a 4-byte ICV")
    void wep_adds_eight_bytes() {
      // This used to assert 256, the value the simulator actually used:
      // 8 * 32, the right number of bytes multiplied by the bits in each of
      // them. It was pinned rather than fixed because no scenario in the
      // repository enables WEP - all 311 occurrences of dot11WepEncryption
      // are "false" - so the correction could not be checked against the
      // golden master.
      //
      // Which is precisely why a unit test is the right instrument for it:
      // a whole-simulation diff cannot see a path no simulation takes, and
      // "known to be wrong, and left wrong" is not a resting place for a
      // constant that a student enabling WEP would silently inherit.
      int withoutWep = JE802_11BackoffEntity.frameSizeBytes(100, 34, 4, false);
      int withWep = JE802_11BackoffEntity.frameSizeBytes(100, 34, 4, true);

      assertEquals(8, withWep - withoutWep, "IEEE 802.11 WEP: 4-byte IV + 4-byte ICV");
      assertEquals(JE802_11BackoffEntity.WEP_OVERHEAD_BYTE, withWep - withoutWep);
    }

    @Test
    void wep_is_the_only_difference_between_the_two_branches() {
      // Guards against a "fix" that changed the overhead by also changing
      // how the rest of the frame is counted.
      for (int body : new int[] {0, 1, 100, 1500}) {
        assertEquals(JE802_11BackoffEntity.frameSizeBytes(body, 34, 4, false)
                + JE802_11BackoffEntity.WEP_OVERHEAD_BYTE,
            JE802_11BackoffEntity.frameSizeBytes(body, 34, 4, true),
            "body size " + body);
      }
    }
  }

  @Nested
  @DisplayName("Transmission duration")
  class TransmissionDuration {

    // 802.11a/g OFDM parameters, the ones the ETH course scenarios use.
    private static final JETime PREAMBLE = new JETime(0.016);        // 16us
    private static final JETime PLCP_HEADER = new JETime(0.004);     // 4us, one symbol
    private static final JETime SYMBOL = new JETime(0.004);          // 4us
    private static final int SERVICE_BITS = 16;
    private static final int TAIL_BITS = 6;

    @Test
    void tailIsIncludedBeforeRoundingToWholeSymbols() {
      // 16 service bits plus 1,048 bytes exactly fill 350 symbols.
      assertEquals(1420, JE802_11BackoffEntity.transmissionDuration(
          PREAMBLE, PLCP_HEADER, SERVICE_BITS, 0, SYMBOL, 1048, 24).getTime());
      assertEquals(1424, JE802_11BackoffEntity.transmissionDuration(
          PREAMBLE, PLCP_HEADER, SERVICE_BITS, TAIL_BITS, SYMBOL, 1048, 24).getTime());
      assertEquals(1420, JE802_11BackoffEntity.transmissionDuration(
          PREAMBLE, PLCP_HEADER, SERVICE_BITS, TAIL_BITS, SYMBOL, 1047, 24).getTime());
    }

    @Test
    void matches_a_duration_computed_by_hand() {
      // The whole point of this test: a number a student can derive on
      // paper and check against.
      //
      // A 1500-byte body at 6 Mb/s (24 bits per OFDM symbol), 34 bytes of
      // MAC header, 4 bytes of FCS:
      //   on-air bytes  = 1500 + 34 + 4                = 1538
      //   payload bits  = 16 + 1538*8 + 6              = 12326
      //   symbols       = ceil(12326 / 24)             = 514  (513.58 rounds up)
      //   payload time  = 514 * 4us                    = 2056us
      //   total         = 16us + 4us + 2056us          = 2076us = 2.076ms
      JETime duration = JE802_11BackoffEntity.transmissionDuration(
          PREAMBLE, PLCP_HEADER, SERVICE_BITS, TAIL_BITS, SYMBOL,
          JE802_11BackoffEntity.frameSizeBytes(1500, 34, 4, false), 24);

      assertEquals(2.076, duration.getTimeMs(), 1e-9);
    }

    @Test
    void a_faster_phy_mode_shortens_only_the_payload_not_the_preamble() {
      // The property that makes short frames disproportionately expensive,
      // and the reason 802.11 throughput never approaches its nominal rate:
      // raising the PHY mode shortens the payload symbols and nothing else.
      // The 20us of preamble and PLCP header are charged identically at
      // 6 Mb/s and at 54 Mb/s.
      //
      // The speed-up is deliberately NOT asserted as exactly 9x, even though
      // 216/24 = 9. The last symbol is padded rather than shared, and that
      // padding is proportionally more expensive the more each symbol
      // carries: 12326 payload bits need ceil(12326/24) = 514 symbols but
      // only ceil(12326/216) = 58, and 514/58 = 8.862, not 9. An earlier
      // version of this test asserted 9.0 and failed - the arithmetic in the
      // test was wrong, not the code. Pinning the shortfall is worth more
      // than pinning the ideal ratio, because the shortfall is the real
      // behaviour.
      int onAirBytes = JE802_11BackoffEntity.frameSizeBytes(1500, 34, 4, false);

      JETime slow = JE802_11BackoffEntity.transmissionDuration(
          PREAMBLE, PLCP_HEADER, SERVICE_BITS, TAIL_BITS, SYMBOL, onAirBytes, 24);
      JETime fast = JE802_11BackoffEntity.transmissionDuration(
          PREAMBLE, PLCP_HEADER, SERVICE_BITS, TAIL_BITS, SYMBOL, onAirBytes, 216);

      double fixedOverhead_ms = 0.020;
      double slowPayload = slow.getTimeMs() - fixedOverhead_ms;
      double fastPayload = fast.getTimeMs() - fixedOverhead_ms;
      double speedup = slowPayload / fastPayload;

      assertEquals(514.0 / 58.0, speedup, 1e-9,
          "payload speed-up should be the ratio of the padded symbol counts");
      assertTrue(speedup < 9.0,
          "symbol padding must make the speed-up fall short of the nominal 9x, was " + speedup);
      assertTrue(fast.getTimeMs() > fixedOverhead_ms,
          "the fixed preamble and header survive any PHY mode");
    }

    @Test
    void a_zero_length_frame_still_costs_the_preamble_header_and_one_symbol() {
      // The floor on airtime, and why ACKs are not free. Even with nothing
      // to send, the service field occupies a symbol that must be padded.
      JETime duration = JE802_11BackoffEntity.transmissionDuration(
          PREAMBLE, PLCP_HEADER, SERVICE_BITS, TAIL_BITS, SYMBOL, 0, 24);

      assertEquals(0.016 + 0.004 + 0.004, duration.getTimeMs(), 1e-9);
    }

    @Test
    void duration_grows_monotonically_with_frame_size() {
      JETime previous = JE802_11BackoffEntity.transmissionDuration(
          PREAMBLE, PLCP_HEADER, SERVICE_BITS, TAIL_BITS, SYMBOL, 0, 24);
      for (int bytes = 1; bytes <= 2304; bytes++) {
        JETime current = JE802_11BackoffEntity.transmissionDuration(
            PREAMBLE, PLCP_HEADER, SERVICE_BITS, TAIL_BITS, SYMBOL, bytes, 24);
        assertTrue(current.getTimeMs() >= previous.getTimeMs(),
            "airtime shrank going from " + (bytes - 1) + " to " + bytes + " bytes");
        previous = current;
      }
    }
  }

  @Nested
  @DisplayName("RTS/CTS NAV chain")
  class NavChain {

    // All microsecond-aligned on purpose. JETime stores milliseconds as
    // whole microseconds, so a duration like 0.0392ms silently becomes
    // 0.039 - which is realistic (the simulator genuinely works at 1us
    // granularity) but makes a hand-computed expectation look wrong when it
    // is the test's constants that are unrepresentable.
    private static final JETime SIFS = new JETime(0.016);          // 16us
    private static final JETime PLCP_HEADER = new JETime(0.020);   // 20us
    private static final JETime RTS_TX = new JETime(0.052);        // 52us
    private static final JETime CTS_TX = new JETime(0.044);        // 44us
    private static final JETime DATA_TX = new JETime(2.076);       // 1500B at 6Mb/s
    private static final JETime ACK_TX = new JETime(0.044);        // 44us

    private JETime rtsNav() {
      return JE802_11BackoffEntity.rtsNavDuration(
          RTS_TX, PLCP_HEADER, SIFS, CTS_TX, DATA_TX, ACK_TX);
    }

    private JETime ctsNav() {
      return JE802_11BackoffEntity.ctsNavDuration(rtsNav(), SIFS, RTS_TX);
    }

    /**
     * What a station that starts its NAV timer at the end of the CTS's PLCP
     * header genuinely still has to sit through: the rest of the CTS frame,
     * then SIFS + DATA + SIFS + ACK.
     *
     * <p>The leading {@code CTS_TX - PLCP_HEADER} is easy to forget and is
     * the whole subtlety of this chain - see {@code ctsNavDuration}'s
     * documentation for why the convention includes it. Leaving it out is
     * what made an earlier reading of this code conclude the CTS NAV was
     * 12us too LONG when it was in fact 12us too SHORT.
     */
    private static double remainingExchange_ms() {
      return (0.044 - 0.020) + 0.016 + 2.076 + 0.016 + 0.044;
    }

    @Test
    void an_rts_reserves_the_rest_of_itself_plus_the_whole_exchange() {
      // (RTS - PLCP header) + SIFS + CTS + SIFS + DATA + SIFS + ACK.
      //
      // The leading term is a modelling choice worth being explicit about:
      // NAV here runs from the end of the PLCP header of the frame carrying
      // it, so the remainder of the RTS itself is inside the reservation.
      // 802.11's Duration field is measured from the end of the frame and
      // would not include it.
      double expected = (0.052 - 0.020) + 0.016 + 0.044 + 0.016 + 2.076 + 0.016 + 0.044;

      assertEquals(expected, rtsNav().getTimeMs(), 1e-9);
    }

    @Test
    void an_ack_reserves_only_the_rest_of_itself() {
      // Nothing follows an ACK, so its NAV covers no further frames. If this
      // grew extra terms, stations would defer past the end of an exchange
      // that had already finished.
      assertEquals(0.044 - 0.020,
          JE802_11BackoffEntity.ackNavDuration(ACK_TX, PLCP_HEADER).getTimeMs(), 1e-9);
    }

    @Test
    void the_cts_nav_reserves_exactly_what_remains_of_the_exchange() {
      // THE property of the whole chain. A station that heard only the CTS -
      // the hidden terminal, which is the entire point of RTS/CTS - must come
      // away deferring for exactly the rest of the CTS plus
      // SIFS + DATA + SIFS + ACK. Not more, which wastes airtime; and above
      // all not less, which is a collision with the ACK.
      //
      // This used to be 12us short, via `rtsNav - SIFS - ctsTx - plcp`:
      //
      //   = (rtsTx - 2*plcp) + SIFS + DATA + SIFS + ACK
      //
      // which misses the correct value by rtsTx - ctsTx - plcp = 52-44-20 =
      // -12us. Exact equality is asserted rather than a bound, because both
      // directions are wrong and only one of them is loud.
      assertEquals(remainingExchange_ms(), ctsNav().getTimeMs(), 1e-9);
    }

    @Test
    void the_cts_nav_still_covers_everything_that_actually_remains() {
      // Kept as a separate, weaker assertion on purpose. The equality above
      // is the specification; this is the consequence that actually breaks
      // the protocol if it is violated, and stating it in its own words means
      // a future change to the formula cannot quietly redefine "correct"
      // without someone reading this line.
      assertTrue(ctsNav().getTimeMs() >= remainingExchange_ms(),
          "CTS NAV ends before the exchange it is protecting");
    }

    @Test
    void the_cts_nav_is_shorter_than_the_rts_nav_it_came_from() {
      assertTrue(ctsNav().getTimeMs() < rtsNav().getTimeMs(),
          "time only moves forwards - the CTS reserves less than the RTS did");
    }

    @Test
    void every_nav_in_the_chain_is_a_positive_duration() {
      // A negative NAV would be silently meaningless rather than an error.
      assertTrue(rtsNav().getTimeMs() > 0, "RTS NAV");
      assertTrue(ctsNav().getTimeMs() > 0, "CTS NAV");
      assertTrue(JE802_11BackoffEntity.ackNavDuration(ACK_TX, PLCP_HEADER).getTimeMs() > 0,
          "ACK NAV");
    }

    /**
     * When each frame of the exchange starts, taking the RTS to start at 0.
     * A NAV is not a duration you can check in isolation - it only means
     * anything relative to the instant the frame carrying it went on the air.
     */
    private static double frameStart_ms(final String frame) {
      double rts = 0.0;
      double cts = rts + RTS_TX.getTimeMs() + SIFS.getTimeMs();
      double data = cts + CTS_TX.getTimeMs() + SIFS.getTimeMs();
      double ack = data + DATA_TX.getTimeMs() + SIFS.getTimeMs();
      switch (frame) {
        case "RTS": return rts;
        case "CTS": return cts;
        case "DATA": return data;
        case "ACK": return ack;
        default: throw new IllegalArgumentException(frame);
      }
    }

    /** The instant the ACK finishes - the moment the medium is genuinely free again. */
    private static double exchangeEnd_ms() {
      return frameStart_ms("ACK") + ACK_TX.getTimeMs();
    }

    /**
     * Where a station that heard only this frame stops deferring: the frame
     * starts, the receiver spends preamble+header getting in sync, its NAV
     * timer starts there, and runs for the announced NAV.
     */
    private static double navExpiry_ms(final String frame, final JETime nav) {
      return frameStart_ms(frame) + PLCP_HEADER.getTimeMs() + nav.getTimeMs();
    }

    private JETime dataNav() {
      return JE802_11BackoffEntity.dataNavDuration(DATA_TX, PLCP_HEADER, SIFS, ACK_TX);
    }

    @Test
    void every_nav_in_the_exchange_expires_at_the_same_instant() {
      // THE invariant, and the one property that ties the four formulas
      // together instead of checking each against its own hand-computed
      // literal. Whichever frame a station happened to hear - and which one
      // that is, is exactly what the hidden-terminal problem is about - it
      // must come away deferring until the same moment: the end of the ACK.
      //
      // Every other test in this class restates the convention in a fresh
      // literal, so a future change to the convention could update them
      // one at a time and leave the chain internally inconsistent while all
      // of them stayed green. This one cannot be satisfied piecemeal.
      //
      // It is also the check that would have caught the 12us-short CTS
      // immediately, and caught it with the right sign: the CTS NAV expired
      // 12us BEFORE the end of the ACK, i.e. during it.
      double end = exchangeEnd_ms();
      assertEquals(end, navExpiry_ms("RTS", rtsNav()), 1e-9, "RTS NAV");
      assertEquals(end, navExpiry_ms("CTS", ctsNav()), 1e-9, "CTS NAV");
      assertEquals(end, navExpiry_ms("DATA", dataNav()), 1e-9, "DATA NAV");
      assertEquals(end, navExpiry_ms("ACK",
          JE802_11BackoffEntity.ackNavDuration(ACK_TX, PLCP_HEADER)), 1e-9, "ACK NAV");
    }

    @Test
    void a_data_frame_reserves_the_rest_of_itself_plus_sifs_and_ack() {
      // The DATA NAV in its own right. It was the only one of the four left
      // inline in event_MPDUDeliv_req rather than extracted, and so the only
      // one with nothing checking it - while being the sole thing that tells
      // a station which heard the DATA but missed the RTS/CTS that an ACK is
      // still to come.
      assertEquals((2.076 - 0.020) + 0.016 + 0.044, dataNav().getTimeMs(), 1e-9);
    }

    @Test
    void the_data_nav_is_the_cts_nav_less_the_cts_and_its_sifs() {
      // Two independent derivations of the same deadline must agree. The CTS
      // NAV is computed by subtraction from the RTS NAV; the DATA NAV is
      // computed additively from scratch. Nothing in the code makes them
      // agree - only the shared convention does.
      assertEquals(ctsNav().getTimeMs() - CTS_TX.getTimeMs() - SIFS.getTimeMs(),
          dataNav().getTimeMs(), 1e-9);
    }

    @Test
    void a_longer_data_frame_extends_both_navs_by_the_same_amount() {
      // The CTS NAV tracks the data frame it is protecting, even though its
      // formula never mentions it - it inherits it through the RTS NAV.
      JETime longerData = new JETime(DATA_TX.getTimeMs() + 1.0);
      JETime longerRtsNav = JE802_11BackoffEntity.rtsNavDuration(
          RTS_TX, PLCP_HEADER, SIFS, CTS_TX, longerData, ACK_TX);

      assertEquals(1.0, longerRtsNav.getTimeMs() - rtsNav().getTimeMs(), 1e-9);
      assertEquals(1.0,
          JE802_11BackoffEntity.ctsNavDuration(longerRtsNav, SIFS, RTS_TX).getTimeMs()
              - ctsNav().getTimeMs(),
          1e-9);
    }
  }

  @Nested
  @DisplayName("Response timeouts")
  class ResponseTimeouts {

    private static final JETime SIFS = new JETime(0.016);
    private static final JETime SLOT = new JETime(0.009);
    private static final JETime RTS_TX = new JETime(0.052);
    private static final JETime CTS_TX = new JETime(0.044);
    private static final JETime DATA_TX = new JETime(2.076);
    private static final JETime ACK_TX = new JETime(0.044);

    @Test
    void a_cts_timeout_covers_the_rts_a_sifs_the_cts_and_one_slot() {
      assertEquals(0.052 + 0.016 + 0.044 + 0.009,
          JE802_11BackoffEntity.responseTimeout(RTS_TX, SIFS, CTS_TX, SLOT).getTimeMs(), 1e-9);
    }

    @Test
    void an_ack_timeout_has_the_same_shape_with_data_and_ack() {
      // Both call sites were written out separately in identical shape; this
      // is the assertion that they are in fact the same rule.
      assertEquals(2.076 + 0.016 + 0.044 + 0.009,
          JE802_11BackoffEntity.responseTimeout(DATA_TX, SIFS, ACK_TX, SLOT).getTimeMs(), 1e-9);
    }

    @Test
    void the_timeout_outlasts_the_response_it_is_waiting_for() {
      // The property that makes the timeout correct rather than merely
      // plausible: a response that arrives exactly on schedule must land
      // inside the window, with the slot time as the margin.
      //
      // Without the slot term the timeout equals the arrival instant
      // exactly, so the strict inequality below already fails - verified by
      // running that mutation. The explicit margin assertion is kept anyway
      // because it pins the size of the slack, not just its existence: a
      // margin of some other value would still satisfy the ordering.
      JETime timeout = JE802_11BackoffEntity.responseTimeout(DATA_TX, SIFS, ACK_TX, SLOT);
      double responseArrivesAt = 2.076 + 0.016 + 0.044;

      assertTrue(timeout.getTimeMs() > responseArrivesAt,
          "a punctual response must not be read as a loss");
      assertEquals(0.009, timeout.getTimeMs() - responseArrivesAt, 1e-9,
          "the margin should be exactly one slot time - without it the simulator retries too "
              + "eagerly and inflates the collision rate");
    }

    @Test
    void a_slower_response_phy_mode_extends_the_timeout() {
      // The ACK is sent at the basic rate, not the data rate, so a slower
      // basic rate has to widen the window or every frame looks lost.
      JETime slowAck = new JETime(ACK_TX.getTimeMs() * 2);

      assertTrue(
          JE802_11BackoffEntity.responseTimeout(DATA_TX, SIFS, slowAck, SLOT).getTimeMs()
              > JE802_11BackoffEntity.responseTimeout(DATA_TX, SIFS, ACK_TX, SLOT).getTimeMs());
    }

    @Test
    void the_frame_argument_is_not_mutated() {
      // JETime.plus() returns a new instance, so this holds - but the DATA
      // call site passes the MPDU's own stored txTime straight in, and if
      // that ever changed to an in-place accumulate the frame would get
      // longer every time it was retried.
      JETime data = new JETime(2.076);
      JE802_11BackoffEntity.responseTimeout(data, SIFS, ACK_TX, SLOT);

      assertEquals(2.076, data.getTimeMs(), 1e-9);
    }
  }

  @Nested
  @DisplayName("EDCA arbitration inter-frame space")
  class ArbitrationInterFrameSpace {

    private static final JETime SIFS = new JETime(0.016);
    private static final JETime SLOT = new JETime(0.009);

    @Test
    void is_a_sifs_plus_a_whole_number_of_slot_times() {
      assertEquals(0.016 + 2 * 0.009,
          JE802_11BackoffEntity.arbitrationInterFrameSpace(SIFS, SLOT, 2).getTimeMs(), 1e-9);
    }

    @Test
    void a_higher_priority_category_waits_strictly_less() {
      // The entire EDCA priority mechanism, asserted. A smaller AIFSN starts
      // counting down sooner after the medium goes idle, which is how voice
      // beats background with no scheduler anywhere in the system. The
      // 802.11e default AIFSNs are 2 for voice and video, 3 for best effort,
      // 7 for background.
      double voice = JE802_11BackoffEntity.arbitrationInterFrameSpace(SIFS, SLOT, 2).getTimeMs();
      double bestEffort =
          JE802_11BackoffEntity.arbitrationInterFrameSpace(SIFS, SLOT, 3).getTimeMs();
      double background =
          JE802_11BackoffEntity.arbitrationInterFrameSpace(SIFS, SLOT, 7).getTimeMs();

      assertTrue(voice < bestEffort, "voice should reach the medium before best effort");
      assertTrue(bestEffort < background, "best effort should reach it before background");
      assertEquals(5 * 0.009, background - voice, 1e-9,
          "the gap between categories is exactly their AIFSN difference in slot times");
    }

    @Test
    void an_aifsn_of_zero_degenerates_to_a_plain_sifs() {
      // Not a legal EDCA configuration, but scenario XML can specify it and
      // nothing rejects it - so it is worth knowing that it yields SIFS
      // rather than throwing or producing a negative interval.
      assertEquals(0.016,
          JE802_11BackoffEntity.arbitrationInterFrameSpace(SIFS, SLOT, 0).getTimeMs(), 1e-9);
    }
  }

  @Nested
  @DisplayName("RTS threshold")
  class RtsThreshold {

    @Test
    void a_frame_above_the_threshold_is_protected() {
      assertTrue(JE802_11BackoffEntity.needsRtsProtection(1500, 500));
    }

    @Test
    void a_frame_below_the_threshold_is_not() {
      assertFalse(JE802_11BackoffEntity.needsRtsProtection(100, 500));
    }

    @Test
    void the_threshold_itself_is_inclusive() {
      // Pinned because the comment on this predicate used to say the
      // opposite. The original expression is `!(size < threshold)`, which
      // for size == threshold is `!(false)` = protected - so the threshold
      // is inclusive, and the doc claiming a frame exactly at it goes
      // unprotected was simply wrong.
      //
      // Worth a test of its own rather than trusting the reading: this is
      // exactly the kind of boundary someone "corrects" in the wrong
      // direction while tidying up, and no scenario would visibly break.
      assertTrue(JE802_11BackoffEntity.needsRtsProtection(500, 500),
          "a frame exactly at the RTS threshold IS protected");
      assertFalse(JE802_11BackoffEntity.needsRtsProtection(499, 500));
    }

    @Test
    void a_threshold_above_every_legal_frame_disables_rts_entirely() {
      // How RTS/CTS is turned off in practice - the scenario sets a
      // threshold larger than the maximum MSDU rather than a flag.
      assertFalse(JE802_11BackoffEntity.needsRtsProtection(2304, 100000));
    }
  }
}
