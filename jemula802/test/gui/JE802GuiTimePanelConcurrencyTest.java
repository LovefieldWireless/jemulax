package gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Composite;
import java.awt.CompositeContext;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.ColorModel;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import javax.swing.JScrollBar;
import javax.swing.SwingUtilities;

import org.junit.jupiter.api.Test;

import kernel.JETime;

/**
 * The simulation thread writes to the timeline while Swing paints it.
 *
 * <p>A paint takes the AWT tree lock ({@code JComponent.paintChildren}) and
 * then the timeline lock ({@code redraw}). The simulation thread takes the
 * timeline lock in every mutator. If a mutator then needs the tree lock - as
 * {@code setSize()} for a new station's lane did - the two threads deadlock.
 * That hung GUI runs at startup, when every station registers while the
 * window is first painted. And if a paint draws while holding the timeline
 * lock, the simulation waits for every paint.
 */
class JE802GuiTimePanelConcurrencyTest {

  @Test
  void the_simulation_thread_never_waits_for_the_awt_tree_lock() throws Exception {
    // Hold the tree lock the way a paint in progress does. Every call the
    // engine makes must still complete; one that needs the tree lock blocks
    // here, and would deadlock against a real paint. The lock is released
    // either way, so a blocked call then finishes rather than hanging the
    // tests that come after.
    JE802GuiTimePanel panel = new JE802GuiTimePanel(new JScrollBar());
    CountDownLatch finished = new CountDownLatch(1);
    Thread simulation = new Thread(() -> {
      for (int i = 1; i <= 20; i++) {
        // every call brings in stations not seen before, so each one also
        // assigns a new lane
        JETime t = new JETime((double) i);
        panel.setupStation(i);
        int frame = panel.addFrame(t, new JETime(0.5), 6, 100 + i, "data", "54 Mb/s", "DA:1", 6);
        panel.changeFrameWidth(frame, new JETime(i + 0.8));
        panel.addBackoff(t, new JETime(0.3), 200 + i, 1, "CW", 15, new JETime(0.4), 6);
        panel.addNav(t, new JETime(0.6), 300 + i, 1, 6);
        panel.addText(t, 400 + i, "tx power changed", 6);
        panel.addLine(t, 500 + i, 1, "red", 6);
      }
      finished.countDown();
    }, "simulation");
    simulation.setDaemon(true);

    boolean completed;
    String blockedAt = "";
    synchronized (panel.getTreeLock()) {
      simulation.start();
      completed = finished.await(10, TimeUnit.SECONDS);
      if (!completed) {
        blockedAt = stackOf(simulation);
      }
    }
    simulation.join(10_000);

    assertTrue(completed, "a timeline call waited for the AWT tree lock, which a paint holds:\n" + blockedAt);
  }

  @Test
  void nothing_is_drawn_while_holding_the_timeline_lock() throws Exception {
    // Every mutator on the simulation thread needs this lock, so any drawing
    // done while holding it makes the simulation wait for the paint. With a
    // full timeline that slowed GUI runs down more than tenfold.
    JE802GuiTimePanel panel = new JE802GuiTimePanel(new JScrollBar());
    for (int i = 0; i < 20; i++) {
      panel.addFrame(new JETime(1.0 + i), new JETime(0.5), 6, 1 + i % 3, "data", "54 Mb/s", "DA:2", 6);
      panel.addBackoff(new JETime(1.5 + i), new JETime(0.3), 1 + i % 3, 1, "CW", 15, new JETime(0.4), 6);
    }
    SwingUtilities.invokeAndWait(() -> { });   // let the lanes' size updates land first
    panel.setDoubleBuffered(false);
    panel.setSize(600, 200);
    panel.doLayout();

    AtomicInteger primitives = new AtomicInteger();
    AtomicInteger drawnUnderLock = new AtomicInteger();
    BufferedImage image = new BufferedImage(600, 200, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = image.createGraphics();
    // Java2D asks a custom Composite for a context on every primitive it
    // renders, which makes it a hook into each individual drawing call.
    g.setComposite(new Composite() {
      @Override
      public CompositeContext createContext(ColorModel src, ColorModel dst, RenderingHints hints) {
        primitives.incrementAndGet();
        if (Thread.holdsLock(panel.timelineLock)) {
          drawnUnderLock.incrementAndGet();
        }
        return AlphaComposite.SrcOver.createContext(src, dst, hints);
      }
    });
    panel.paint(g);
    g.dispose();

    assertTrue(containsColor(image, JE802GuiTimePanel.channel2color(6)),
        "no frame was painted, so the test proved nothing");
    assertEquals(0, drawnUnderLock.get(),
        drawnUnderLock + " of " + primitives + " drawing calls ran while holding the timeline lock");
  }

  private static String stackOf(Thread thread) {
    StringBuilder text = new StringBuilder();
    for (StackTraceElement frame : thread.getStackTrace()) {
      text.append("    at ").append(frame).append('\n');
    }
    return text.toString();
  }

  private static boolean containsColor(BufferedImage image, Color wanted) {
    for (int x = 0; x < image.getWidth(); x++) {
      for (int y = 0; y < image.getHeight(); y++) {
        if (image.getRGB(x, y) == wanted.getRGB()) {
          return true;
        }
      }
    }
    return false;
  }
}
