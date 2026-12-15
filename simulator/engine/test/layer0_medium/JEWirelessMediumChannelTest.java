package layer0_medium;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.List;
import java.util.Random;

import javax.xml.parsers.DocumentBuilderFactory;

import kernel.JEEventScheduler;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;

/**
 * Which channels the medium decides can interfere with each other.
 *
 * <p>This is the one instrument that can see the fix it guards. The scale
 * that {@link JEWirelessMedium#crossChannelInterferenceFactor} is called
 * with used to be {@code CoverageRange_m} - a distance in metres - compared
 * against channel numbers, so with the 50m every scenario sets, channels 1
 * and 11 came out 80% interfering. The right quantity was in the scenario
 * schema the whole time: {@code orthogonalChannelDistance} is
 * {@code #REQUIRED} by the DTD, every scenario sets it to 1, and no code read
 * it.
 *
 * <p>The golden master sees this only in one scenario, and only by accident
 * of what that scenario does. Every scenario sets
 * {@code channelSwitchingEnabled="false"} and puts every station on channel
 * 6, which reads like "no transmission ever happens on another channel" and
 * is not: the hybrid channel manager broadcasts route discovery across every
 * declared channel, so {@code HelloWorld_FourStations_routing} genuinely has
 * traffic on channels 1 and 11. That one scenario moved; the other nineteen
 * cannot see the change at all.
 *
 * <p>The formula test next door cannot see it either, for a different
 * reason: it exercises the arithmetic, and what changed is which number the
 * caller feeds it. So these tests are what stands between the fix and a
 * silent revert - building a medium from XML and asking it what it thinks
 * interferes is the only instrument that covers a caller-side change.
 */
@DisplayName("Interfering-channel table")
class JEWirelessMediumChannelTest {

  @Test
  void flightTimeRoundsEachPathToTheNearestSchedulerMicrosecond() {
    assertEquals(0L, JEWirelessMedium.propagationDelay(100).getTime());
    assertEquals(1L, JEWirelessMedium.propagationDelay(150).getTime());
    assertEquals(1835L, JEWirelessMedium.propagationDelay(550000).getTime());
    assertEquals(1000000L, JEWirelessMedium.propagationDelay(299792458).getTime());
  }

  /** The three-channel layout every scenario in this tree declares. */
  private static JEWirelessMedium mediumWith(String orthogonalChannelDistance) {
    String xml = "<JEWirelessChannels AttenuationCoeff=\"2\""
        + " orthogonalChannelDistance=\"" + orthogonalChannelDistance + "\""
        + " CoverageRange_m=\"50\">"
        + "<aChannel aChannelNumber=\"1\" dot11FreqBandWidth_MHz=\"20\""
        + " dot11CenterFreq_MHz=\"2412\"/>"
        + "<aChannel aChannelNumber=\"6\" dot11FreqBandWidth_MHz=\"20\""
        + " dot11CenterFreq_MHz=\"2437\"/>"
        + "<aChannel aChannelNumber=\"11\" dot11FreqBandWidth_MHz=\"20\""
        + " dot11CenterFreq_MHz=\"2462\"/>"
        + "</JEWirelessChannels>";
    try {
      Node node = DocumentBuilderFactory.newInstance().newDocumentBuilder()
          .parse(new InputSource(new StringReader(xml))).getDocumentElement();
      return new JEWirelessMedium(new JEEventScheduler(), new Random(1), node);
    } catch (Exception e) {
      throw new IllegalStateException("test fixture failed to build", e);
    }
  }

  private static List<Integer> interferingWith(JEWirelessMedium medium, int channel) {
    return medium.getChannels().get(channel).getInterferingChannels();
  }

  @Test
  void the_value_every_scenario_declares_leaves_no_channel_interfering_with_another() {
    // orthogonalChannelDistance="1" in all 20 scenario files: distinct
    // channels are orthogonal, which is the standard simplification and what
    // anyone reading the scenario would assume was happening.
    JEWirelessMedium medium = mediumWith("1");

    assertTrue(interferingWith(medium, 1).isEmpty(), "channel 1: " + interferingWith(medium, 1));
    assertTrue(interferingWith(medium, 6).isEmpty(), "channel 6: " + interferingWith(medium, 6));
    assertTrue(interferingWith(medium, 11).isEmpty(), "channel 11: " + interferingWith(medium, 11));
  }

  @Test
  void a_wide_orthogonal_distance_makes_neighbours_interfere_again() {
    // Proves the table is actually built from this attribute rather than
    // being empty for some unrelated reason - and that the feature the
    // parameter exists for still works. At a separation scale of 6, channel
    // 6 overlaps both its neighbours (|6-1| = |11-6| = 5 < 6) while 1 and 11
    // are ten apart and stay independent.
    JEWirelessMedium medium = mediumWith("6");

    assertEquals(List.of(1, 11), interferingWith(medium, 6).stream().sorted().toList());
    assertEquals(List.of(6), interferingWith(medium, 1));
    assertEquals(List.of(6), interferingWith(medium, 11));
  }

  @Test
  void the_answer_does_not_depend_on_reading_the_attribute_s_intent() {
    // Worth pinning because the fix rests on an interpretation. Does
    // orthogonalChannelDistance mean "any channel this far apart or more is
    // orthogonal" (1, as every scenario declares) or the real 802.11
    // adjacent-channel overlap width (5, since 1/6/11 is the non-overlapping
    // 2.4GHz set)? For the channel set every scenario actually declares the
    // two readings agree exactly - the channels are five apart - so the
    // correction does not depend on settling it. Only the old metres scale
    // disagreed, and it disagreed by 90%.
    for (int channel : new int[] {1, 6, 11}) {
      assertEquals(interferingWith(mediumWith("1"), channel),
          interferingWith(mediumWith("5"), channel),
          "channel " + channel + " must not depend on 1-vs-5 for this channel set");
    }
  }

  @Test
  void the_old_metres_scale_would_have_made_all_three_channels_interfere() {
    // The defect, reproduced through the real construction path: feeding the
    // coverage range in as the separation scale is what the caller used to
    // do, and it made every channel in the scenario interfere with every
    // other one - ten channels apart treated as near-identical.
    JEWirelessMedium medium = mediumWith("50");

    assertEquals(List.of(1, 11), interferingWith(medium, 6).stream().sorted().toList());
    assertEquals(List.of(6, 11), interferingWith(medium, 1).stream().sorted().toList());
  }
}
