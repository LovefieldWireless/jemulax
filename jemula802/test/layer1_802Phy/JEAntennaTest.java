package layer1_802Phy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import util.Vector3d;

/**
 * Characterization tests for {@link JEAntenna}'s gain model.
 *
 * <p>The antenna is a two-level step model: full {@code gain_dBi} inside the
 * aperture cone, a single reduced {@code gainLow_dBi} everywhere outside it.
 * The off-beam level isn't configured - it's derived in the constructor so
 * that boosting gain in one direction costs gain in the others, which is the
 * physically meaningful part of the class and the part most worth pinning
 * down before anyone touches it.
 */
class JEAntennaTest {

  private static final double EPS = 1e-6;

  /** Straight up the z axis, the direction used by most fixtures below. */
  private static JEAntenna antennaPointingUp(double gainDbi, double apertureDegrees) {
    return new JEAntenna(0, 0, 1, gainDbi, apertureDegrees);
  }

  @Nested
  @DisplayName("Gain bookkeeping")
  class GainBookkeeping {

    @Test
    void dbi_to_linear_factor_conversion_matches_the_decibel_definition() {
      assertEquals(1.0, antennaPointingUp(0, 180).getGainAsFactor(), EPS);
      assertEquals(10.0, antennaPointingUp(10, 180).getGainAsFactor(), EPS);
      assertEquals(100.0, antennaPointingUp(20, 180).getGainAsFactor(), EPS);
      // 3dB is the classic "factor of two" checkpoint.
      assertEquals(2.0, antennaPointingUp(3.0103, 180).getGainAsFactor(), 1e-4);
    }

    @Test
    void an_isotropic_antenna_neither_gains_nor_loses_anywhere() {
      // 0dBi over a full 180-degree aperture is the degenerate "no
      // directionality at all" case: the off-beam level works out to exactly
      // 0dB, i.e. the same as on-beam.
      JEAntenna isotropic = antennaPointingUp(0, 180);

      assertEquals(0.0, isotropic.getGain_dBi(), EPS);
      assertEquals(1.0, isotropic.getGainLowAsFactor(), EPS);
    }

    @Test
    void concentrating_gain_into_a_narrow_beam_costs_gain_outside_it() {
      // The energy-conservation trade-off, stated as a property rather than
      // a magic number: same aperture, more on-beam gain => strictly less
      // off-beam gain.
      //
      // Both fixtures are deliberately kept inside the physically solvable
      // regime. At a 30-degree aperture the derived off-beam factor stays
      // positive only up to about 10.8dBi; past that the -100dB clamp takes
      // over and the property below stops being observable (see
      // over_focused_antennas_all_collapse_onto_the_same_floor).
      double wideBeamLoss = antennaPointingUp(6, 30).getGainLowAsFactor();
      double narrowBeamLoss = antennaPointingUp(10, 30).getGainLowAsFactor();

      assertTrue(narrowBeamLoss < wideBeamLoss,
          "higher on-beam gain should push the off-beam level further down");
    }

    @Test
    void over_focused_antennas_all_collapse_onto_the_same_floor() {
      // Consequence of the clamp, found by writing the test above with
      // badly-chosen parameters: once the requested beam is impossible, the
      // off-beam level is -100dB regardless of *how* impossible it is. Two
      // very differently configured antennas therefore become
      // indistinguishable off-beam. That is fine as a numerical guard, but
      // it means the -100dB value carries no information beyond "invalid",
      // which is worth knowing before treating it as a real gain figure.
      assertEquals(antennaPointingUp(20, 30).getGainLowAsFactor(),
          antennaPointingUp(40, 30).getGainLowAsFactor(), 1e-15);
    }

    @Test
    void off_beam_gain_matches_the_derived_formula() {
      // Exact values, independently computed from
      // (pi - highFactor*a*sin(a)) / (pi - a*sin(a)), so a change to the
      // formula shows up here rather than silently shifting every
      // interference calculation in the simulator.
      assertEquals(-7.403627, antennaPointingUp(10, 30).getGainLowAsFactor() > 0
          ? 10 * Math.log10(antennaPointingUp(10, 30).getGainLowAsFactor()) : -100, 1e-5);
      assertEquals(-23.244338, 10 * Math.log10(antennaPointingUp(3, 90).getGainLowAsFactor()), 1e-5);
    }

    @Test
    void an_impossibly_focused_antenna_clamps_to_the_minus_100dB_floor() {
      // When the requested beam would need to borrow more energy than the
      // sphere has, the derived factor goes non-positive and log10 would
      // produce NaN/-Infinity. The constructor floors it at -100dB instead;
      // that guard is load-bearing, so it gets a test.
      JEAntenna impossible = antennaPointingUp(20, 30);

      assertEquals(Math.pow(10, -10), impossible.getGainLowAsFactor(), 1e-12);
    }
  }

  @Nested
  @DisplayName("Directional response")
  class DirectionalResponse {

    @Test
    void a_path_inside_the_aperture_gets_the_full_gain() {
      // Antenna at the north pole pointing straight up; a path in that same
      // direction is dead centre of the beam.
      JEAntenna antenna = antennaPointingUp(10, 30);
      Vector3d straightUp = antenna.getDirectionForLatLon(90, 0, 0);

      assertEquals(10.0, antenna.getGainIndBForDirection(straightUp, 90, 0, 0), EPS);
    }

    @Test
    void a_path_outside_the_aperture_drops_to_the_low_gain() {
      JEAntenna antenna = antennaPointingUp(10, 30);
      Vector3d boresight = antenna.getDirectionForLatLon(90, 0, 0);
      // Rotate well past the 30-degree aperture edge.
      Vector3d wayOffBeam = boresight.rotate(120, 0);

      double gain = antenna.getGainIndBForDirection(wayOffBeam, 90, 0, 0);

      assertEquals(-7.403627, gain, 1e-5);
      assertTrue(gain < antenna.getGain_dBi(), "off-beam must be weaker than on-beam");
    }

    @Test
    void the_aperture_edge_is_inclusive() {
      // angle <= apertureAngle, so a path exactly on the cone edge still
      // counts as inside. Pinned because "<=" vs "<" here is a silent
      // one-character behavior change.
      JEAntenna antenna = antennaPointingUp(10, 30);
      Vector3d boresight = antenna.getDirectionForLatLon(90, 0, 0);
      Vector3d exactlyOnEdge = boresight.rotate(30, 0);

      assertEquals(10.0, antenna.getGainIndBForDirection(exactlyOnEdge, 90, 0, 0), 1e-9);
    }

    @Test
    void an_180_degree_aperture_gives_full_gain_in_every_direction() {
      JEAntenna omni = antennaPointingUp(5, 180);
      Vector3d boresight = omni.getDirectionForLatLon(90, 0, 0);

      for (int rotation = 0; rotation <= 180; rotation += 45) {
        assertEquals(5.0, omni.getGainIndBForDirection(boresight.rotate(rotation, 0), 90, 0, 0), EPS,
            "rotation " + rotation + " degrees should still be inside a 180-degree aperture");
      }
    }

    @Test
    void isDirectional_is_true_only_below_a_180_degree_aperture() {
      assertTrue(antennaPointingUp(10, 30).isDirectional());
      assertTrue(antennaPointingUp(10, 179).isDirectional());
      assertFalse(antennaPointingUp(10, 180).isDirectional());
      assertFalse(antennaPointingUp(10, 360).isDirectional());
    }

    @Test
    void the_lat_lon_rotation_chain_actually_rotates() {
      // Every other test in this file uses lat=90 with a (0,0,1) antenna,
      // where all three rotations happen to be no-ops - so `return
      // direction;` would pass them all. These two cases are chosen to be
      // rotation-sensitive, with independently computed expected values, so
      // that swapping the rotation axes, dropping the sign in -(lat - 90),
      // or deleting any link of the chain is caught.
      Vector3d alongX = new JEAntenna(1, 0, 0, 10, 30).getDirectionForLatLon(0, 90, 0);
      assertEquals(-1.0, alongX.getX(), EPS);
      assertEquals(0.0, alongX.getY(), EPS);
      assertEquals(0.0, alongX.getZ(), EPS);

      Vector3d alongZ = new JEAntenna(0, 0, 1, 10, 30).getDirectionForLatLon(0, 90, 0);
      assertEquals(0.0, alongZ.getX(), EPS);
      assertEquals(1.0, alongZ.getY(), EPS);
      assertEquals(0.0, alongZ.getZ(), EPS);
    }

    @Test
    void the_rotation_chain_preserves_length() {
      // Rotations are rigid: a unit antenna direction must stay unit
      // whatever the station's position. A scaling bug in the chain would
      // silently distort every directional gain calculation.
      Vector3d rotated = new JEAntenna(1, 2, 3, 10, 30).getDirectionForLatLon(37, -122, 0);

      assertEquals(1.0, rotated.getLength(), EPS);
    }

    @Test
    void heading_is_deliberately_ignored() {
      // getDirectionForLatLon() overwrites its heading argument with 0 on the
      // first line ("removing the effect of mobility by ignoring heading").
      // That looks like a bug at a glance, so it is pinned as intentional
      // here - if it is ever meant to change, this test is the place that
      // says so out loud.
      JEAntenna antenna = antennaPointingUp(10, 30);
      Vector3d noHeading = antenna.getDirectionForLatLon(47, 8, 0);
      Vector3d bigHeading = antenna.getDirectionForLatLon(47, 8, 123);

      assertEquals(noHeading.getX(), bigHeading.getX(), EPS);
      assertEquals(noHeading.getY(), bigHeading.getY(), EPS);
      assertEquals(noHeading.getZ(), bigHeading.getZ(), EPS);
    }
  }

  @Nested
  @DisplayName("Direction vector invariants")
  class DirectionInvariants {

    @Test
    void the_constructor_normalizes_the_direction() {
      JEAntenna antenna = new JEAntenna(0, 0, 7, 10, 30);

      assertEquals(1.0, antenna.getDirection().getLength(), EPS);
    }

    @Test
    void setDirection_does_not_renormalize() {
      // A real inconsistency, characterized rather than quietly "fixed":
      // the constructor guarantees a unit direction vector but setDirection
      // does not, so getDirection() can hand back a non-unit vector.
      // It happens not to corrupt gain calculations today only because
      // Vector3d.getAngleTo() normalizes both operands itself. Anything that
      // uses getDirection() for arithmetic other than an angle would be
      // affected, so the gap is worth knowing about.
      JEAntenna antenna = new JEAntenna(0, 0, 1, 10, 30);
      antenna.setDirection(0, 0, 5);

      assertEquals(5.0, antenna.getDirection().getLength(), EPS);
    }

    @Test
    void gain_lookup_is_unaffected_by_a_non_unit_direction() {
      // The saving grace for the gap above - asserted so that if
      // Vector3d.getAngleTo() ever stops normalizing internally, the
      // resulting breakage surfaces here with an explanation attached
      // instead of as a mysterious shift in interference results.
      JEAntenna unit = new JEAntenna(0, 0, 1, 10, 30);
      JEAntenna scaled = new JEAntenna(0, 0, 1, 10, 30);
      scaled.setDirection(0, 0, 9);

      Vector3d path = unit.getDirectionForLatLon(90, 0, 0);

      assertEquals(unit.getGainIndBForDirection(path, 90, 0, 0),
          scaled.getGainIndBForDirection(path, 90, 0, 0), EPS);
    }
  }
}
