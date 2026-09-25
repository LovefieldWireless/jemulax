package gui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.event.MouseWheelEvent;

import javax.swing.JScrollBar;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests that the timeline's input handlers are wired to the right viewport
 * operations.
 *
 * <p>These exist because of a specific, embarrassing gap. The viewport
 * arithmetic itself is thoroughly covered by
 * {@link JE802GuiContextViewportTest} - but every one of those tests calls
 * {@code zoomIn}/{@code zoomOut}/{@code panByPixels} <em>directly</em>. None
 * of them went through {@code mouseWheelMoved}, so swapping the two zoom
 * calls inside the wheel handler left the whole suite green.
 *
 * <p>That is not a hypothetical mutation: "zooming is false way round" was
 * a real user-reported bug in this GUI, and the tests written afterwards to
 * prevent its recurrence stopped one call short of the line that had been
 * wrong. Testing the arithmetic and testing the wiring are different jobs.
 *
 * <p>The panel is Swing but needs no display: it is constructed directly
 * (never shown), and the handlers are invoked with synthetic events. The
 * build runs tests with {@code java.awt.headless=true}.
 */
class JE802GuiTimePanelInputTest {

  private static final int VIEWPORT_WIDTH_PX = 800;

  private JE802GuiTimePanel panel;

  @BeforeEach
  void setUp() {
    panel = new JE802GuiTimePanel(new JScrollBar());
    panel.setSize(VIEWPORT_WIDTH_PX, 400);
  }

  /** A wheel event on the panel; negative rotation is "away from the user". */
  private MouseWheelEvent wheel(int modifiers, int rotation, int x) {
    return new MouseWheelEvent(panel, MouseWheelEvent.MOUSE_WHEEL, System.currentTimeMillis(),
        modifiers, x, 10, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 1, rotation);
  }

  @Test
  @DisplayName("Ctrl + wheel away from the user zooms IN")
  void ctrl_wheel_up_zooms_in() {
    // The convention every map and browser uses, and the one this GUI got
    // backwards until a user reported it.
    double before = panel.getGuiContext().thePixel_per_ms;

    panel.mouseWheelMoved(wheel(java.awt.event.InputEvent.CTRL_DOWN_MASK, -1, 400));

    assertTrue(panel.getGuiContext().thePixel_per_ms > before,
        "Ctrl+wheel away from the user must zoom in, was " + before + " now "
            + panel.getGuiContext().thePixel_per_ms);
  }

  @Test
  @DisplayName("Ctrl + wheel toward the user zooms OUT")
  void ctrl_wheel_down_zooms_out() {
    double before = panel.getGuiContext().thePixel_per_ms;

    panel.mouseWheelMoved(wheel(java.awt.event.InputEvent.CTRL_DOWN_MASK, 1, 400));

    assertTrue(panel.getGuiContext().thePixel_per_ms < before,
        "Ctrl+wheel toward the user must zoom out, was " + before + " now "
            + panel.getGuiContext().thePixel_per_ms);
  }

  @Test
  void ctrl_wheel_zooms_about_the_cursor_not_the_centre() {
    // Pins the anchor argument as well as the direction: passing the wrong
    // anchor still zooms, it just lurches sideways while doing it.
    panel.getGuiContext().panTo(500.0);
    int cursorX = 200;
    double timeUnderCursor = panel.getGuiContext().pixelToTime_ms(cursorX);

    panel.mouseWheelMoved(wheel(java.awt.event.InputEvent.CTRL_DOWN_MASK, -1, cursorX));

    assertEquals(timeUnderCursor, panel.getGuiContext().pixelToTime_ms(cursorX), 1e-6,
        "the instant under the cursor must stay under the cursor");
  }

  @Test
  void a_plain_wheel_pans_rather_than_zooming() {
    double zoomBefore = panel.getGuiContext().thePixel_per_ms;
    panel.getGuiContext().panTo(500.0);
    double leftEdgeBefore = panel.getGuiContext().thePanel_min_ms;

    panel.mouseWheelMoved(wheel(0, 1, 400));

    assertEquals(zoomBefore, panel.getGuiContext().thePixel_per_ms, 1e-9,
        "a plain wheel must not change the zoom level");
    assertTrue(panel.getGuiContext().thePanel_min_ms > leftEdgeBefore,
        "wheel toward the user should pan forward in time");
  }

  @Test
  void a_plain_wheel_the_other_way_pans_backwards() {
    panel.getGuiContext().panTo(500.0);
    double leftEdgeBefore = panel.getGuiContext().thePanel_min_ms;

    panel.mouseWheelMoved(wheel(0, -1, 400));

    assertTrue(panel.getGuiContext().thePanel_min_ms < leftEdgeBefore,
        "wheel away from the user should pan backward in time");
  }

  @Test
  void panning_backwards_still_stops_at_time_zero() {
    // The handler must route through the clamping operation, not do its own
    // arithmetic - this is the wiring half of the 0ms-floor guarantee.
    panel.getGuiContext().panTo(0.0);

    for (int i = 0; i < 20; i++) {
      panel.mouseWheelMoved(wheel(0, -1, 400));
    }

    assertTrue(panel.getGuiContext().thePanel_min_ms >= 0.0,
        "view escaped to negative time: " + panel.getGuiContext().thePanel_min_ms);
  }

  @Test
  void centre_zoom_is_wired_the_same_way_as_the_wheel() {
    // This used to press 'i' and 'o' through keyTyped. Those keys are not
    // handled there any more: a KeyListener only fires for the focused
    // component, and once this window grew a scrollbar and a row of buttons
    // the focus stopped landing on the timeline, so the shortcuts silently
    // stopped working. They are InputMap bindings on the frame's root pane
    // now (JE802Gui.installKeyBindings), which these headless tests cannot
    // reach - constructing a JFrame throws HeadlessException.
    //
    // What the test was actually protecting survives unchanged: zoom has one
    // implementation rather than a copy per call site. The keys, the toolbar
    // buttons and Ctrl+wheel all reach the context methods asserted here.
    double start = panel.getGuiContext().thePixel_per_ms;

    panel.getGuiContext().zoomInAboutCentre(800);
    double afterZoomIn = panel.getGuiContext().thePixel_per_ms;
    assertTrue(afterZoomIn > start, "zooming in should raise the pixels-per-ms");

    panel.getGuiContext().zoomOutAboutCentre(800);
    assertTrue(panel.getGuiContext().thePixel_per_ms < afterZoomIn,
        "zooming out should lower it again");
  }

  @Test
  void keyTyped_no_longer_handles_shortcuts() {
    // Guards the removal rather than the arithmetic. If someone reinstates a
    // shortcut here it will work only while the timeline happens to hold
    // focus, which is the trap that made the old ones look broken.
    double zoomBefore = panel.getGuiContext().thePixel_per_ms;
    boolean backoffsBefore = panel.isBackoffsWanted();

    for (char c : new char[] {'i', 'o', 'b', 'n', 'f', 'c'}) {
      panel.keyTyped(new java.awt.event.KeyEvent(panel, java.awt.event.KeyEvent.KEY_TYPED,
          System.currentTimeMillis(), 0, java.awt.event.KeyEvent.VK_UNDEFINED, c));
    }

    assertEquals(zoomBefore, panel.getGuiContext().thePixel_per_ms, 1e-9,
        "keyTyped must no longer change the zoom");
    assertEquals(backoffsBefore, panel.isBackoffsWanted(),
        "keyTyped must no longer toggle the display options");
  }

  @Test
  void alt_wheel_cycles_the_channel_and_reports_the_change() {
    // Alt+wheel used to re-implement cycleChannel() inline and, unlike the
    // shared method, never fired the state-changed callback - so the
    // toolbar's channel label went stale. Assert the notification, which is
    // the part that regressed.
    boolean[] notified = {false};
    panel.setOnStateChanged(() -> notified[0] = true);

    panel.mouseWheelMoved(wheel(java.awt.event.InputEvent.ALT_DOWN_MASK, 1, 400));

    assertTrue(notified[0], "changing channel by Alt+wheel must notify listeners so the toolbar updates");
  }
}
