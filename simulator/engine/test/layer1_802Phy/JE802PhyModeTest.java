package layer1_802Phy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

/**
 * Tests for {@link JE802PhyMode#getPacketErrorProb(int, double)}.
 *
 * <p>This runs once per receiver per transmission inside the medium's
 * hottest method, and it decides whether each individual frame is corrupted -
 * so every branch of it feeds directly into the throughput and delay numbers
 * students read out of a scenario. It had no coverage at all.
 */
class JE802PhyModeTest {

  /**
   * Builds a mode from XML the same way a scenario does. The class has no
   * setters, so a small DOM fixture is the only honest way to construct one
   * with known bit-error data.
   */
  private static JE802PhyMode phyMode(String bitErrorProbabilitiesPerDb) {
    String xml = "<aPhyMode Name=\"testmode\" Mbps=\"6\" bit_per_symbol=\"24\" id=\"1\""
        + " basic=\"true\" bitErrorProbabilitiesPerDb=\"" + bitErrorProbabilitiesPerDb + "\"/>";
    try {
      Node node = DocumentBuilderFactory.newInstance().newDocumentBuilder()
          .parse(new InputSource(new StringReader(xml))).getDocumentElement();
      return new JE802PhyMode(node);
    } catch (Exception e) {
      throw new IllegalStateException("test fixture failed to build", e);
    }
  }

  @Nested
  @DisplayName("Signal quality branches")
  class SignalQuality {

    @Test
    void negative_snir_always_corrupts_the_frame() {
      // Guard clause: a negative SNIR means the interference exceeds the
      // signal, so there is no point indexing the table at all.
      JE802PhyMode mode = phyMode("0.0,0.0,0.0");

      assertEquals(1.0, mode.getPacketErrorProb(100, -0.001));
      assertEquals(1.0, mode.getPacketErrorProb(100, -50));
    }

    @Test
    void snir_truncates_to_a_whole_dB_when_indexing() {
      // index = (int) SNIR, so everything in [2, 3) reads slot 2. Worth
      // pinning: it means the model has 1dB granularity, and a caller
      // expecting interpolation would be wrong.
      JE802PhyMode mode = phyMode("1.0,1.0,0.0,1.0");

      assertEquals(0.0, mode.getPacketErrorProb(100, 2.0));
      assertEquals(0.0, mode.getPacketErrorProb(100, 2.999));
      assertEquals(1.0, mode.getPacketErrorProb(100, 3.0), "slot 3 is a different entry");
    }

    @Test
    void an_snir_beyond_the_table_is_treated_as_error_free() {
      // Off the end of the measured curve means "very good signal", which
      // the MISSING_PROBABILITY sentinel (-1.0) funnels into the same
      // "<= 0 means no errors" branch a genuine 0.0 entry takes.
      JE802PhyMode mode = phyMode("0.5,0.4,0.3");

      assertEquals(0.0, mode.getPacketErrorProb(100, 99));
    }

    @Test
    void a_mode_with_no_bit_error_data_never_reports_errors() {
      // The empty-attribute path warns and leaves the table empty; every
      // lookup then misses. Pinned because "no data" silently meaning
      // "perfect link" is a surprising default worth being explicit about.
      JE802PhyMode mode = phyMode("");

      assertEquals(0.0, mode.getPacketErrorProb(1500, 10));
    }
  }

  @Nested
  @DisplayName("Bit error to packet error conversion")
  class PacketErrorConversion {

    @Test
    void a_certain_bit_error_gives_a_certain_packet_error() {
      JE802PhyMode mode = phyMode("1.0");

      assertEquals(1.0, mode.getPacketErrorProb(100, 0));
    }

    @Test
    void follows_one_minus_no_error_raised_to_the_bit_count() {
      // The actual model: a packet survives only if all 8*length bits do.
      JE802PhyMode mode = phyMode("0.001");
      int lengthBytes = 10;

      double expected = 1 - Math.pow(1 - 0.001, 8 * lengthBytes);

      assertEquals(expected, mode.getPacketErrorProb(lengthBytes, 0), 1e-12);
    }

    @Test
    void longer_frames_are_strictly_more_likely_to_be_corrupted() {
      // The property that makes the 1000-byte vs 120-byte scenario pair in
      // this repo behave differently, expressed directly.
      JE802PhyMode mode = phyMode("0.0001");

      double shortFrame = mode.getPacketErrorProb(120, 0);
      double longFrame = mode.getPacketErrorProb(1000, 0);

      assertTrue(longFrame > shortFrame,
          "1000-byte frame (" + longFrame + ") should beat 120-byte (" + shortFrame + ")");
    }

    @Test
    void a_better_snir_never_increases_the_error_probability() {
      // Monotonicity across a realistic decreasing bit-error curve. A
      // non-monotonic result would mean improving the signal made reception
      // worse, which would be a modelling error rather than a code style
      // question.
      JE802PhyMode mode = phyMode("0.5,0.2,0.05,0.01,0.001,0.0");

      double previous = Double.MAX_VALUE;
      for (int snir = 0; snir <= 5; snir++) {
        double current = mode.getPacketErrorProb(500, snir);
        assertTrue(current <= previous,
            "error probability rose from " + previous + " to " + current + " at " + snir + "dB");
        previous = current;
      }
    }

    @Test
    void a_very_long_frame_at_a_lossy_snir_approaches_certain_loss() {
      // Replaces a "0 <= p <= 1" range check, which every branch satisfied
      // by construction and so could never fail. This instead pins the
      // limiting behavior of 1-(1-p)^(8L): at a 5% bit error rate a
      // 1500-byte frame is essentially guaranteed to be corrupted, while a
      // 1-byte frame is not.
      JE802PhyMode mode = phyMode("0.05");

      assertEquals(1.0, mode.getPacketErrorProb(1500, 0), 1e-9);
      assertTrue(mode.getPacketErrorProb(1, 0) < 0.35,
          "a single byte should still often survive a 5% bit error rate");
    }

    @Test
    void an_out_of_range_table_entry_is_clamped_rather_than_propagated() {
      // Defends against a malformed scenario file: a bit error probability
      // above 1 or below 0 must not escape as a nonsensical packet error
      // probability.
      JE802PhyMode mode = phyMode("2.0,-3.0");

      assertEquals(1.0, mode.getPacketErrorProb(100, 0), "entry > 1 clamps to certain loss");
      assertEquals(0.0, mode.getPacketErrorProb(100, 1), "entry < 0 clamps to no loss");
    }
  }

  @Nested
  @DisplayName("Construction")
  class Construction {

    @Test
    void parses_its_attributes_from_the_scenario_xml() {
      JE802PhyMode mode = phyMode("0.1,0.2");

      assertEquals("testmode", mode.getName());
      assertEquals(6, mode.getRateMbps());
      assertEquals(24, mode.getBitsPerSymbol());
      assertEquals(1, mode.getModeId());
      assertTrue(mode.isBasic());
    }

    @Test
    void toString_renders_the_rate_as_shown_in_the_gui() {
      assertEquals("6Mb/s", phyMode("0.1").toString());
    }

    @Test
    void the_copy_constructor_makes_an_independent_bit_error_table() {
      // It clones the array rather than sharing the reference. If that ever
      // regressed, two PHY modes would alias one table and a per-mode edit
      // would corrupt the other.
      JE802PhyMode original = phyMode("0.25,0.125");
      JE802PhyMode duplicate = new JE802PhyMode(original);

      assertEquals(original.getPacketErrorProb(100, 0), duplicate.getPacketErrorProb(100, 0));
      assertEquals(original.getName(), duplicate.getName());
      assertNotSame(original, duplicate);
    }
  }
}
