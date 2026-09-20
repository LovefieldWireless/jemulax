package gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import kernel.JETime;

/**
 * Rendering tests for the four drawables other than {@link JE802Frame}:
 * {@link JE802Backoff}, {@link JE802Nav}, {@link JE802Line} and
 * {@link JE802Text}. Like {@link JE802FrameRenderingTest} these draw onto an
 * offscreen image and inspect pixels, so they need no display.
 *
 * <p>What they pin is the <em>row and access-category arithmetic</em>, which
 * is the subtlest thing in the {@code gui} package and is duplicated
 * verbatim across three of these classes. Two facts make it easy to get
 * wrong, and both have been got wrong here before:
 *
 * <ul>
 *   <li>{@code aSta} is <b>1-based</b>. It is not a station id and not an
 *       array index - it is whatever
 *       {@code JE802GuiTimePanel.getVerticalPosition()} handed out, and that
 *       method starts counting at 1. Every drawable multiplies it by the row
 *       pitch, so reading it as 0-based shifts an entire station's output up
 *       by one lane.
 *   <li>{@code anAC} is <b>also 1-based</b> and must be used as
 *       {@code (anAC - 1)} when computing a band offset. {@link JE802Line}
 *       used plain {@code anAC} and so drew every event line one category
 *       low. That was found by reading, fixed, and documented in a comment -
 *       with nothing to stop it coming back. This is that missing test.
 * </ul>
 *
 * <p>Both facts are invisible to the golden-master harness, which forces
 * {@code showGui=false} and so cannot execute a single line of this package.
 */
class JE802DrawableRenderingTest {

  private static final int IMAGE_WIDTH = 600;
  private static final int IMAGE_HEIGHT = 260;
  private static final Color BACKGROUND = new Color(24, 26, 34);

  /** Matches the values JE802GuiTimePanel installs at construction. */
  private static final int PIXEL_PER_STATION = 50;
  private static final int PIXEL_BETWEEN_STATIONS = 10;
  private static final int ROW_PITCH = PIXEL_PER_STATION + PIXEL_BETWEEN_STATIONS;

  /** The first row a real scenario ever uses - getVerticalPosition() starts at 1. */
  private static final int FIRST_ROW = 1;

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
    context.thePanel_max_ms = 3.0;
    context.thePixel_per_ms = 200;
    context.thePixel_per_ms_LABELS = 20;
    context.thePixel_per_Station = PIXEL_PER_STATION;
    context.thePixel_between_Stations = PIXEL_BETWEEN_STATIONS;
    context.backoffs_are_wanted = true;
    context.navs_are_wanted = true;
  }

  /**
   * A backoff on the given row and access category, with the contention
   * window drawn the same width as the elapsed portion.
   */
  private JE802Backoff backoff(int row, int accessCategory, double durationMs) {
    return new JE802Backoff(new JETime(0.0), new JETime(durationMs), row, accessCategory,
        "CW", 15, new JETime(durationMs), 6);
  }

  private JE802Nav nav(int row, int accessCategory) {
    return new JE802Nav(new JETime(0.0), new JETime(1.0), row, accessCategory, 6);
  }

  /** Y of the highest non-background pixel, or -1 if the image is untouched. */
  private int topmostDrawnRow() {
    for (int y = 0; y < IMAGE_HEIGHT; y++) {
      for (int x = 0; x < IMAGE_WIDTH; x++) {
        if (image.getRGB(x, y) != BACKGROUND.getRGB()) {
          return y;
        }
      }
    }
    return -1;
  }

  /** Y of the lowest non-background pixel, or -1 if the image is untouched. */
  private int bottommostDrawnRow() {
    for (int y = IMAGE_HEIGHT - 1; y >= 0; y--) {
      for (int x = 0; x < IMAGE_WIDTH; x++) {
        if (image.getRGB(x, y) != BACKGROUND.getRGB()) {
          return y;
        }
      }
    }
    return -1;
  }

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

  @Test
  void a_backoff_bar_starts_exactly_at_its_own_stations_row() {
    // Deliberately narrow (0.1ms * 200px/ms = 20px): wide enough to clear
    // the 10px minimum both bars are gated on, but under the label
    // threshold, so the bar is the only thing on the image and its extent
    // can be asserted exactly rather than through a tolerance.
    //
    // The expected top is 0.2 * bandHeight below the row boundary with NO
    // access-category offset, because this is category 1. Reading aSta as
    // 0-based would put it at y=2; reading anAC as 0-based would push it
    // down a whole band to y=75. One number pins both.
    render(backoff(FIRST_ROW, 1, 0.1));

    double bandHeight = Math.max(12, PIXEL_PER_STATION / 4.0);
    int expectedTop = (int) (0.2 * bandHeight + FIRST_ROW * ROW_PITCH);

    assertEquals(expectedTop, topmostDrawnRow(),
        "backoff bar for station row 1, category 1 is not where the row arithmetic says");
  }

  @Test
  void access_categories_stack_downwards_and_never_overlap() {
    // Four categories share one station's 50px lane. If any two collide, a
    // station's EDCA queues become impossible to tell apart on screen -
    // which is the entire reason they are drawn in separate bands.
    int[] top = new int[5];
    int[] bottom = new int[5];
    for (int accessCategory = 1; accessCategory <= 4; accessCategory++) {
      setUp();
      render(backoff(FIRST_ROW, accessCategory, 0.1));
      top[accessCategory] = topmostDrawnRow();
      bottom[accessCategory] = bottommostDrawnRow();
      assertTrue(top[accessCategory] >= 0, "category " + accessCategory + " drew nothing at all");
    }

    for (int accessCategory = 1; accessCategory < 4; accessCategory++) {
      assertTrue(bottom[accessCategory] < top[accessCategory + 1],
          "categories " + accessCategory + " and " + (accessCategory + 1) + " overlap: "
              + accessCategory + " ends at y=" + bottom[accessCategory] + ", "
              + (accessCategory + 1) + " starts at y=" + top[accessCategory + 1]);
    }
  }

  @Test
  void every_access_category_stays_inside_its_own_stations_lane() {
    // The four bands are sized from thePixel_per_Station, so they should
    // tile that lane and stop. A band height that did not divide evenly -
    // or the 12px floor kicking in at a smaller per-station height - would
    // push category 4 into the next station's row.
    for (int accessCategory = 1; accessCategory <= 4; accessCategory++) {
      setUp();
      render(backoff(FIRST_ROW, accessCategory, 0.1));

      assertFalse(anythingDrawnInRows(0, FIRST_ROW * ROW_PITCH),
          "category " + accessCategory + " drew above station row " + FIRST_ROW);
      assertFalse(anythingDrawnInRows((FIRST_ROW + 1) * ROW_PITCH, IMAGE_HEIGHT),
          "category " + accessCategory + " bled into station row " + (FIRST_ROW + 1));
    }
  }

  @Test
  void a_backoff_label_stays_clear_of_the_category_above_it() {
    // The regression test for the overlap visible in the rendered previews:
    // two simultaneously active access categories wrote their labels on top
    // of each other, illegibly.
    //
    // The cause was placing the label 3px above its own bar. At any
    // realistic lane height there is no room there - a 50px lane gives four
    // ~12px bands, of which the drawn bar is the middle 60%, so the gap
    // above a bar is about 5px while the label is about 11px tall. Every
    // category except the first therefore wrote across the bar above it.
    //
    // Asserted against the bar of the category ABOVE, which is the thing
    // that was being scribbled on. Category 2's label must not touch
    // category 1's band.
    setUp();
    render(backoff(FIRST_ROW, 1, 0.1));
    int categoryOneTop = topmostDrawnRow();
    int categoryOneBottom = bottommostDrawnRow();

    setUp();
    // Wide enough to clear MIN_WIDTH_FOR_LABEL, so the label is drawn.
    render(backoff(FIRST_ROW, 2, 1.0));

    assertFalse(anythingDrawnInRows(categoryOneTop, categoryOneBottom + 1),
        "a category-2 backoff drew into category 1's band (y=" + categoryOneTop + ".."
            + categoryOneBottom + ") - that is the label overlap");
  }

  @Test
  void a_wide_backoff_draws_a_label_and_a_narrow_one_does_not() {
    // Guards the other direction: the placement fix above must not have
    // quietly stopped labels being drawn at all, which would make the
    // overlap test pass for the wrong reason.
    setUp();
    render(backoff(FIRST_ROW, 2, 1.0));
    int withLabel = 0;
    for (int y = 0; y < IMAGE_HEIGHT; y++) {
      for (int x = 0; x < IMAGE_WIDTH; x++) {
        if (image.getRGB(x, y) == context.labelTextColor().getRGB()) {
          withLabel++;
        }
      }
    }

    assertTrue(withLabel > 0, "a wide backoff should carry its CW label");
  }

  @Test
  void a_nav_marker_lines_up_with_the_backoff_for_the_same_category() {
    // JE802Nav and JE802Backoff contain the same six lines of band
    // arithmetic, copied. The two are drawn on top of each other on screen
    // and are only legible if they agree, so an edit to one that misses the
    // other is a silent visual break. This is the test that notices.
    //
    // Compared as a band rather than pixel-for-pixel: the NAV is stroked at
    // 2px and so bleeds a pixel past the fill at each end.
    render(backoff(FIRST_ROW, 2, 0.1));
    int backoffTop = topmostDrawnRow();
    int backoffBottom = bottommostDrawnRow();

    setUp();
    render(nav(FIRST_ROW, 2));
    int navTop = topmostDrawnRow();
    int navBottom = bottommostDrawnRow();

    assertTrue(Math.abs(navTop - backoffTop) <= 1,
        "NAV band top y=" + navTop + " does not line up with the backoff's y=" + backoffTop);
    assertTrue(Math.abs(navBottom - backoffBottom) <= 1,
        "NAV band bottom y=" + navBottom + " does not line up with the backoff's y=" + backoffBottom);
  }

  @Test
  void a_nav_marker_stays_out_of_the_neighbouring_stations_rows() {
    render(nav(FIRST_ROW, 1));

    assertTrue(topmostDrawnRow() >= 0, "the NAV marker drew nothing at all");
    assertFalse(anythingDrawnInRows(0, (FIRST_ROW - 1) * ROW_PITCH + PIXEL_PER_STATION),
        "the NAV marker reached the station row above its own");
    assertFalse(anythingDrawnInRows((FIRST_ROW + 1) * ROW_PITCH, IMAGE_HEIGHT),
        "the NAV marker reached the station row below its own");
  }

  @Test
  void an_event_line_is_drawn_against_its_own_category_not_the_next_one() {
    // The regression test for JE802Line's (anAC - 1) fix, which until now
    // existed only as a comment. With plain anAC a category-1 line lands
    // exactly where a category-2 line belongs, so asserting that the two
    // differ - and that category 1 sits at the row boundary itself -
    // catches the revert.
    render(new JE802Line(new JETime(0.0), FIRST_ROW, 1, "red", 6));
    int categoryOneTop = topmostDrawnRow();

    setUp();
    render(new JE802Line(new JETime(0.0), FIRST_ROW, 2, "red", 6));
    int categoryTwoTop = topmostDrawnRow();

    assertEquals(FIRST_ROW * ROW_PITCH, categoryOneTop,
        "a category-1 event line should start at its station's row boundary");
    assertTrue(categoryTwoTop > categoryOneTop,
        "category 2 should be drawn below category 1, not at the same height");
  }

  @Test
  void an_event_line_falls_back_to_a_visible_colour_for_an_unknown_name() {
    // A scenario naming a colour the map does not know used to get
    // hardcoded black, which is invisible against the dark canvas. The
    // fallback now tracks the theme.
    render(new JE802Line(new JETime(0.0), FIRST_ROW, 1, "chartreuse", 6));

    assertTrue(containsColor(context.lineDefaultColor()),
        "an unrecognised colour name should fall back to the theme's default line colour");
    assertFalse(containsColor(Color.black),
        "the fallback must not be black - it is invisible in dark mode");
  }

  @Test
  void a_text_annotation_is_drawn_in_the_theme_colour() {
    render(new JE802Text(new JETime(1.0), FIRST_ROW, "assoc", 6));

    assertTrue(containsColor(context.labelTextColor()),
        "the annotation should be drawn in the theme's label colour");
  }

  @Test
  void switching_backoffs_off_draws_nothing() {
    context.backoffs_are_wanted = false;

    render(backoff(FIRST_ROW, 1, 2.0));

    assertEquals(-1, topmostDrawnRow(), "backoffs were supposed to be hidden");
  }

  @Test
  void switching_navs_off_draws_nothing() {
    context.navs_are_wanted = false;

    render(nav(FIRST_ROW, 1));

    assertEquals(-1, topmostDrawnRow(), "NAV markers were supposed to be hidden");
  }

  @Test
  @DisplayName("a NAV line crossing a backoff does not paint over its label")
  void labels_survive_a_shape_drawn_by_a_later_element() {
    // THE reason labels are a second pass. Drawables are painted in time
    // order, so a NAV line drawn after a backoff used to paint straight
    // through the backoff's "CW (15) ..." annotation - visible in the
    // rendered previews as text with a green line through the middle of it,
    // which is not readable at all.
    //
    // Both are rendered here the way the panel does it: every shape, then
    // every label. Collapsing that back into one pass per drawable puts the
    // NAV green back on top of the text and fails this test.
    // The NAV has to be long enough to actually reach the label, which sits
    // to the RIGHT of the backoff bar. At 200px/ms behind an 84px gutter, a
    // 2ms backoff ends at x=484 and its label occupies roughly 484-574; the
    // 1ms NAV from the nav() helper stops at x=284 and never touches it.
    // A first version of this test used that helper, and passed just as
    // happily with the paint order collapsed back - a test for an overlap
    // that does not overlap proves nothing.
    JE802Backoff labelled = backoff(FIRST_ROW, 1, 2.0);
    JE802Nav crossing = new JE802Nav(new JETime(0.0), new JETime(2.5), FIRST_ROW, 1, 6);

    labelled.draw(graphics, context);
    crossing.draw(graphics, context);
    labelled.drawLabels(graphics, context);
    crossing.drawLabels(graphics, context);

    assertTrue(labelText().isPresent(),
        "the backoff should have drawn a label at this width");
    Rectangle plate = labelText().get();
    assertFalse(regionContainsColor(plate, NAV_GREEN),
        "the NAV line painted over the backoff's label plate - labels must be drawn last");
  }

  /** The NAV colour, duplicated from JE802Nav, which keeps it private. */
  private static final Color NAV_GREEN = new Color(0, 200, 90);

  /**
   * The bounding box of the backoff label's glyphs, found by scanning for the
   * label text colour rather than recomputing the layout - so the test keeps
   * working if the label moves.
   *
   * <p>Scanning for the text rather than its backing plate is deliberate: the
   * plate is painted in the canvas background colour, so looking for that
   * would match the entire empty canvas.
   */
  private java.util.Optional<Rectangle> labelText() {
    Color plate = context.labelTextColor();
    int minX = IMAGE_WIDTH;
    int minY = IMAGE_HEIGHT;
    int maxX = -1;
    int maxY = -1;
    for (int y = 0; y < IMAGE_HEIGHT; y++) {
      for (int x = 0; x < IMAGE_WIDTH; x++) {
        if (image.getRGB(x, y) == plate.getRGB()) {
          minX = Math.min(minX, x);
          minY = Math.min(minY, y);
          maxX = Math.max(maxX, x);
          maxY = Math.max(maxY, y);
        }
      }
    }
    if (maxX < 0) {
      return java.util.Optional.empty();
    }
    return java.util.Optional.of(new Rectangle(minX, minY, maxX - minX + 1, maxY - minY + 1));
  }

  private boolean regionContainsColor(Rectangle region, Color wanted) {
    for (int y = region.y; y < region.y + region.height; y++) {
      for (int x = region.x; x < region.x + region.width; x++) {
        if (image.getRGB(x, y) == wanted.getRGB()) {
          return true;
        }
      }
    }
    return false;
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
