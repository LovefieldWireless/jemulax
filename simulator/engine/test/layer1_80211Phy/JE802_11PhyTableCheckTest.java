package layer1_80211Phy;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import layer1_802Phy.JE802PhyMode;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

/**
 * {@link JE802_11Phy#phyModeTableProblem} - the load-time check on a
 * scenario's PHY-mode table.
 *
 * <p>Why this check exists at all: an {@code <aPhyMode>} states its rate
 * twice, as {@code Mbps} and as {@code bit_per_symbol}, and only the second
 * one does anything. Frame airtime is computed from {@code bit_per_symbol};
 * {@code Mbps} is used in exactly one place in the whole codebase, the
 * {@code rate[Mb/s]} column of {@code phymodes.csv}. Editing {@code Mbps}
 * alone therefore relabels the output and changes nothing else - the
 * simulation keeps running at the old rate and every number stays entirely
 * plausible. That is the failure mode this project has spent its time
 * hunting: wrong, quiet, and confident.
 *
 * <p>All 20 shipped scenarios satisfy the invariant (160 mode/symbol pairs
 * checked), so this rejects nothing that exists and only fires on a scenario
 * someone is part way through writing.
 */
@DisplayName("PHY-mode table consistency check")
class JE802_11PhyTableCheckTest {

  private static JE802PhyMode mode(int mbps, int bitsPerSymbol, boolean basic) {
    String xml = "<aPhyMode Name=\"m" + mbps + "\" Mbps=\"" + mbps + "\""
        + " bit_per_symbol=\"" + bitsPerSymbol + "\" id=\"1\""
        + " basic=\"" + basic + "\" bitErrorProbabilitiesPerDb=\"1,0\"/>";
    try {
      Node node = DocumentBuilderFactory.newInstance().newDocumentBuilder()
          .parse(new InputSource(new StringReader(xml))).getDocumentElement();
      return new JE802PhyMode(node);
    } catch (Exception e) {
      throw new IllegalStateException("test fixture failed to build", e);
    }
  }

  /** The 802.11a table as every shipped scenario declares it: 4us symbols. */
  private static List<JE802PhyMode> ofdmTable() {
    return Arrays.asList(
        mode(6, 24, true), mode(9, 36, false), mode(12, 48, true), mode(18, 72, false),
        mode(24, 96, true), mode(36, 144, false), mode(48, 192, false), mode(54, 216, false));
  }

  @Nested
  @DisplayName("Rate vs bits-per-symbol")
  class RateConsistency {

    @Test
    void the_shipped_802_11a_table_is_accepted() {
      // The regression guard that matters most: this check must never start
      // rejecting the scenarios in the repository.
      assertNull(JE802_11Phy.phyModeTableProblem(ofdmTable(), 4, true));
    }

    @Test
    void a_rate_edited_without_its_bits_per_symbol_is_rejected() {
      // The exact mistake: a student models a faster link by changing Mbps
      // and leaves bit_per_symbol alone. Airtime would stay at 6Mb/s while
      // phymodes.csv claimed 54.
      String problem = JE802_11Phy.phyModeTableProblem(
          Collections.singletonList(mode(54, 24, true)), 4, true);

      assertNotNull(problem, "54Mb/s with 24 bits per 4us symbol is 6Mb/s of airtime");
      assertTrue(problem.contains("bit_per_symbol=216"), problem);
      assertTrue(problem.contains("24"), problem);
    }

    @Test
    void the_message_says_which_of_the_two_the_simulation_actually_follows() {
      // Without this the reader knows the two disagree but not which one
      // won, and so cannot tell whether their results are mislabelled or
      // genuinely wrong. They are mislabelled - airtime follows
      // bit_per_symbol - and the message has to say so.
      String problem = JE802_11Phy.phyModeTableProblem(
          Collections.singletonList(mode(54, 24, true)), 4, true);

      assertTrue(problem.contains("Frame airtime follows bit_per_symbol"), problem);
    }

    @Test
    void the_same_table_is_rejected_under_a_different_symbol_duration() {
      // The invariant ties three numbers together, not two. An 802.11a table
      // declared on a PHY with 8us symbols is inconsistent even though the
      // table alone looks perfectly standard - which is why the check lives
      // on the PHY, where the symbol duration is, rather than on the mode.
      assertNotNull(JE802_11Phy.phyModeTableProblem(ofdmTable(), 8, true));
    }

    @Test
    void the_first_bad_mode_is_named_rather_than_the_first_mode() {
      // One bad entry in an otherwise fine table has to be findable. The
      // report names the mode, not just "the table".
      List<JE802PhyMode> table = Arrays.asList(
          mode(6, 24, true), mode(12, 48, true), mode(24, 999, true));

      String problem = JE802_11Phy.phyModeTableProblem(table, 4, true);

      assertNotNull(problem);
      assertTrue(problem.contains("'m24'"), problem);
    }
  }

  @Nested
  @DisplayName("Basic rate set")
  class BasicRates {

    @Test
    void a_table_with_no_basic_rate_is_rejected_when_control_frames_need_one() {
      // useBasicModesForCtrl="true" with nothing marked basic leaves
      // JE802Phy.basicModeFor with nothing to choose from. A misconfiguration
      // rather than a policy, so it fails at load instead of degrading
      // silently at the first CTS.
      List<JE802PhyMode> noneBasic = Arrays.asList(mode(6, 24, false), mode(54, 216, false));

      assertNotNull(JE802_11Phy.phyModeTableProblem(noneBasic, 4, true));
    }

    @Test
    void the_same_table_is_fine_when_control_frames_do_not_use_basic_rates() {
      // With the feature off, control frames go out at the data rate and the
      // basic set is genuinely irrelevant - so this must not be an error.
      List<JE802PhyMode> noneBasic = Arrays.asList(mode(6, 24, false), mode(54, 216, false));

      assertNull(JE802_11Phy.phyModeTableProblem(noneBasic, 4, false));
    }

    @Test
    void one_basic_rate_is_enough() {
      assertNull(JE802_11Phy.phyModeTableProblem(
          Arrays.asList(mode(6, 24, true), mode(54, 216, false)), 4, true));
    }
  }
}
