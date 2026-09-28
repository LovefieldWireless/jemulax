package layer1_802Phy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

/**
 * {@link JE802Phy#basicModeFor} - which rate a CTS or an ACK goes out at.
 *
 * <p>It decides the airtime of every control frame in the simulation, and
 * through that the NAV each one announces, so it feeds straight into the
 * throughput numbers a student reads out of a scenario. It had no test,
 * because reaching it meant constructing a whole PHY.
 *
 * <p>What it used to do was index the mode table by position - {@code get(4)},
 * {@code get(2)}, {@code get(0)} - while the {@code basic="true"} attribute
 * that names the same concept was parsed, stored, printed and then ignored.
 * The two agreed for every shipped scenario by coincidence of table order.
 * These tests pin the mapping that coincidence produced (so the rewrite
 * moves no numbers) and then pin the two things the positional version got
 * wrong, which is what makes the rewrite worth having.
 */
@DisplayName("Basic rate selection for control frames")
class JE802PhyBasicModeTest {

  private static JE802PhyMode mode(int mbps, int id, boolean basic) {
    String xml = "<aPhyMode Name=\"m" + mbps + "\" Mbps=\"" + mbps + "\""
        + " bit_per_symbol=\"" + (mbps * 4) + "\" id=\"" + id + "\""
        + " basic=\"" + basic + "\" bitErrorProbabilitiesPerDb=\"1,0\"/>";
    try {
      Node node = DocumentBuilderFactory.newInstance().newDocumentBuilder()
          .parse(new InputSource(new StringReader(xml))).getDocumentElement();
      return new JE802PhyMode(node);
    } catch (Exception e) {
      throw new IllegalStateException("test fixture failed to build", e);
    }
  }

  /** The 802.11a table every scenario in this tree ships, in declaration order. */
  private static List<JE802PhyMode> ofdmTable() {
    return new ArrayList<>(Arrays.asList(
        mode(6, 1, true), mode(9, 2, false), mode(12, 3, true), mode(18, 4, false),
        mode(24, 5, true), mode(36, 6, false), mode(48, 7, false), mode(54, 8, false)));
  }

  private static int basicRateFor(List<JE802PhyMode> table, int dataRateMbps) {
    JE802PhyMode data = null;
    for (JE802PhyMode m : table) {
      if (m.getRateMbps() == dataRateMbps) {
        data = m;
      }
    }
    return JE802Phy.basicModeFor(table, data).getRateMbps();
  }

  @Nested
  @DisplayName("The 802.11a mapping")
  class StandardTable {

    @Test
    void every_data_rate_maps_to_the_highest_basic_rate_at_or_below_it() {
      // 802.11 7.1.3.1.2: a control frame is sent at the highest rate in the
      // BSSBasicRateSet that does not exceed the frame it responds to, so
      // every station that could hear the data can hear the response.
      //
      // These seven expectations are also exactly what the old positional
      // code produced for this table. That is the point: the rewrite has to
      // move no numbers, and the golden master only proves that for the
      // scenarios that exist - this proves it rate by rate.
      List<JE802PhyMode> table = ofdmTable();

      assertEquals(6, basicRateFor(table, 6));
      assertEquals(6, basicRateFor(table, 9));
      assertEquals(12, basicRateFor(table, 12));
      assertEquals(12, basicRateFor(table, 18));
      assertEquals(24, basicRateFor(table, 24));
      assertEquals(24, basicRateFor(table, 36));
      assertEquals(24, basicRateFor(table, 48));
      assertEquals(24, basicRateFor(table, 54));
    }

    @Test
    void a_basic_rate_maps_to_itself() {
      // "At or below", not "strictly below" - a 24Mb/s data frame is
      // protected at 24Mb/s, not 12. Off-by-one here would slow every
      // control frame in a scenario down by one step and inflate every NAV.
      List<JE802PhyMode> table = ofdmTable();

      assertEquals(6, basicRateFor(table, 6));
      assertEquals(12, basicRateFor(table, 12));
      assertEquals(24, basicRateFor(table, 24));
    }
  }

  @Nested
  @DisplayName("What the positional version got wrong")
  class NoLongerPositional {

    @Test
    void reordering_the_table_does_not_change_the_answer() {
      // The regression this rewrite exists to prevent. Declaration order is
      // not part of the protocol, and the DTD does not constrain it, but the
      // old code read index 4 - so reversing the table silently sent every
      // control frame at the wrong rate, with entirely plausible output.
      List<JE802PhyMode> forwards = ofdmTable();
      List<JE802PhyMode> backwards = ofdmTable();
      Collections.reverse(backwards);

      for (int rate : new int[] {6, 9, 12, 18, 24, 36, 48, 54}) {
        assertEquals(basicRateFor(forwards, rate), basicRateFor(backwards, rate),
            "rate " + rate + " must not depend on where the mode sits in the XML");
      }
    }

    @Test
    void marking_a_different_set_basic_changes_the_answer() {
      // The other half: under the positional version the basic attribute was
      // inert, so this test would have failed - proving the flag is now
      // actually read rather than merely stored. A scenario that declares
      // only 6Mb/s basic gets 6Mb/s control frames throughout.
      List<JE802PhyMode> onlySixBasic = new ArrayList<>(Arrays.asList(
          mode(6, 1, true), mode(9, 2, false), mode(12, 3, false), mode(18, 4, false),
          mode(24, 5, false), mode(36, 6, false), mode(48, 7, false), mode(54, 8, false)));

      assertEquals(6, basicRateFor(onlySixBasic, 54));
      assertEquals(6, basicRateFor(onlySixBasic, 24));
      assertEquals(6, basicRateFor(onlySixBasic, 6));
    }

    @Test
    void a_shorter_table_is_handled_rather_than_indexed_out_of_bounds() {
      // The old code reached index 4 unconditionally once the mode id was
      // >= 5. A table with four entries and a high mode id would have thrown
      // IndexOutOfBounds from inside frame-airtime computation.
      List<JE802PhyMode> small = new ArrayList<>(Arrays.asList(
          mode(6, 1, true), mode(12, 3, true), mode(54, 8, false)));

      assertEquals(12, basicRateFor(small, 54));
      assertEquals(6, basicRateFor(small, 6));
    }
  }

  @Nested
  @DisplayName("Degenerate tables")
  class Degenerate {

    @Test
    void a_data_rate_below_every_basic_rate_falls_back_to_the_slowest_basic_one() {
      // Nonsensical as a basic-rate set, but a scenario can declare it. The
      // slowest basic rate is the closest thing to "everyone hears this",
      // and it is what the old code's else branch happened to return.
      List<JE802PhyMode> fastBasicOnly = new ArrayList<>(Arrays.asList(
          mode(6, 1, false), mode(24, 5, true), mode(54, 8, true)));

      assertEquals(24, basicRateFor(fastBasicOnly, 6));
    }

    @Test
    void a_table_with_no_basic_rate_returns_the_data_rate_itself() {
      // Total function rather than a null: this configuration is rejected
      // when the table is installed (JE802_11Phy.phyModeTableProblem), so
      // reaching here means that check was bypassed - and returning the
      // data rate keeps the simulation running rather than throwing from
      // inside airtime computation.
      List<JE802PhyMode> noneBasic = new ArrayList<>(Arrays.asList(
          mode(6, 1, false), mode(54, 8, false)));
      JE802PhyMode data = noneBasic.get(1);

      assertSame(data, JE802Phy.basicModeFor(noneBasic, data));
    }
  }
}
