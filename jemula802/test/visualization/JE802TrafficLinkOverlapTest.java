package visualization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import kernel.JETime;
import visualization.JE802KmlGeneratorTrafficLinks.JE802RouteHopRecord;

/**
 * Tests for {@link JE802KmlGeneratorTrafficLinks#overlapInTime}.
 *
 * <p>Two closed intervals overlap exactly when each starts no later than the
 * other ends. The predicate used to be written as three explicit cases and
 * missed the fourth, answering <em>false</em> for two links that plainly
 * overlap whenever one entirely contained the other.
 *
 * <p>It decides how many concurrent traffic ribbons are drawn over a hop and
 * how they are indexed so they can be laid side by side, so undercounting
 * draws them at the wrong thickness and stacks them on top of each other in
 * Google Earth - misrepresenting exactly the thing the visualisation exists
 * to show. It never fired an error because the method's own
 * {@code assert (index == counter - 1)} is inert without {@code -ea}.
 */
class JE802TrafficLinkOverlapTest {

  private static JE802RouteHopRecord span(double start_ms, double stop_ms) {
    return new JE802RouteHopRecord(1, 2, new JETime(start_ms), new JETime(stop_ms),
        Color.RED, 1, 2);
  }

  private static boolean overlap(double aStart, double aStop, double bStart, double bStop) {
    return JE802KmlGeneratorTrafficLinks.overlapInTime(span(aStart, aStop), span(bStart, bStop));
  }

  @Test
  @DisplayName("a link entirely containing another overlaps it - the case that was missed")
  void containment_in_either_direction_counts_as_overlap() {
    // THE regression. a = [10,20], b = [5,30] returned false: b starts before
    // a, ends after a, and is not inside a, so it fell through all three of
    // the old cases. Asserted in both directions because overlap is
    // symmetric and the old form was not.
    assertTrue(overlap(10, 20, 5, 30), "b contains a");
    assertTrue(overlap(5, 30, 10, 20), "a contains b");
  }

  @Test
  void a_link_starting_inside_another_overlaps_it() {
    assertTrue(overlap(10, 20, 15, 30));
    assertTrue(overlap(15, 30, 10, 20));
  }

  @Test
  void a_link_ending_inside_another_overlaps_it() {
    assertTrue(overlap(10, 20, 5, 15));
    assertTrue(overlap(5, 15, 10, 20));
  }

  @Test
  void identical_spans_overlap() {
    assertTrue(overlap(10, 20, 10, 20));
  }

  @Test
  @DisplayName("links that merely touch at an endpoint count as overlapping")
  void touching_endpoints_count_as_overlap() {
    // The comparison is <=, so a link ending exactly when another begins
    // counts. Pinned rather than argued: at microsecond resolution this is a
    // boundary the data really does hit, and flipping it to < would silently
    // change ribbon counts.
    assertTrue(overlap(10, 20, 20, 30), "a ends exactly as b starts");
    assertTrue(overlap(20, 30, 10, 20), "b ends exactly as a starts");
  }

  @Test
  void disjoint_links_do_not_overlap() {
    assertFalse(overlap(10, 20, 21, 30), "b starts after a ends");
    assertFalse(overlap(21, 30, 10, 20), "a starts after b ends");
  }

  @Test
  @DisplayName("overlap is symmetric for every arrangement")
  void the_predicate_is_symmetric() {
    // The property the old three-case form violated, stated directly. An
    // asymmetric overlap test gives a different ribbon count depending on
    // which link the outer loop happens to be on.
    double[][] spans = {
        {10, 20}, {5, 30}, {15, 25}, {0, 5}, {20, 40}, {10, 20}, {30, 31},
    };
    for (double[] a : spans) {
      for (double[] b : spans) {
        assertEquals(overlap(a[0], a[1], b[0], b[1]), overlap(b[0], b[1], a[0], a[1]),
            "asymmetric for [" + a[0] + "," + a[1] + "] vs [" + b[0] + "," + b[1] + "]");
      }
    }
  }
}
