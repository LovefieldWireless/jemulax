package gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import javax.swing.JScrollBar;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import kernel.JETime;

/**
 * Rendering tests for {@link JE802GuiTimePanel} as a whole, painted offscreen
 * through its public {@code paint()}.
 *
 * <p>Distinct from {@link JE802FrameRenderingTest} and
 * {@link JE802DrawableRenderingTest}, which call a single drawable's
 * {@code draw()} directly. That is the right level for a drawable's own
 * geometry, but it cannot see anything the <em>panel</em> is responsible for:
 * the clip it installs, the order it paints in, or the station chips, none of
 * which a drawable knows about.
 *
 * <p>The gutter is exactly such a case. Reserving it inside
 * {@code timeToPixel()} places an element's start correctly, but an element
 * that began before the visible window - a long frame straddling the left
 * edge, which is what you get the moment you scroll - is handed a negative x
 * and fills rightwards across the gutter regardless. Only the panel can stop
 * that, and only a panel-level test can prove it did.
 */
class JE802GuiTimePanelRenderingTest {

  private static final int WIDTH_PX = 600;
  private static final int HEIGHT_PX = 200;

  private JE802GuiTimePanel panel;

  @BeforeEach
  void setUp() {
    panel = new JE802GuiTimePanel(new JScrollBar());
  }

  /** Paints the panel onto a fresh image and returns it. */
  private BufferedImage paint() {
    panel.setDoubleBuffered(false);
    panel.setSize(WIDTH_PX, HEIGHT_PX);
    panel.doLayout();

    BufferedImage image = new BufferedImage(WIDTH_PX, HEIGHT_PX, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = image.createGraphics();
    g.setColor(panel.getGuiContext().canvasBackground());
    g.fillRect(0, 0, WIDTH_PX, HEIGHT_PX);
    panel.paint(g);
    g.dispose();
    return image;
  }

  /** The colour a frame on channel 6 fills itself with. */
  private static Color frameFill() {
    return JE802GuiTimePanel.channel2color(6);
  }

  @Test
  void a_frame_that_began_before_the_visible_window_does_not_paint_the_gutter() {
    // The regression test for the straddling case: a frame that started
    // just before the left edge of the view and runs on past it. Its x is
    // computed as a point before the plot area begins, so its fill sweeps
    // rightwards from inside the gutter unless the panel clips it.
    //
    // The setup is fussier than it looks, and deliberately so. redraw()
    // does not paint every drawable - it paints an index window looked up
    // from the current view, with a lookback of 100/thePixel_per_ms
    // milliseconds. A first attempt at this test put a single frame at t=0
    // and scrolled to 200ms, which falls outside that lookback: nothing was
    // drawn at all, the gutter was trivially clean, and the test passed
    // just as happily with the clip deleted. It has to sit close enough to
    // the left edge to actually be painted, and there has to be a later
    // drawable so the window's upper bound is not clamped down onto it.
    //
    // At 5px/ms the lookback is 20ms, so 185ms is inside it while the view
    // starts at 200ms: x = 84 + (185-200)*5 = 9, i.e. 75 pixels of fill
    // land in the gutter.
    panel.addFrame(new JETime(185.0), new JETime(200.0), 6, 1, "data", "54 Mb/s", "DA:2", 6);
    panel.addFrame(new JETime(400.0), new JETime(1.0), 6, 1, "later", "54 Mb/s", "DA:2", 6);
    panel.getGuiContext().thePixel_per_ms = 5;
    panel.getGuiContext().panTo(200.0);

    BufferedImage image = paint();

    // Sanity: the frame really is painted, or this test proves nothing. It
    // is asserted on the frame's own fill colour, not on "any non-canvas
    // pixel" - the grid lines and the station chip satisfy the latter even
    // when no drawable renders at all, which is exactly how the first
    // version of this test fooled itself.
    boolean framePainted = false;
    for (int x = JE802GuiContext.LEFT_GUTTER_PX; x < WIDTH_PX && !framePainted; x++) {
      for (int y = 0; y < HEIGHT_PX; y++) {
        if (image.getRGB(x, y) == frameFill().getRGB()) {
          framePainted = true;
          break;
        }
      }
    }
    assertTrue(framePainted, "the straddling frame should still be visible in the plot area");

    // Asserted as "the frame's own fill never appears in the gutter" rather
    // than "the gutter contains only an allow-list of colours": the station
    // chip is drawn with antialiasing, so its rounded corners are blended
    // shades that belong to no fixed palette. Enumerating them would make
    // this test about the chip's edge rendering instead of about the clip.
    for (int x = 0; x < JE802GuiContext.LEFT_GUTTER_PX; x++) {
      for (int y = 0; y < HEIGHT_PX; y++) {
        assertTrue(image.getRGB(x, y) != frameFill().getRGB(),
            "the frame bled into the station-name gutter at x=" + x + ", y=" + y);
      }
    }
  }

  @Test
  void a_long_frame_stays_visible_after_you_scroll_past_its_start() {
    // redraw() picks which drawables to paint from an index window looked
    // up by TIME, and a drawable is indexed by the instant it STARTED. An
    // element whose start has scrolled off the left edge is therefore
    // excluded - however far its duration carries it into the visible
    // window. The lookback of 100/thePixel_per_ms milliseconds hides this
    // for short elements and nothing else does.
    //
    // The symptom is a wide frame that pops out of existence the moment its
    // left edge passes the viewport edge, while you are still looking at
    // the middle of it. Long NAV periods and contention windows are the
    // usual casualties, and it gets worse the further you zoom in, because
    // the lookback shrinks as thePixel_per_ms grows.
    //
    // Here: a frame spanning 100-200ms, viewed from 150ms at the default
    // 10px/ms. The lookback is 10ms, so the window starts at 140ms and the
    // frame's index (at 100ms) falls outside it.
    panel.addFrame(new JETime(100.0), new JETime(100.0), 6, 1, "long", "6 Mb/s", "DA:2", 6);
    panel.addFrame(new JETime(400.0), new JETime(1.0), 6, 1, "later", "6 Mb/s", "DA:2", 6);
    panel.getGuiContext().panTo(150.0);

    BufferedImage image = paint();

    boolean framePainted = false;
    for (int x = JE802GuiContext.LEFT_GUTTER_PX; x < WIDTH_PX && !framePainted; x++) {
      for (int y = 0; y < HEIGHT_PX; y++) {
        if (image.getRGB(x, y) == frameFill().getRGB()) {
          framePainted = true;
          break;
        }
      }
    }
    assertTrue(framePainted,
        "a frame spanning 100-200ms vanished while the view was at 150ms - it is still on screen");
  }

  @Test
  void the_station_chip_is_still_drawn_in_the_gutter() {
    // The mirror of the above: the clip must be lifted before the chips are
    // painted, or reserving the gutter would leave it permanently empty and
    // the rows unlabelled.
    panel.addFrame(new JETime(1.0), new JETime(2.0), 6, 1, "data", "54 Mb/s", "DA:2", 6);

    BufferedImage image = paint();

    boolean sawChip = false;
    for (int x = 0; x < JE802GuiContext.LEFT_GUTTER_PX && !sawChip; x++) {
      for (int y = 0; y < HEIGHT_PX; y++) {
        if (image.getRGB(x, y) == new Color(66, 133, 244).getRGB()) {
          sawChip = true;
          break;
        }
      }
    }
    assertTrue(sawChip, "the station chip should be drawn in the gutter reserved for it");
  }

  @Test
  void the_panel_is_tall_enough_to_scroll_the_last_lane_into_view() throws Exception {
    for (int station = 1; station <= 5; station++) {
      panel.addFrame(new JETime(1.0), new JETime(0.5), 6, station, "data", "54 Mb/s", "DA:2", 6);
    }
    SwingUtilities.invokeAndWait(() -> { });   // the size update is posted to the EDT
    JE802GuiContext context = panel.getGuiContext();
    int laneSpacing = context.thePixel_per_Station + context.thePixel_between_Stations;
    int lastLaneBottom = 5 * laneSpacing + context.thePixel_per_Station;
    assertTrue(panel.getPreferredSize().height >= lastLaneBottom,
        "preferred height " + panel.getPreferredSize().height + " cuts off the last lane, which ends at "
            + lastLaneBottom);
  }

  @Test
  void an_element_added_out_of_time_order_does_not_hide_the_frames_before_it() {
    // JE802Phy used to post its property-change annotations through
    // invokeLater, so one could arrive after later frames. The late one wound
    // the millisecond index back, and every frame recorded in between stopped
    // being painted.
    for (int ms = 0; ms <= 200; ms++) {
      panel.addFrame(new JETime(ms + 0.2), new JETime(0.3), 6, 1, "data", "54 Mb/s", "DA:2", 6);
    }
    panel.addText(new JETime(10.0), 1, "tx power changed", 6);
    for (int ms = 201; ms <= 210; ms++) {
      panel.addFrame(new JETime(ms + 0.2), new JETime(0.3), 6, 1, "data", "54 Mb/s", "DA:2", 6);
    }
    panel.getGuiContext().panTo(100.0);

    assertTrue(containsColor(paint(), frameFill()),
        "the frames around 100 ms were not painted after a late element");
  }

  /** Widths of the horizontal runs of grid-line colour on one scan row. */
  private java.util.List<Integer> gridLineWidthsOnRow(BufferedImage image, int y) {
    java.util.List<Integer> runs = new java.util.ArrayList<>();
    int gridRgb = panel.getGuiContext().gridLineColor().getRGB();
    int run = 0;
    for (int x = 0; x < WIDTH_PX; x++) {
      if (image.getRGB(x, y) == gridRgb) {
        run++;
      } else if (run > 0) {
        runs.add(run);
        run = 0;
      }
    }
    if (run > 0) {
      runs.add(run);
    }
    return runs;
  }

  @Test
  void a_hundred_millisecond_gridline_is_drawn_thicker_than_a_ten_millisecond_one() {
    // The grid encodes its own scale in line weight: whole-hundreds get a
    // 4px rule, everything finer gets 1px. Without that the ruler is a field
    // of identical ticks and you cannot tell 10ms from 100ms at a glance.
    panel.getGuiContext().thePixel_per_ms = 5;   // 10ms tier visible, 1ms not
    panel.getGuiContext().panTo(0.0);

    java.util.List<Integer> widths = gridLineWidthsOnRow(paint(), 40);

    assertTrue(widths.contains(4), "expected a 4px major gridline, got widths " + widths);
    assertTrue(widths.contains(1), "expected 1px minor gridlines, got widths " + widths);
  }

  @Test
  void the_grid_draws_nothing_below_the_zoom_floor() {
    // A hang fix, pinned. Every drawing branch in the grid loop requires
    // thePixel_per_ms > 0.2, so below that the loop produces nothing - but
    // it still *runs*, and the zoom floor is 1e-8 px/ms, where the visible
    // window spans ~1.2e11 ms. Even at the coarsest 100ms step that is over
    // a billion iterations of dead work on the event dispatch thread, i.e.
    // a frozen UI rather than a slow one.
    //
    // Asserted as "nothing is drawn", which is what the early return
    // guarantees; if the guard were removed this test would still pass, but
    // it would take a very long time to do so, which is itself the signal.
    panel.getGuiContext().thePixel_per_ms = 0.15;
    panel.getGuiContext().panTo(0.0);

    BufferedImage image = paint();
    Color canvas = panel.getGuiContext().canvasBackground();
    for (int y = 0; y < HEIGHT_PX; y++) {
      for (int x = 0; x < WIDTH_PX; x++) {
        assertEquals(canvas.getRGB(), image.getRGB(x, y),
            "something was drawn below the grid's zoom floor at x=" + x + ", y=" + y);
      }
    }
  }

  @Test
  void no_gridline_is_drawn_into_the_station_name_gutter() {
    // The grid goes through the same timeToPixel() the drawables use, and is
    // inside the same clip - so it must respect the gutter too. It draws its
    // rules at x-2, which is exactly the kind of small offset that reaches
    // back past a boundary the arithmetic itself respects.
    panel.getGuiContext().thePixel_per_ms = 5;
    panel.getGuiContext().panTo(0.0);

    BufferedImage image = paint();
    int gridRgb = panel.getGuiContext().gridLineColor().getRGB();
    for (int x = 0; x < JE802GuiContext.LEFT_GUTTER_PX; x++) {
      for (int y = 0; y < HEIGHT_PX; y++) {
        assertTrue(image.getRGB(x, y) != gridRgb,
            "a gridline was drawn into the gutter at x=" + x + ", y=" + y);
      }
    }
  }

  @Test
  void grid_labels_are_suppressed_when_they_would_not_fit() {
    // Each tier draws its line at one zoom threshold and its label at a
    // higher one, so as you zoom out the labels go before the lines do
    // rather than piling into each other.
    //
    // Isolating the 10ms tier takes a specific window. Its label gate is
    // `> 6` px/ms, so 6 is below it and 7 is above; and the view has to
    // contain a 10ms multiple but NO 100ms multiple, or the 100ms tier
    // (whose label gate is only 0.6) draws labels of its own and the test
    // cannot tell the two apart.
    //
    // 110-196ms at 6px/ms satisfies both: it holds 120..190 and neither 100
    // nor 200. An earlier version of this test used 0ms at 5px/ms, where the
    // window is 103ms wide and therefore always contains 100 - so its
    // "suppressed" case was in fact labelled, and the assertion had been
    // written loosely enough (an `||`) not to notice.
    panel.getGuiContext().thePixel_per_ms = 6;
    panel.getGuiContext().panTo(110.0);
    boolean labelledAtTheGate = containsColor(paint(), panel.getGuiContext().gridTextColor());

    setUp();
    panel.getGuiContext().thePixel_per_ms = 7;
    panel.getGuiContext().panTo(110.0);
    BufferedImage roomy = paint();
    boolean labelledAboveTheGate = containsColor(roomy, panel.getGuiContext().gridTextColor());

    assertFalse(labelledAtTheGate,
        "10ms labels should be suppressed at 6px/ms - the gate is strictly greater than 6");
    assertTrue(labelledAboveTheGate, "10ms labels should appear at 7px/ms");
    assertTrue(gridLineWidthsOnRow(roomy, 40).size() > 0,
        "the gridlines themselves should be drawn at both zooms");
  }

  private static boolean containsColor(BufferedImage image, Color wanted) {
    for (int y = 0; y < image.getHeight(); y++) {
      for (int x = 0; x < image.getWidth(); x++) {
        if (image.getRGB(x, y) == wanted.getRGB()) {
          return true;
        }
      }
    }
    return false;
  }

  @Test
  void the_panel_paints_its_own_theme_background() {
    // JE802Gui sets this from the outside immediately after constructing the
    // panel, so the application never showed the mismatch - but anything
    // else building a panel got dark-theme content on Swing's default
    // light-grey JPanel.
    assertEquals(panel.getGuiContext().canvasBackground(), panel.getBackground());

    panel.toggleDarkMode();

    assertEquals(panel.getGuiContext().canvasBackground(), panel.getBackground(),
        "the canvas background should follow the theme toggle");
  }
}
