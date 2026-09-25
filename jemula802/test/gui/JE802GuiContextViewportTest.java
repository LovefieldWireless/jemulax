package gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

/**
 * Tests for the timeline viewport (pan/zoom) arithmetic on
 * {@link JE802GuiContext}.
 *
 * <p>This maths used to be written out by hand at every input handler in
 * {@code JE802GuiTimePanel} - keyboard, mouse wheel, click, drag - and the
 * copies had drifted apart. Essentially every navigation bug reported
 * against this GUI traces back to one copy differing from another: the wheel
 * zooming the wrong way, only some paths clamping at 0ms, only some keeping
 * the scrollbar in step, and the zoom level silently refusing to go below
 * 3 px/ms. None of it was reachable from a test while it lived inside Swing
 * event handlers.
 */
class JE802GuiContextViewportTest {

  private static final double EPS = 1e-9;
  private static final int VIEWPORT_WIDTH_PX = 1000;

  /**
   * The part of the component that actually carries time. The leftmost
   * {@link JE802GuiContext#LEFT_GUTTER_PX} pixels are reserved for the
   * station name chips and are not part of the time axis, so every literal
   * expectation below is stated against this, not against the component
   * width.
   */
  private static final int PLOT_WIDTH_PX = VIEWPORT_WIDTH_PX - JE802GuiContext.LEFT_GUTTER_PX;

  private JE802GuiContext ctx;

  @BeforeEach
  void setUp() {
    // The same starting state JE802GuiTimePanel's constructor establishes.
    ctx = new JE802GuiContext();
    ctx.thePanel_min_ms = 0.0;
    ctx.thePixel_per_ms = 10;
    ctx.thePixel_per_ms_MAX = 100000;
    ctx.thePixel_per_ms_MIN = .00000001;
    ctx.thePanel_max_ms = ctx.thePanel_min_ms + PLOT_WIDTH_PX / ctx.thePixel_per_ms;
  }

  @Nested
  @DisplayName("Coordinate conversion")
  class CoordinateConversion {

    @Test
    void conversions_match_independently_computed_values() {
      // Literal expected values, not just a round trip. A round trip alone
      // stays green if BOTH methods swap their multiply and divide - the
      // errors cancel - so it cannot catch a coordinated inversion. At
      // 10 px/ms with the left edge at 250ms, the pixel 600 past the gutter
      // is 250 + 60 = 310ms.
      ctx.panTo(250.0);
      int sixHundredPastTheGutter = JE802GuiContext.LEFT_GUTTER_PX + 600;

      assertEquals(310.0, ctx.pixelToTime_ms(sixHundredPastTheGutter), EPS);
      assertEquals(sixHundredPastTheGutter, ctx.timeToPixel(310.0), EPS);
    }

    @Test
    void pixel_and_time_conversions_are_inverses() {
      ctx.panTo(250.0);

      assertEquals(400.0, ctx.timeToPixel(ctx.pixelToTime_ms(400.0)), EPS);
      assertEquals(312.5, ctx.pixelToTime_ms(ctx.timeToPixel(312.5)), EPS);
    }

    @Test
    void conversions_scale_with_the_zoom_level() {
      // Pins the direction of the zoom relationship: at twice the
      // magnification, the same pixel offset covers half as much time.
      ctx.panTo(0.0);
      double timeAt600pxDefault = ctx.pixelToTime_ms(600);

      ctx.thePixel_per_ms = 20;
      assertEquals(timeAt600pxDefault / 2, ctx.pixelToTime_ms(600), EPS);
    }

    @Test
    void the_left_edge_of_the_plot_area_is_the_gutter_not_pixel_zero() {
      // thePanel_min_ms lands on the first pixel AFTER the station-chip
      // gutter. Pixel 0 is inside the gutter and therefore maps to a time
      // slightly before the window starts - which is correct, and is what
      // lets mouse handlers pass a raw component x straight through.
      ctx.panTo(120.0);

      assertEquals(120.0, ctx.pixelToTime_ms(JE802GuiContext.LEFT_GUTTER_PX), EPS);
      assertEquals(JE802GuiContext.LEFT_GUTTER_PX, ctx.timeToPixel(120.0), EPS);

      assertTrue(ctx.pixelToTime_ms(0) < 120.0,
          "pixel 0 is in the gutter, so it precedes the start of the visible window");
    }

    @Test
    void visible_width_tracks_the_zoom_level() {
      double startingWidth_ms = PLOT_WIDTH_PX / 10.0; // 916px of plot at 10px/ms
      assertEquals(startingWidth_ms, ctx.visibleWidth_ms(), EPS);

      ctx.zoomInAboutCentre(VIEWPORT_WIDTH_PX);

      assertTrue(ctx.visibleWidth_ms() < startingWidth_ms,
          "zooming in should show less time, not more");
    }
  }

  @Nested
  @DisplayName("Zoom range")
  class ZoomRange {

    @Test
    void zooming_out_repeatedly_reaches_the_configured_minimum() {
      // THE regression test for this class. The old implementation did
      // Math.round(zoom / 1.2), so from the default of 10 it walked
      // 10-8-7-6-5-4-3 and then stopped forever, because round(3/1.2) == 3.
      // The configured floor of 1e-8 was unreachable by eight orders of
      // magnitude and users simply saw zoom stop responding at 3 px/ms.
      for (int i = 0; i < 500; i++) {
        ctx.zoomOutAboutCentre(VIEWPORT_WIDTH_PX);
      }

      // Relative tolerance, not the shared EPS: EPS is 1e-9 while the floor
      // itself is 1e-8, so an absolute comparison would accept anything
      // within 10% of the target and would not notice the floor moving.
      assertEquals(ctx.thePixel_per_ms_MIN, ctx.thePixel_per_ms,
          ctx.thePixel_per_ms_MIN * 1e-6);
    }

    @Test
    void zooming_in_repeatedly_reaches_the_configured_maximum() {
      for (int i = 0; i < 500; i++) {
        ctx.zoomInAboutCentre(VIEWPORT_WIDTH_PX);
      }

      assertEquals(ctx.thePixel_per_ms_MAX, ctx.thePixel_per_ms, EPS);
    }

    @Test
    void every_zoom_out_step_strictly_decreases_the_zoom_until_the_floor() {
      // The precise property the rounding broke: monotonic progress. A step
      // that leaves the value unchanged means the control is dead.
      double previous = ctx.thePixel_per_ms;
      for (int i = 0; i < 20; i++) {
        ctx.zoomOutAboutCentre(VIEWPORT_WIDTH_PX);
        assertTrue(ctx.thePixel_per_ms < previous,
            "zoom-out step " + i + " did not change the zoom level (stuck at " + previous + ")");
        previous = ctx.thePixel_per_ms;
      }
    }

    @Test
    void zoom_never_escapes_the_configured_bounds() {
      ctx.thePixel_per_ms = ctx.thePixel_per_ms_MAX;
      ctx.zoomInAboutCentre(VIEWPORT_WIDTH_PX);
      assertEquals(ctx.thePixel_per_ms_MAX, ctx.thePixel_per_ms, EPS);

      ctx.thePixel_per_ms = ctx.thePixel_per_ms_MIN;
      ctx.zoomOutAboutCentre(VIEWPORT_WIDTH_PX);
      assertEquals(ctx.thePixel_per_ms_MIN, ctx.thePixel_per_ms,
          ctx.thePixel_per_ms_MIN * 1e-6);
    }

    @Test
    void zoom_level_never_reaches_zero() {
      // A zero zoom level divides by zero in every coordinate conversion and
      // poisons the view with Infinity/NaN. The old click-to-zoom truncated
      // to an int, so a half-step below 1 px/ms produced exactly that.
      for (int i = 0; i < 500; i++) {
        ctx.zoomBy(0.5, ctx.thePanel_min_ms, 0, VIEWPORT_WIDTH_PX);
        assertTrue(ctx.thePixel_per_ms > 0, "zoom collapsed to zero on step " + i);
        assertTrue(Double.isFinite(ctx.thePanel_min_ms), "view became non-finite on step " + i);
      }
    }
  }

  @Nested
  @DisplayName("Zoom anchoring")
  class ZoomAnchoring {

    @Test
    void zooming_about_the_cursor_keeps_that_instant_under_the_cursor() {
      // What "zoom to cursor" actually means, and the reason the operation
      // takes an anchor at all. Without it the view lurches sideways on
      // every notch.
      ctx.panTo(500.0);
      double cursorPx = 250;
      double timeUnderCursor = ctx.pixelToTime_ms(cursorPx);

      ctx.zoomIn(timeUnderCursor, cursorPx, VIEWPORT_WIDTH_PX);

      assertEquals(timeUnderCursor, ctx.pixelToTime_ms(cursorPx), 1e-9);
    }

    @Test
    void anchoring_holds_across_many_successive_notches() {
      ctx.panTo(500.0);
      double cursorPx = 700;
      double timeUnderCursor = ctx.pixelToTime_ms(cursorPx);

      for (int i = 0; i < 10; i++) {
        ctx.zoomIn(timeUnderCursor, cursorPx, VIEWPORT_WIDTH_PX);
      }

      assertEquals(timeUnderCursor, ctx.pixelToTime_ms(cursorPx), 1e-6);
    }

    @Test
    void zooming_about_the_centre_keeps_the_centre_put() {
      ctx.panTo(500.0);
      double centreBefore = ctx.thePanel_min_ms + ctx.visibleWidth_ms() / 2.0;

      ctx.zoomInAboutCentre(VIEWPORT_WIDTH_PX);
      double centreAfter = ctx.thePanel_min_ms + ctx.visibleWidth_ms() / 2.0;

      assertEquals(centreBefore, centreAfter, 1e-9);
    }

    @Test
    void one_zoom_notch_narrows_the_window_by_exactly_the_zoom_step() {
      // Pins the 1.2x step against literal values instead of restating
      // setZoom's own last line (which the previous version of this test
      // did, making it true for any implementation). At 10px/ms a 916px
      // plot area shows 91.6ms; one notch in gives 12px/ms and so
      // 916/12 = 76.333ms.
      ctx.panTo(500.0);
      assertEquals(PLOT_WIDTH_PX / 10.0, ctx.visibleWidth_ms(), EPS);

      ctx.zoomInAboutCentre(VIEWPORT_WIDTH_PX);

      assertEquals(12.0, ctx.thePixel_per_ms, EPS);
      assertEquals(PLOT_WIDTH_PX / 12.0, ctx.visibleWidth_ms(), 1e-9);
    }
  }

  @Nested
  @DisplayName("Panning")
  class Panning {

    @Test
    void panning_right_then_left_by_the_same_amount_returns_to_the_start() {
      ctx.panTo(500.0);

      ctx.panByPixels(40);
      ctx.panByPixels(-40);

      assertEquals(500.0, ctx.thePanel_min_ms, EPS);
    }

    @Test
    void panning_preserves_the_zoom_level_and_window_width() {
      double zoomBefore = ctx.thePixel_per_ms;
      double widthBefore = ctx.visibleWidth_ms();

      ctx.panTo(1234.0);
      ctx.panByPixels(75);

      assertEquals(zoomBefore, ctx.thePixel_per_ms, EPS);
      assertEquals(widthBefore, ctx.visibleWidth_ms(), EPS);
    }

    @Test
    void a_pan_in_pixels_moves_by_the_matching_amount_of_time() {
      ctx.panTo(100.0);
      // 10 px/ms, so 40px is 4ms.
      ctx.panByPixels(40);

      assertEquals(104.0, ctx.thePanel_min_ms, EPS);
    }
  }

  @Nested
  @DisplayName("Start-of-time clamp")
  class StartOfTimeClamp {

    @Test
    void panning_left_past_zero_stops_at_zero() {
      ctx.panTo(10.0);
      ctx.panByPixels(-5000);

      assertEquals(0.0, ctx.thePanel_min_ms, EPS);
    }

    @Test
    void the_clamp_preserves_the_zoom_level() {
      // The subtle part: clamping must slide the window, not squash it.
      // Setting only the left edge to 0 would silently change the zoom.
      double widthBefore = ctx.visibleWidth_ms();
      ctx.panTo(-500.0);

      assertEquals(0.0, ctx.thePanel_min_ms, EPS);
      assertEquals(widthBefore, ctx.visibleWidth_ms(), EPS);
    }

    @Test
    void reports_whether_it_actually_clamped() {
      // The caller uses this to decide whether the scrollbar needs
      // resyncing; always returning true would make every pan fight the
      // scrollbar, always false would resurrect the desync bug.
      ctx.panTo(100.0);
      assertFalse(ctx.clampToStartOfTime(), "a view already at positive time needs no clamping");

      ctx.thePanel_min_ms = -5.0;
      assertTrue(ctx.clampToStartOfTime(), "a negative view must report that it was clamped");
    }

    @Test
    void a_view_sitting_exactly_at_zero_is_not_reported_as_clamped() {
      // The >= 0 boundary. With a plain > 0 the method would report a clamp
      // on every single pan once the view reached the left edge, making the
      // scrollbar resync fire continuously.
      ctx.panTo(0.0);
      double widthBefore = ctx.visibleWidth_ms();

      assertFalse(ctx.clampToStartOfTime(), "min == 0 is already legal, not a clamp");
      assertEquals(0.0, ctx.thePanel_min_ms, EPS);
      assertEquals(widthBefore, ctx.visibleWidth_ms(), EPS);
    }

    @Test
    void zooming_out_at_the_left_edge_stays_pinned_at_zero() {
      // Zoom-out widens the window around its anchor, which would otherwise
      // push the left edge negative on every notch near t=0.
      ctx.panTo(0.0);

      for (int i = 0; i < 10; i++) {
        ctx.zoomOutAboutCentre(VIEWPORT_WIDTH_PX);
        assertTrue(ctx.thePanel_min_ms >= 0.0,
            "view went negative on zoom-out step " + i + ": " + ctx.thePanel_min_ms);
      }
    }

    @Test
    void repeated_clamped_pans_are_idempotent() {
      ctx.panTo(0.0);
      double widthBefore = ctx.visibleWidth_ms();

      for (int i = 0; i < 5; i++) {
        ctx.panByPixels(-100);
      }

      assertEquals(0.0, ctx.thePanel_min_ms, EPS);
      assertEquals(widthBefore, ctx.visibleWidth_ms(), EPS);
    }
  }
}
