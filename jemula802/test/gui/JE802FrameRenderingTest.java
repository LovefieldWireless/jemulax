package gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import kernel.JETime;

/**
 * Rendering tests for {@link JE802Frame}, done by drawing onto an offscreen
 * {@link BufferedImage} and inspecting the pixels.
 *
 * <p>Every other GUI test in this suite covers pure helpers - colours,
 * viewport arithmetic, input wiring. None of them execute a {@code draw()}
 * method, which is where the bugs users actually reported lived: frame
 * labels spilling out of their own box, and labels from adjacent frames
 * overlapping into illegible text. Those were found by eye, fixed by eye,
 * and until now had nothing preventing their return.
 *
 * <p>An image needs no display, so this runs headless like the rest.
 */
class JE802FrameRenderingTest {

  private static final int IMAGE_WIDTH = 600;
  private static final int IMAGE_HEIGHT = 200;
  private static final Color BACKGROUND = new Color(24, 26, 34);

  private BufferedImage image;
  private Graphics2D graphics;
  private JE802GuiContext context;

  @BeforeEach
  void setUp() {
    image = new BufferedImage(IMAGE_WIDTH, IMAGE_HEIGHT, BufferedImage.TYPE_INT_RGB);
    graphics = image.createGraphics();
    graphics.setColor(BACKGROUND);
    graphics.fillRect(0, 0, IMAGE_WIDTH, IMAGE_HEIGHT);

    context = new JE802GuiContext();
    context.thePanel_min_ms = 0.0;
    context.thePixel_per_ms = 200;          // well past the label threshold
    context.thePanel_max_ms = 3.0;
    context.thePixel_per_ms_LABELS = 20;
    context.thePixel_per_Station = 50;
    context.thePixel_between_Stations = 10;
    context.frames_are_wanted = true;
    context.frame_lines_are_wanted = true;
    context.only_fill_frames = false;
  }

  /**
   * A frame on station row 0 starting at t=0, lasting durationMs.
   *
   * <p>Row 0 on purpose, even though a real scenario never uses it -
   * {@code JE802GuiTimePanel.getVerticalPosition()} hands out row numbers
   * from 1. These tests are about a frame's geometry <em>within</em> its own
   * row, and row 0 puts that geometry at y=2..48 where the arithmetic is
   * easiest to state. The 1-based convention itself, which is the part that
   * actually goes wrong, is pinned in {@link JE802DrawableRenderingTest}.
   */
  private JE802Frame frame(double durationMs) {
    return new JE802Frame(new JETime(0.0), new JETime(durationMs), 6, 0,
        "data 6", "6Mb/s", "DA:1", 6);
  }

  /** True if any pixel in the row band differs from the background. */
  private boolean anythingDrawnInRows(int fromY, int toY) {
    for (int y = Math.max(0, fromY); y < Math.min(IMAGE_HEIGHT, toY); y++) {
      for (int x = 0; x < IMAGE_WIDTH; x++) {
        if (image.getRGB(x, y) != BACKGROUND.getRGB()) {
          return true;
        }
      }
    }
    return false;
  }

  /** True if any pixel at or right of {@code x} differs from the background. */
  private boolean anythingDrawnRightOf(int x) {
    for (int y = 0; y < IMAGE_HEIGHT; y++) {
      for (int px = Math.max(0, x); px < IMAGE_WIDTH; px++) {
        if (image.getRGB(px, y) != BACKGROUND.getRGB()) {
          return true;
        }
      }
    }
    return false;
  }

  /** True if the exact colour appears anywhere in the image. */
  private boolean containsColor(Color wanted) {
    for (int y = 0; y < IMAGE_HEIGHT; y++) {
      for (int x = 0; x < IMAGE_WIDTH; x++) {
        if (image.getRGB(x, y) == wanted.getRGB()) {
          return true;
        }
      }
    }
    return false;
  }

  /** The colour label text is drawn in, for a frame on channel 6. */
  private static Color expectedLabelColor() {
    return JE802GuiTimePanel.contrastingTextColor(JE802GuiTimePanel.channel2color(6));
  }

  private int countNonBackgroundPixels() {
    int count = 0;
    for (int y = 0; y < IMAGE_HEIGHT; y++) {
      for (int x = 0; x < IMAGE_WIDTH; x++) {
        if (image.getRGB(x, y) != BACKGROUND.getRGB()) {
          count++;
        }
      }
    }
    return count;
  }

  @Test
  void a_frame_draws_inside_its_own_row_and_not_above_it() {
    // THE regression test for the reported bug. Labels were drawn at fixed
    // offsets from the box height regardless of how tall the box actually
    // was, so the top line's ascenders rendered ABOVE the frame entirely,
    // into the row and grid area above it. Station row 0 starts at y=2, so
    // nothing at all should appear in rows 0..1.
    render(frame(2.0));

    assertTrue(countNonBackgroundPixels() > 0, "the frame should have drawn something at all");
    assertFalse(anythingDrawnInRows(0, 2),
        "frame content escaped above its own box - this is the label-overflow bug");
  }

  @Test
  void a_frame_draws_nothing_below_its_own_row() {
    // The mirror of the above: rect.height is thePixel_per_Station - 4, so
    // row 0 occupies y=2..48. Anything past that is bleeding into the next
    // station's lane.
    render(frame(2.0));

    assertFalse(anythingDrawnInRows(50, IMAGE_HEIGHT),
        "frame content bled into the next station's row");
  }

  @Test
  void a_narrow_frame_draws_its_block_but_no_label_text() {
    // Short control frames (RTS/CTS) are only a few pixels wide. Drawing
    // their labels anyway is what produced the overlapping, illegible text
    // in the original report: drawString is not clipped to the block, so a
    // 10px-wide frame paints a ~35px-wide "data 6" straight across whatever
    // is drawn beside it.
    //
    // The property is containment, not pixel volume. The first version of
    // this test compared non-background pixel COUNTS between a narrow and a
    // wide frame, and it was worthless - the wide frame's own 400x46 fill
    // dwarfs the few hundred pixels a spilled label adds, so setting
    // MIN_WIDTH_FOR_ANY_LABEL to 0 left it green. Verified by running that
    // mutation, which this version fails on.
    render(frame(0.05));   // 0.05ms * 200px/ms = 10px wide

    assertTrue(countNonBackgroundPixels() > 0, "even a narrow frame draws its block");
    assertFalse(anythingDrawnRightOf(JE802GuiContext.LEFT_GUTTER_PX + 12),
        "a narrow frame painted outside its own 10px box - label text is not clipped to the block");
  }

  @Test
  void a_wide_frame_does_draw_its_label_text() {
    // The other half of the guard above: it must reject frames too small to
    // hold text without also silencing the ordinary data frames that are
    // the whole point of the labels.
    render(frame(2.0));

    assertTrue(containsColor(expectedLabelColor()),
        "a 400px-wide frame should carry its labels");
  }

  @Test
  void no_frame_content_is_drawn_into_the_station_name_gutter() {
    // The leftmost strip belongs to the station name chips, which are pinned
    // to the viewport and painted last. Before the gutter existed they were
    // painted straight over the timeline, so anything in the first ~80px was
    // hidden behind them - permanently, since they do not scroll away, and
    // worst when zoomed out, where an entire run compresses into exactly
    // that strip.
    //
    // A frame at t=0 with the view starting at t=0 is the case that used to
    // be swallowed whole.
    render(frame(2.0));

    assertTrue(countNonBackgroundPixels() > 0, "the frame should have drawn something at all");
    for (int y = 0; y < IMAGE_HEIGHT; y++) {
      for (int x = 0; x < JE802GuiContext.LEFT_GUTTER_PX; x++) {
        assertEquals(BACKGROUND.getRGB(), image.getRGB(x, y),
            "frame content was drawn into the station-name gutter at x=" + x + ", y=" + y);
      }
    }
  }

  @Test
  void nothing_is_drawn_left_of_the_visible_window() {
    // A frame that ended before the current view begins must not paint into
    // the left edge - the coordinate conversion has to place it off-screen.
    context.panTo(100.0);

    render(frame(2.0));

    assertEquals(0, countNonBackgroundPixels(),
        "a frame from before the visible window should not render");
  }

  @Test
  void hiding_frames_and_outlines_draws_nothing_at_all() {
    // The 'F' key's fourth state. Worth pinning because the two flags are
    // read independently and an inverted test in either would leave
    // something on screen in the "hidden" state.
    context.frames_are_wanted = false;
    context.frame_lines_are_wanted = false;

    render(frame(2.0));

    assertEquals(0, countNonBackgroundPixels(), "frames were supposed to be hidden");
  }

  @Test
  void label_text_contrasts_with_the_block_it_sits_on() {
    // End-to-end check of the contrast fix: render a real frame and confirm
    // both the block colour and a clearly different text colour are present.
    // This is the rendered equivalent of JE802GuiPaletteTest's unit check.
    render(frame(2.0));

    Color block = JE802GuiTimePanel.channel2color(6);
    Color expectedText = JE802GuiTimePanel.contrastingTextColor(block);

    boolean sawBlock = false;
    boolean sawText = false;
    for (int y = 0; y < IMAGE_HEIGHT && !(sawBlock && sawText); y++) {
      for (int x = 0; x < IMAGE_WIDTH; x++) {
        int rgb = image.getRGB(x, y);
        if (rgb == block.getRGB()) {
          sawBlock = true;
        } else if (rgb == expectedText.getRGB()) {
          sawText = true;
        }
      }
    }
    assertTrue(sawBlock, "the channel-coloured block should be on screen");
    assertTrue(sawText, "label text should be drawn in the contrasting colour");
  }

  /**
   * Paints a drawable the way {@code JE802GuiTimePanel} does: shape pass,
   * then label pass. Calling {@code draw} alone would miss every label, since
   * text moved to the second pass so that it cannot be overpainted by a shape
   * belonging to a later element.
   */
  private void render(JE802Drawable drawable) {
    drawable.draw(graphics, context);
    drawable.drawLabels(graphics, context);
  }

}
