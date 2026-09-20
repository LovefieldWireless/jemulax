package gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests for {@link JE802GuiTimePanel}'s static palette helpers.
 *
 * <p>Notable as the project's <em>first</em> automated coverage of any GUI
 * code. The golden-master harness forces {@code showGui=false} on every
 * scenario, so it cannot execute a single line of the {@code gui} package -
 * which is precisely why the bugs found in this area (a channel palette that
 * collapsed real channel numbers into one narrow hue wedge; label text
 * colored against the wrong background) were only ever caught by eye.
 * These helpers are {@code static} and depend on nothing, so they are
 * testable without a display or a JPanel.
 */
class JE802GuiPaletteTest {

  /** The 2.4GHz non-overlapping channels; the values real scenarios actually use. */
  private static final int[] REAL_WORLD_CHANNELS = {1, 6, 11};

  private static double hueOf(Color c) {
    return Color.RGBtoHSB(c.getRed(), c.getGreen(), c.getBlue(), null)[0];
  }

  /** Smallest separation between two hues on the circle, accounting for wraparound. */
  private static double hueDistance(double a, double b) {
    double raw = Math.abs(a - b);
    return Math.min(raw, 1.0 - raw);
  }

  /** WCAG relative luminance, used by {@link #contrastRatio}. */
  private static double relativeLuminance(Color c) {
    double[] channels = {c.getRed() / 255.0, c.getGreen() / 255.0, c.getBlue() / 255.0};
    for (int i = 0; i < channels.length; i++) {
      channels[i] = channels[i] <= 0.03928
          ? channels[i] / 12.92
          : Math.pow((channels[i] + 0.055) / 1.055, 2.4);
    }
    return 0.2126 * channels[0] + 0.7152 * channels[1] + 0.0722 * channels[2];
  }

  /**
   * WCAG contrast ratio between two colours, from 1 (identical) to 21
   * (black on white).
   *
   * <p>This was written as an <em>independent</em> oracle, when the
   * production code still used a plain weighted-luminance threshold. It no
   * longer is: fixing the saturated-blue defect moved
   * {@code contrastingTextColor} onto this same gamma-corrected WCAG ratio,
   * so the helper below is now a reimplementation of the code it checks.
   *
   * <p>The property test that uses it is therefore a restatement of the
   * specification rather than a genuine cross-check - still worth keeping
   * (it fails if the comparison is inverted), but the real independent
   * coverage lives in the hardcoded expectations further down, which name
   * concrete colours and concrete answers.
   */
  private static double contrastRatio(Color a, Color b) {
    double lighter = Math.max(relativeLuminance(a), relativeLuminance(b));
    double darker = Math.min(relativeLuminance(a), relativeLuminance(b));
    return (lighter + 0.05) / (darker + 0.05);
  }

  /**
   * Asserts every pair in {@code channels} is far enough apart on the hue
   * circle to be told apart at a glance. 0.1 (36 degrees) is the bar: the
   * scheme this replaced sat at 0.090 for the 2.4GHz plan and was reported
   * as indistinguishable in practice.
   */
  private static void assertChannelsAreVisuallyDistinct(int[] channels) {
    for (int i = 0; i < channels.length; i++) {
      for (int j = i + 1; j < channels.length; j++) {
        Color first = JE802GuiTimePanel.channel2color(channels[i]);
        Color second = JE802GuiTimePanel.channel2color(channels[j]);
        double separation = hueDistance(hueOf(first), hueOf(second));
        assertTrue(separation > 0.1,
            "channels " + channels[i] + " and " + channels[j] + " are only "
                + String.format("%.3f", separation) + " apart on the hue circle ("
                + String.format("%.0f", separation * 360) + " degrees)");
      }
    }
  }

  @Nested
  @DisplayName("channel2color")
  class ChannelColor {

    @Test
    void is_deterministic_and_wraps_at_the_palette_size() {
      // Determinism alone is true of any pure function (including a stub
      // returning one constant), so this also pins the wrap period: the
      // palette has 9 entries, so channels 9 apart share a color and
      // channels less than 9 apart must not.
      assertEquals(JE802GuiTimePanel.channel2color(6), JE802GuiTimePanel.channel2color(6));
      assertEquals(JE802GuiTimePanel.channel2color(6), JE802GuiTimePanel.channel2color(15));
      assertNotEquals(JE802GuiTimePanel.channel2color(6), JE802GuiTimePanel.channel2color(14));
    }

    @Test
    void gives_the_24ghz_non_overlapping_channels_clearly_distinct_hues() {
      // This is the assertion that caught a real defect. Two successive
      // generated-hue schemes both failed it: a linear channel/max spread,
      // and then golden-ratio stepping - the latter spreads *consecutive*
      // integers optimally, but 2.4GHz channels step by 5 and
      // frac(5 x 0.618034) = 0.090, leaving 1/6/11 just 32 degrees apart.
      assertChannelsAreVisuallyDistinct(REAL_WORLD_CHANNELS);
    }

    @Test
    void gives_the_5ghz_channel_plans_clearly_distinct_hues() {
      // 5GHz steps by 4 rather than 5, so it exercises a different
      // divisibility relationship against the palette size than the 2.4GHz
      // plan does - a palette length that happened to work for one and not
      // the other would be an easy thing to ship blind.
      assertChannelsAreVisuallyDistinct(new int[] {36, 40, 44, 48});
      assertChannelsAreVisuallyDistinct(new int[] {149, 153, 157, 161, 165});
    }

    @Test
    void gives_a_run_of_consecutive_channels_distinct_colors() {
      Set<Color> distinct = new HashSet<>();
      for (int channel = 1; channel <= 9; channel++) {
        distinct.add(JE802GuiTimePanel.channel2color(channel));
      }
      assertEquals(9, distinct.size(), "nine consecutive channels should get nine distinct colors");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 6, 11, 14, 36, 165, 1000, -1, -7})
    void produces_a_calm_usable_color_for_any_channel_number(int channel) {
      Color c = JE802GuiTimePanel.channel2color(channel);
      float[] hsb = Color.RGBtoHSB(c.getRed(), c.getGreen(), c.getBlue(), null);

      // The aesthetic requirement, stated as a range rather than an exact
      // value: fully saturated colors were reported as visually "extreme",
      // and very dark or very pale ones would not read as frame fills.
      assertTrue(hsb[1] <= 0.65f, "channel " + channel + " is too saturated: " + hsb[1]);
      assertTrue(hsb[2] >= 0.6f, "channel " + channel + " is too dark: " + hsb[2]);
    }

    @Test
    void handles_negative_channel_numbers_without_throwing() {
      // floorMod rather than %: a plain remainder would produce a negative
      // array index and an ArrayIndexOutOfBoundsException mid-repaint.
      assertEquals(JE802GuiTimePanel.channel2color(2), JE802GuiTimePanel.channel2color(-7));
    }
  }

  @Nested
  @DisplayName("contrastingTextColor")
  class ContrastingText {

    @Test
    void picks_dark_text_on_light_backgrounds() {
      assertEquals(Color.black, JE802GuiTimePanel.contrastingTextColor(Color.white));
      assertEquals(Color.black, JE802GuiTimePanel.contrastingTextColor(new Color(255, 255, 200)));
    }

    @Test
    void picks_light_text_on_dark_backgrounds() {
      assertEquals(Color.white, JE802GuiTimePanel.contrastingTextColor(Color.black));
      assertEquals(Color.white, JE802GuiTimePanel.contrastingTextColor(new Color(24, 26, 34)));
    }

    @Test
    void reads_correctly_on_every_channel_color() {
      // The actual bug this encodes: label text used to be colored from the
      // canvas theme (white in dark mode), while the block underneath it is
      // colored by channel and is light regardless of theme - so white text
      // sat on a light yellow block.
      //
      // Asserting "the luminance gap exceeds 90" would be worthless here:
      // the method returns pure black or pure white, so the gap is either
      // L or 255-L and can never drop below 105 for ANY input. It would
      // pass with the threshold set anywhere in [90,165].
      //
      // A "which side of the midpoint" oracle is wrong too - it fails on the
      // indigo entry (luminance ~141), where white is genuinely the better
      // choice even though the block sits above the 127.5 midpoint.
      //
      // The real property is simply: of the two colours the method can
      // return, it returned the one that actually contrasts more. That is
      // the definition of its job, holds for every possible input, and is
      // independent of wherever the internal threshold happens to sit -
      // while still failing if the comparison is inverted or the threshold
      // is moved somewhere indefensible.
      for (int channel = 0; channel <= 20; channel++) {
        Color block = JE802GuiTimePanel.channel2color(channel);
        Color chosen = JE802GuiTimePanel.contrastingTextColor(block);
        Color rejected = chosen.equals(Color.black) ? Color.white : Color.black;

        assertTrue(contrastRatio(chosen, block) >= contrastRatio(rejected, block),
            "channel " + channel + ": picked " + (chosen.equals(Color.black) ? "black" : "white")
                + " (ratio " + String.format("%.2f", contrastRatio(chosen, block))
                + ") over the better " + (rejected.equals(Color.black) ? "black" : "white")
                + " (ratio " + String.format("%.2f", contrastRatio(rejected, block)) + ")");
      }
    }

    @Test
    void saturated_blue_gets_dark_text() {
      // Regression test for a real readability defect, kept as a hardcoded
      // expectation so it stays independent of the production code's own
      // reasoning (the property test above necessarily mirrors the spec).
      //
      // The palette's indigo entry was rendered with WHITE text by the old
      // "0.299R + 0.587G + 0.114B > 150" rule, which scores it 140.6. That
      // plain average ignores gamma and under-rates blue, and black in fact
      // contrasts nearly twice as well here: 6.24:1 against 3.37:1.
      assertEquals(Color.black, JE802GuiTimePanel.contrastingTextColor(new Color(128, 134, 208)));
    }

    @Test
    void switches_somewhere_in_the_mid_greys() {
      // Grey has no hue for gamma to interact with, so the crossover lands
      // where intuition expects. Asserted as a range rather than an exact
      // cutoff: pinning the precise switching pixel would be pinning an
      // implementation detail, and the previous version of this test did
      // exactly that (it hardcoded the old 150 constant, so it passed even
      // while the indigo case above was rendering wrong).
      assertEquals(Color.white, JE802GuiTimePanel.contrastingTextColor(new Color(100, 100, 100)));
      assertEquals(Color.black, JE802GuiTimePanel.contrastingTextColor(new Color(200, 200, 200)));
    }
  }

}
