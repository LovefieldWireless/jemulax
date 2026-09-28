package layer0_medium;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Tests for the two pieces of pure physics in {@link JEWirelessMedium}.
 *
 * <p>Both formulas were previously unreachable from a test: one was inlined
 * in the constructor's memo-table loop, the other inside a method needing two
 * fully-constructed {@link layer1_802Phy.JE802Phy} objects with mobility and
 * antennas. They were extracted as static helpers (expression unchanged) so
 * the arithmetic that determines every station's effective range in every
 * scenario finally has direct coverage.
 */
class JEWirelessMediumFormulaTest {

  private static final double EPS = 1e-9;

  @Nested
  @DisplayName("crossChannelInterferenceFactor")
  class CrossChannelInterference {

    private static final double RANGE = 100.0;

    @Test
    void a_channel_fully_interferes_with_itself() {
      assertEquals(1.0, JEWirelessMedium.crossChannelInterferenceFactor(6, 6, RANGE), EPS);
    }

    @Test
    void interference_falls_off_linearly_with_channel_separation() {
      assertEquals(0.99, JEWirelessMedium.crossChannelInterferenceFactor(6, 7, RANGE), EPS);
      assertEquals(0.95, JEWirelessMedium.crossChannelInterferenceFactor(6, 11, RANGE), EPS);
      assertEquals(0.90, JEWirelessMedium.crossChannelInterferenceFactor(1, 11, RANGE), EPS);
    }

    @Test
    void is_symmetric() {
      // The table is built as a full NxN map, so an asymmetry would be
      // silently representable; the formula must not allow one.
      assertEquals(JEWirelessMedium.crossChannelInterferenceFactor(1, 11, RANGE),
          JEWirelessMedium.crossChannelInterferenceFactor(11, 1, RANGE), EPS);
    }

    @Test
    void clamps_at_zero_once_separation_exceeds_the_range() {
      // Math.max(0, ...) guard: without it the factor would go negative and
      // start *subtracting* interference power.
      assertEquals(0.0, JEWirelessMedium.crossChannelInterferenceFactor(0, 100, RANGE), EPS);
      assertEquals(0.0, JEWirelessMedium.crossChannelInterferenceFactor(0, 500, RANGE), EPS);
    }

    @Test
    void falls_off_by_exactly_one_range_unit_per_channel_of_separation() {
      // Stronger than a bounds check (which the formula satisfies by
      // construction and so could never fail): this pins the actual slope,
      // so dropping the Math.abs, swapping the operands, or changing the
      // divisor would be caught.
      double adjacent = JEWirelessMedium.crossChannelInterferenceFactor(10, 11, RANGE);
      double twoApart = JEWirelessMedium.crossChannelInterferenceFactor(10, 12, RANGE);

      assertEquals(1.0 / RANGE, adjacent - twoApart, EPS);
      assertEquals(0.99, adjacent, EPS);
    }

    @Test
    void the_scale_every_scenario_declares_makes_distinct_channels_orthogonal() {
      // This test replaces one that pinned the old behaviour and predicted
      // its own death: the scale used to be theCoverageRange_m, a distance
      // in *metres*, compared against channel numbers. The right quantity
      // was in the scenario schema all along -
      // <JEWirelessChannels orthogonalChannelDistance="1"> is #REQUIRED by
      // the DTD, so every scenario declares it - and nothing read it.
      //
      // At the declared value of 1, any two distinct channels are fully
      // orthogonal. That is the standard simplification, and what someone
      // reading the scenario file would assume is happening.
      double sameChannel = JEWirelessMedium.crossChannelInterferenceFactor(6, 6, 1.0);
      double adjacent = JEWirelessMedium.crossChannelInterferenceFactor(6, 7, 1.0);
      double farApart = JEWirelessMedium.crossChannelInterferenceFactor(1, 11, 1.0);

      assertEquals(1.0, sameChannel, EPS);
      assertEquals(0.0, adjacent, EPS);
      assertEquals(0.0, farApart, EPS);
    }

    @Test
    void the_old_metres_scale_would_have_made_channels_1_and_11_almost_identical() {
      // The size of what was wrong, kept as a number rather than a claim.
      // Fourteen of the twenty scenarios set CoverageRange_m="50"; under the
      // old code that made channels ten apart 80% interfering. Nothing
      // depended on it - no scenario puts two stations on different channels
      // - which is exactly why it went unnoticed.
      assertEquals(0.80, JEWirelessMedium.crossChannelInterferenceFactor(1, 11, 50.0), EPS);
      assertEquals(0.0, JEWirelessMedium.crossChannelInterferenceFactor(1, 11, 1.0), EPS);
    }

    @Test
    void a_larger_orthogonal_distance_still_gives_a_linear_roll_off() {
      // The feature the parameter exists for: a scenario modelling
      // partially-overlapping channels sets a distance greater than 1 and
      // gets a graded fall-off rather than a cliff.
      assertEquals(1.0, JEWirelessMedium.crossChannelInterferenceFactor(6, 6, 5.0), EPS);
      assertEquals(0.8, JEWirelessMedium.crossChannelInterferenceFactor(6, 7, 5.0), EPS);
      assertEquals(0.2, JEWirelessMedium.crossChannelInterferenceFactor(6, 10, 5.0), EPS);
      assertEquals(0.0, JEWirelessMedium.crossChannelInterferenceFactor(6, 11, 5.0), EPS);
    }
  }

  @Nested
  @DisplayName("freeSpacePathLoss_dB")
  class PathLoss {

    /** 2.4GHz channel 6 centre frequency, the one most scenarios use. */
    private static final double FREQ_MHZ = 2437.0;

    @Test
    void is_negative_and_grows_more_negative_with_distance() {
      // It is an attenuation expressed as a (negative) gain, so "more loss"
      // means a smaller number.
      double at10m = JEWirelessMedium.freeSpacePathLoss_dB(10, FREQ_MHZ, 1.0);
      double at100m = JEWirelessMedium.freeSpacePathLoss_dB(100, FREQ_MHZ, 1.0);

      assertTrue(at10m < 0, "path loss should be negative, was " + at10m);
      assertTrue(at100m < at10m, "further away must attenuate more");
    }

    @Test
    void the_coefficient_every_scenario_uses_reproduces_the_free_space_law() {
      // Every scenario in this repo sets AttenuationCoeff="2" (checked: 20
      // occurrences, no other value). That is not arbitrary - because the
      // implementation uses 10*log10 rather than the textbook 20*log10, a
      // coefficient of exactly 2 reproduces the real free-space law of
      // 20dB per decade of distance. In other words the "coefficient" is
      // the path-loss exponent, and 2 means true free space.
      double at10m = JEWirelessMedium.freeSpacePathLoss_dB(10, FREQ_MHZ, 2.0);
      double at100m = JEWirelessMedium.freeSpacePathLoss_dB(100, FREQ_MHZ, 2.0);
      double at1000m = JEWirelessMedium.freeSpacePathLoss_dB(1000, FREQ_MHZ, 2.0);

      assertEquals(-20.0, at100m - at10m, 1e-9);
      assertEquals(-20.0, at1000m - at100m, 1e-9);
    }

    @Test
    void a_unit_coefficient_gives_only_half_the_free_space_slope() {
      // The flip side of the above, pinned so nobody "simplifies" the
      // coefficient away assuming 1.0 is the neutral value. It is not:
      // 1.0 models an implausibly transparent medium at 10dB/decade.
      double at10m = JEWirelessMedium.freeSpacePathLoss_dB(10, FREQ_MHZ, 1.0);
      double at100m = JEWirelessMedium.freeSpacePathLoss_dB(100, FREQ_MHZ, 1.0);

      assertEquals(-10.0, at100m - at10m, 1e-9);
    }

    @Test
    void the_attenuation_coefficient_scales_the_whole_loss() {
      // This is the knob scenarios actually tune to set transmission range,
      // so its linearity matters.
      double base = JEWirelessMedium.freeSpacePathLoss_dB(100, FREQ_MHZ, 1.0);

      assertEquals(2 * base, JEWirelessMedium.freeSpacePathLoss_dB(100, FREQ_MHZ, 2.0), 1e-9);
      assertEquals(0.0, JEWirelessMedium.freeSpacePathLoss_dB(100, FREQ_MHZ, 0.0), EPS);
    }

    @Test
    void a_higher_frequency_attenuates_more_at_the_same_distance() {
      // 5GHz should carry worse than 2.4GHz over identical geometry - the
      // standard result, and a sanity check that the wavelength conversion
      // is the right way up.
      double at2400 = JEWirelessMedium.freeSpacePathLoss_dB(100, 2437, 1.0);
      double at5000 = JEWirelessMedium.freeSpacePathLoss_dB(100, 5180, 1.0);

      assertTrue(at5000 < at2400,
          "5GHz (" + at5000 + "dB) should attenuate more than 2.4GHz (" + at2400 + "dB)");
    }

    @Test
    void matches_an_independently_computed_reference_value() {
      // Pins the exact arithmetic, including the deliberately-rounded 3E8
      // speed of light. lambda = 3E8/2437E6 = 0.1231021...m, so
      // 10*log10(lambda/(4*pi*100)) = -40.0894...dB at unit coefficient,
      // and twice that at the coefficient scenarios actually use.
      assertEquals(-40.089441, JEWirelessMedium.freeSpacePathLoss_dB(100, FREQ_MHZ, 1.0), 1e-6);
      assertEquals(-80.178883, JEWirelessMedium.freeSpacePathLoss_dB(100, FREQ_MHZ, 2.0), 1e-6);
    }
  }

  @Nested
  @DisplayName("Reference path loss at one metre")
  class OneMetreReference {

    @Test
    @DisplayName("the one-metre reference is exactly Friis at one metre")
    void the_one_metre_formula_agrees_with_friis() {
      // These two used to differ by a factor of pi^2. The one-metre reference
      // was written `coeff * 10 * log10(lambda / 4 * Math.PI)`, which Java
      // evaluates as (lambda/4) * PI where Friis needs lambda / (4*PI) - a
      // 9.94dB discrepancy, in the direction that understates attenuation.
      //
      // Two tests used to pin that gap, saying in their comments that they
      // would fail loudly if anyone corrected the formula and that this was
      // the intended signal rather than a nuisance. They did exactly that,
      // and this is the corrected version.
      //
      // Asserted against the production method rather than a locally retyped
      // copy: an early version of the old test recomputed both sides itself
      // and so passed regardless of what the production code did.
      for (double coefficient : new double[] {1.0, 2.0, 3.0}) {
        assertEquals(JEWirelessMedium.freeSpacePathLoss_dB(1.0, 2437.0, coefficient),
            JEWirelessMedium.pathLossAt1m_dB(2437.0, coefficient), 1e-12,
            "one-metre reference disagrees with Friis at coefficient " + coefficient);
      }
    }

    @Test
    @DisplayName("a station one metre away is attenuated by the physically right amount")
    void the_one_metre_loss_is_no_longer_understated() {
      // The consequence in physical terms, at the attenuation coefficient
      // every scenario actually uses. The old expression gave -20.3dB where
      // Friis gives -40.2dB, so a station one metre away appeared about 20dB
      // louder than physics allows.
      assertEquals(-40.178883, JEWirelessMedium.pathLossAt1m_dB(2437.0, 2.0), 1e-6);

      double pi_squared_dB = 10 * Math.log10(Math.PI * Math.PI);
      double oldWrongValue = JEWirelessMedium.pathLossAt1m_dB(2437.0, 2.0) + pi_squared_dB;
      assertTrue(oldWrongValue > JEWirelessMedium.pathLossAt1m_dB(2437.0, 2.0),
          "sanity: the old value was the larger (less attenuating) of the two");
    }
  }
}
