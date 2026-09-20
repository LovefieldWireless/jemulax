package util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Characterization tests for {@link Vector3d}.
 *
 * <p>"Characterization" rather than "specification": these pin down what the
 * class actually does today, including a couple of behaviors that are
 * arguably surprising (see the {@code EdgeCases} group). That is deliberate -
 * GUIDE.md rule 1 requires every refactor to be provably behavior-preserving,
 * and you cannot prove that against untested code. If one of these
 * assertions ever needs to change, that change is a deliberate behavior
 * decision, which is exactly the point.
 */
class Vector3dTest {

  /** Generous enough for trig round-trips, tight enough to catch a real formula error. */
  private static final double EPS = 1e-9;

  private static void assertComponents(Vector3d v, double x, double y, double z) {
    assertEquals(x, v.getX(), EPS, "x");
    assertEquals(y, v.getY(), EPS, "y");
    assertEquals(z, v.getZ(), EPS, "z");
  }

  @Nested
  @DisplayName("Cartesian algebra")
  class CartesianAlgebra {

    @Test
    void add_sums_componentwise_without_mutating_either_operand() {
      Vector3d a = new Vector3d(1, 2, 3);
      Vector3d b = new Vector3d(10, 20, 30);

      assertComponents(a.add(b), 11, 22, 33);
      // The whole class is written in a value/immutable style (every
      // operation returns a fresh vector via copy()); if that ever regresses
      // into in-place mutation, callers sharing a vector break silently.
      assertComponents(a, 1, 2, 3);
      assertComponents(b, 10, 20, 30);
    }

    @Test
    void sub_subtracts_componentwise_without_mutating_either_operand() {
      Vector3d a = new Vector3d(1, 2, 3);
      Vector3d b = new Vector3d(10, 20, 30);

      assertComponents(a.sub(b), -9, -18, -27);
      assertComponents(a, 1, 2, 3);
      assertComponents(b, 10, 20, 30);
    }

    @Test
    void dot_matches_the_textbook_definition() {
      assertEquals(32.0, new Vector3d(1, 2, 3).dot(new Vector3d(4, 5, 6)), EPS);
      // Orthogonal axes have zero projection onto each other.
      assertEquals(0.0, new Vector3d(1, 0, 0).dot(new Vector3d(0, 1, 0)), EPS);
    }

    @Test
    void cross_follows_the_right_hand_rule_and_anticommutes() {
      Vector3d x = new Vector3d(1, 0, 0);
      Vector3d y = new Vector3d(0, 1, 0);

      assertComponents(x.cross(y), 0, 0, 1);
      assertComponents(y.cross(x), 0, 0, -1);
      // A vector crossed with itself collapses to zero - the degenerate case
      // that would silently produce NaN downstream if the formula were wrong.
      assertComponents(x.cross(x), 0, 0, 0);
    }

    @Test
    void scale_and_reflect_are_consistent_with_each_other() {
      Vector3d v = new Vector3d(1, -2, 3);

      assertComponents(v.scale(2), 2, -4, 6);
      assertComponents(v.reflect(), -1, 2, -3);
      // reflect() is scale(-1) by another name; if they ever disagree, one of
      // them has a sign error.
      assertComponents(v.reflect(), v.scale(-1).getX(), v.scale(-1).getY(), v.scale(-1).getZ());
    }

    @Test
    void getLength_and_getDistanceTo_agree() {
      assertEquals(5.0, new Vector3d(3, 4, 0).getLength(), EPS);
      assertEquals(5.0, new Vector3d(0, 0, 0).getDistanceTo(new Vector3d(3, 4, 0)), EPS);
      // Distance is symmetric even though the implementation computes it
      // one-directionally as other.sub(this).getLength().
      Vector3d a = new Vector3d(1, 2, 3);
      Vector3d b = new Vector3d(-4, 5, 6);
      assertEquals(a.getDistanceTo(b), b.getDistanceTo(a), EPS);
    }

    @Test
    void normalize_produces_a_unit_vector_in_the_same_direction() {
      Vector3d unit = new Vector3d(0, 3, 4).normalize();

      assertEquals(1.0, unit.getLength(), EPS);
      assertComponents(unit, 0, 0.6, 0.8);
    }

    @Test
    void getAngleTo_returns_radians_and_ignores_magnitude() {
      Vector3d x = new Vector3d(1, 0, 0);

      assertEquals(0.0, x.getAngleTo(new Vector3d(5, 0, 0)), EPS);
      assertEquals(Math.PI / 2, x.getAngleTo(new Vector3d(0, 7, 0)), EPS);
      assertEquals(Math.PI, x.getAngleTo(new Vector3d(-2, 0, 0)), EPS);
    }
  }

  @Nested
  @DisplayName("rotate(degrees, axis)")
  class Rotation {

    @Test
    void axis0_rotates_about_x() {
      assertComponents(new Vector3d(0, 1, 0).rotate(90, 0), 0, 0, 1);
    }

    @Test
    void axis1_rotates_about_y() {
      assertComponents(new Vector3d(1, 0, 0).rotate(90, 1), 0, 0, -1);
    }

    @Test
    void axis2_rotates_about_z() {
      assertComponents(new Vector3d(1, 0, 0).rotate(90, 2), 0, 1, 0);
    }

    @Test
    void four_quarter_turns_return_to_the_start_on_every_axis() {
      for (int axis = 0; axis <= 2; axis++) {
        Vector3d v = new Vector3d(1, 2, 3);
        Vector3d spun = v.rotate(90, axis).rotate(90, axis).rotate(90, axis).rotate(90, axis);
        assertComponents(spun, 1, 2, 3);
      }
    }

    @Test
    void rotation_preserves_length() {
      Vector3d v = new Vector3d(1, 2, 3);
      double before = v.getLength();
      assertEquals(before, v.rotate(37, 0).getLength(), EPS);
      assertEquals(before, v.rotate(37, 1).getLength(), EPS);
      assertEquals(before, v.rotate(37, 2).getLength(), EPS);
    }

    @Test
    void an_unknown_axis_is_a_silent_no_op_copy() {
      // Characterizing, not endorsing: rotate() has no validation, so a
      // caller passing a bad axis (or a future 4th axis constant) gets an
      // unrotated copy back rather than an error. Worth knowing before
      // anyone "cleans up" the default branch.
      Vector3d v = new Vector3d(1, 2, 3);
      Vector3d result = v.rotate(90, 99);

      assertComponents(result, 1, 2, 3);
      assertNotSame(v, result, "still a copy, not the same instance");
    }
  }

  @Nested
  @DisplayName("Geographic coordinates")
  class Geographic {

    @Test
    void setLatLong_then_read_back_round_trips() {
      Vector3d v = new Vector3d();
      v.setLatLong(47.3769, 8.5417); // Zurich

      assertEquals(47.3769, v.getLat(), 1e-9);
      assertEquals(8.5417, v.getLon(), 1e-9);
      // A point placed by setLatLong sits exactly on the reference sphere,
      // so its altitude above that sphere is zero.
      assertEquals(0.0, v.getAlt(), 1e-6);
    }

    @Test
    void the_equator_and_prime_meridian_land_on_the_x_axis() {
      Vector3d v = new Vector3d();
      v.setLatLong(0, 0);

      assertComponents(v, Vector3d.earthRadius, 0, 0);
    }

    @Test
    void the_north_pole_lands_on_the_z_axis() {
      Vector3d v = new Vector3d();
      v.setLatLong(90, 0);

      // All three components asserted: without the x/y checks the name
      // "lands on the z axis" would be claiming more than the test verifies.
      assertEquals(0.0, v.getX(), 1e-6);
      assertEquals(0.0, v.getY(), 1e-6);
      assertEquals(Vector3d.earthRadius, v.getZ(), 1e-6);
      assertEquals(90.0, v.getLat(), EPS);
    }

    @Test
    void setAlt_changes_altitude_while_holding_lat_lon_fixed() {
      Vector3d v = new Vector3d();
      v.setLatLong(47.3769, 8.5417);
      v.setAlt(1000);

      assertEquals(1000.0, v.getAlt(), 1e-6);
      assertEquals(47.3769, v.getLat(), 1e-9, "latitude must survive an altitude change");
      assertEquals(8.5417, v.getLon(), 1e-9, "longitude must survive an altitude change");
    }
  }

  @Nested
  @DisplayName("Degenerate / zero-vector edge cases")
  class EdgeCases {

    @Test
    void normalize_of_the_zero_vector_returns_the_same_instance_not_a_copy() {
      // This is the one place the value-style contract is broken: every other
      // operation returns a fresh object, but the zero-length guard returns
      // `this`. A caller that assumes it owns the result could alias a
      // vector someone else holds. Pinned here so the aliasing is a known,
      // deliberate property rather than a surprise.
      Vector3d zero = new Vector3d(0, 0, 0);

      assertSame(zero, zero.normalize());
    }

    @Test
    void getAngleTo_a_zero_vector_is_a_right_angle_rather_than_NaN() {
      // Falls out of the zero-vector normalize() guard: the dot product is 0,
      // and acos(0) is pi/2. Mathematically the angle is undefined, so this
      // is a quirk of the implementation worth knowing about - it silently
      // returns a plausible number instead of NaN or an exception.
      assertEquals(Math.PI / 2, new Vector3d(1, 0, 0).getAngleTo(new Vector3d(0, 0, 0)), EPS);
    }

    @Test
    void getLat_of_the_zero_vector_is_zero_rather_than_NaN() {
      assertEquals(0.0, new Vector3d(0, 0, 0).getLat(), EPS);
    }

    @Test
    void setAlt_on_the_zero_vector_puts_the_whole_radius_on_the_z_axis() {
      // The oldLength == 0 branch can't preserve a direction there isn't one
      // of, so it picks the pole.
      Vector3d zero = new Vector3d(0, 0, 0);
      zero.setAlt(500);

      assertComponents(zero, 0, 0, Vector3d.earthRadius + 500);
    }

    @Test
    void default_constructor_starts_at_the_origin() {
      assertComponents(new Vector3d(), 0, 0, 0);
    }

    @Test
    void copy_is_a_value_copy_not_an_alias() {
      Vector3d original = new Vector3d(1, 2, 3);
      Vector3d duplicate = original.copy();
      duplicate.setX(99);

      assertEquals(1.0, original.getX(), EPS, "mutating the copy must not touch the original");
      assertNotSame(original, duplicate);
    }
  }
}
