package gui;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

import javax.imageio.ImageIO;
import javax.swing.JScrollBar;

import kernel.JETime;

/**
 * Renders the packet timeline to PNG files without opening a window.
 *
 * <p>Run it with {@code ./gradlew :engine:renderPreview}; the images land in
 * {@code build/preview/}.
 *
 * <p><b>Why this exists.</b> The timeline is the part of Jemula a student
 * actually looks at, and it is the one part nothing could inspect. Every
 * scenario the golden-master harness runs sets {@code showGui="false"}, so
 * the harness cannot execute a single line of this package; and the only
 * other way to see the GUI is to launch it and look, which needs a display,
 * a person, and a scenario long enough to be worth watching. Every visual
 * defect fixed in this package so far - labels overflowing their boxes, text
 * coloured against the wrong background, channel colours that were
 * indistinguishable, a light-mode canvas with dark-mode furniture on it -
 * was found by a human squinting at a screenshot.
 *
 * <p>A PNG is reviewable in a diff, attachable to a bug report, and costs a
 * second to produce. It is not a test and asserts nothing: the rendering
 * tests next door do that. This is for the judgements only an eye can make.
 *
 * <p>The scene below is synthetic on purpose - a handful of stations with a
 * deliberately awkward mix of element types and widths, sized so that the
 * things that have historically gone wrong are all on screen at once:
 * frames too narrow for labels next to frames wide enough for all of them,
 * backoff bars overlapping frames, NAV markers, and both themes.
 */
public final class JE802TimelinePreview {

  private static final int WIDTH_PX = 1200;
  private static final int HEIGHT_PX = 260;

  private JE802TimelinePreview() {
  }

  public static void main(String[] args) throws IOException {
    File outputDir = new File(args.length > 0 ? args[0] : "build/preview");
    if (!outputDir.isDirectory() && !outputDir.mkdirs()) {
      throw new IOException("could not create output directory " + outputDir);
    }

    write(render(true), new File(outputDir, "timeline-dark.png"));
    write(render(false), new File(outputDir, "timeline-light.png"));
    write(renderZoomedOut(), new File(outputDir, "timeline-zoomed-out.png"));

    System.out.println("Wrote timeline previews to " + outputDir.getAbsolutePath());
  }

  /** Simulated milliseconds covered by one round of the sample exchange. */
  private static final double CYCLE_MS = 3.0;

  /**
   * One round of the sample exchange, offset by {@code t0} milliseconds.
   *
   * <p>Extracted so the zoomed-out preview can repeat it. The element mix is
   * the point and is unchanged: station 1 sends two long data frames, station
   * 2 answers each with an ACK too narrow for a label - that gap between
   * "wide enough" and "not" is where the overlapping-text bug used to live -
   * a third station on a different RF channel shows the palette separating
   * channels rather than blending them, and backoff bars and NAV markers
   * cover the remaining element types.
   */
  private static void addCycle(JE802GuiTimePanel panel, double t0) {
    panel.addFrame(new JETime(t0 + 0.10), new JETime(0.85), 6, 1, "data 1500B", "54 Mb/s", "DA:2", 6);
    panel.addFrame(new JETime(t0 + 1.00), new JETime(0.06), 6, 2, "ack", "6 Mb/s", "DA:1", 6);
    panel.addFrame(new JETime(t0 + 1.30), new JETime(0.70), 6, 1, "data 1500B", "54 Mb/s", "DA:2", 6);
    panel.addFrame(new JETime(t0 + 2.05), new JETime(0.06), 6, 2, "ack", "6 Mb/s", "DA:1", 6);

    panel.addFrame(new JETime(t0 + 0.30), new JETime(0.45), 11, 3, "data 512B", "24 Mb/s", "DA:1", 6);
    panel.addFrame(new JETime(t0 + 2.20), new JETime(0.55), 11, 3, "data 512B", "24 Mb/s", "DA:1", 6);

    panel.addBackoff(new JETime(t0 + 1.06), new JETime(0.22), 2, 1, "CW", 15, new JETime(0.30), 6);
    panel.addBackoff(new JETime(t0 + 1.06), new JETime(0.12), 2, 2, "CW", 7, new JETime(0.30), 6);
    panel.addBackoff(new JETime(t0 + 2.11), new JETime(0.18), 3, 1, "CW", 31, new JETime(0.40), 6);
    panel.addNav(new JETime(t0 + 0.95), new JETime(0.60), 2, 1, 6);
    panel.addNav(new JETime(t0 + 2.00), new JETime(0.50), 3, 1, 6);
  }

  /** A panel holding the sample scene, laid out but never shown. */
  private static JE802GuiTimePanel scene() {
    JE802GuiTimePanel panel = new JE802GuiTimePanel(new JScrollBar());
    addCycle(panel, 0.0);

    JE802GuiContext context = panel.getGuiContext();
    context.thePanel_min_ms = 0.0;
    context.thePanel_max_ms = 3.0;
    context.thePixel_per_ms = WIDTH_PX / 3.0;

    // Sized last: registering a station calls setSize() on the panel to grow
    // it a row, so sizing first would be undone by the addXxx calls above.
    // Double buffering off because nothing here goes through repaint() - we
    // hand paint() a Graphics of our own.
    panel.setDoubleBuffered(false);
    panel.setSize(WIDTH_PX, HEIGHT_PX);
    panel.doLayout();
    return panel;
  }

  private static BufferedImage render(boolean darkMode) {
    JE802GuiTimePanel panel = scene();
    if (panel.isDarkMode() != darkMode) {
      panel.toggleDarkMode();
    }
    return paint(panel);
  }

  /**
   * The same elements at a zoom low enough that labels are suppressed - the
   * state a user is in for most of a real run, and where "unreadable when
   * zoomed out" complaints come from.
   *
   * <p><b>This repeats the exchange across the whole visible axis rather than
   * rendering the three-millisecond scene.</b> It used to do the latter, and
   * the result was a preview that answered nothing: at 15 px/ms the canvas
   * shows 80 ms, so 2.75 ms of content sat in the leftmost 41 pixels and
   * <em>97% of the image was empty background</em>. The file exists to show
   * how elements degrade when they get small and crowded, and one can only
   * see that if they are in fact crowded - a nearly-blank canvas looks fine
   * however badly the renderer handles density.
   *
   * <p>The dark and light previews still render the single cycle: those are
   * reviewed for detail at a zoom where every label is drawn, and filling
   * them would defeat that purpose just as emptying this one did.
   */
  private static BufferedImage renderZoomedOut() {
    JE802GuiTimePanel panel = new JE802GuiTimePanel(new JScrollBar());
    JE802GuiContext context = panel.getGuiContext();
    context.thePixel_per_ms = 15;
    context.thePanel_min_ms = 0.0;
    context.thePanel_max_ms = context.visibleWidth_ms();
    for (double t0 = 0.0; t0 < context.thePanel_max_ms; t0 += CYCLE_MS) {
      addCycle(panel, t0);
    }
    // Re-asserted after the addXxx calls: registering a station calls
    // setSize() on the panel, which recomputes the context from the new
    // panel width and would otherwise undo the zoom set above.
    context.thePixel_per_ms = 15;
    context.thePanel_min_ms = 0.0;
    context.thePanel_max_ms = context.visibleWidth_ms();
    panel.setDoubleBuffered(false);
    panel.setSize(WIDTH_PX, HEIGHT_PX);
    panel.doLayout();
    return paint(panel);
  }

  private static BufferedImage paint(JE802GuiTimePanel panel) {
    BufferedImage image = new BufferedImage(WIDTH_PX, HEIGHT_PX, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = image.createGraphics();
    // The panel paints its own background only once Swing has realized it;
    // fill it here so the PNG shows the theme rather than an empty black
    // raster behind whatever the drawables put down.
    g.setColor(panel.getGuiContext().canvasBackground());
    g.fillRect(0, 0, WIDTH_PX, HEIGHT_PX);
    panel.paint(g);
    g.dispose();
    return image;
  }

  private static void write(BufferedImage image, File target) throws IOException {
    if (!ImageIO.write(image, "png", target)) {
      throw new IOException("no PNG writer available for " + target);
    }
  }
}
