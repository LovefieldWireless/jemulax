/*
 * 
 * This is Jemula.
 *
 *    Copyright (c) 2009 Stefan Mangold, Fabian Dreier, Stefan Schmid
 *    All rights reserved. Urheberrechtlich geschuetzt.
 *    
 *    Redistribution and use in source and binary forms, with or without modification,
 *    are permitted provided that the following conditions are met:
 *    
 *      Redistributions of source code must retain the above copyright notice,
 *      this list of conditions and the following disclaimer. 
 *    
 *      Redistributions in binary form must reproduce the above copyright notice,
 *      this list of conditions and the following disclaimer in the documentation and/or
 *      other materials provided with the distribution. 
 *    
 *      Neither the name of any affiliation of Stefan Mangold nor the names of its contributors
 *      may be used to endorse or promote products derived from this software without
 *      specific prior written permission. 
 *    
 *    THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY
 *    EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES
 *    OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED.
 *    IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT,
 *    INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING,
 *    BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA,
 *    OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
 *    WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 *    ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY
 *    OF SUCH DAMAGE.
 *    
 */

package gui;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.AdjustmentListener;
import java.awt.event.KeyEvent;
import java.awt.event.KeyListener;
import java.awt.event.MouseEvent;
import java.awt.event.MouseListener;
import java.awt.event.MouseMotionListener;
import java.awt.event.MouseWheelEvent;
import java.awt.event.MouseWheelListener;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.swing.JPanel;
import javax.swing.JScrollBar;
import javax.swing.SwingUtilities;

import kernel.JETime;

/**
 * The packet-timeline canvas: one horizontal lane per station, with time
 * running left to right, showing each transmitted frame, backoff countdown
 * and NAV period as it happened.
 *
 * <p>Two things are worth knowing before changing anything here.
 *
 * <p><b>It is written to from the simulation thread.</b> The engine calls
 * {@code addFrame}/{@code addBackoff}/{@code addNav}/{@code addText} directly
 * from {@link kernel.JEEventScheduler}'s event loop as the simulation runs,
 * not from the Swing event dispatch thread, while the EDT reads the same
 * collections to paint. {@link #timelineLock} guards them: every mutator
 * holds it, and {@link #redraw} holds it only long enough to copy what is on
 * screen, then draws without it. The
 * drawables themselves are shared by reference: {@code changeFrameWidth}
 * can replace a frame's duration while a paint is drawing that frame, which
 * may then show the width it had before. Nothing can fail from it, and the
 * next paint shows the new width.
 *
 * <p>Nothing that takes one of Swing's own locks may run while holding it.
 * Painting reaches {@link #redraw} from {@code JComponent.paintChildren},
 * which already holds the AWT tree lock, so a paint takes the tree lock
 * first and the timeline lock second. A mutator that resized the panel
 * ({@code setSize} takes the tree lock) while holding the timeline lock took
 * them the other way round, and the two threads deadlocked: GUI runs hung at
 * startup, when every station registers while the window is first painted.
 * So a new lane's resize is posted to the event dispatch thread (see
 * {@link #getVerticalPosition}), and {@code repaint()} is called after the
 * lock is released. Painting under the lock had a second cost: the
 * simulation thread waited for each paint to finish before it could record
 * the next element, and with a full timeline that slowed GUI runs to a
 * crawl.
 *
 * <p>Before the lock existed, only {@code drawGrid} was
 * {@code synchronized} - and {@code drawGrid} touches none of the shared
 * state. So {@code drawableList}, {@code verticalPositionMap} and
 * {@code indexMap} were genuinely racing, and a
 * {@code ConcurrentModificationException} during a repaint (killing the
 * timeline for the rest of the run) was a live possibility rather than a
 * theoretical one.
 *
 * <p>Everything the engine adds arrives at the current simulation time, so
 * in time order, which the millisecond index relies on (see
 * {@link #updateIndexMap}).
 *
 * <p><b>The view state lives in {@link JE802GuiContext}, not here.</b> Pan
 * and zoom are stored there and mutated through named operations on that
 * class ({@code zoomIn}, {@code panByPixels}, {@code clampToStartOfTime},
 * ...). That split is deliberate and was the fix for a whole family of bugs:
 * the same pan/zoom arithmetic used to be hand-written at each of the six
 * input handlers below (keyboard, Ctrl+wheel, plain wheel, click, drag) and
 * the copies had drifted apart - the wheel zoomed backwards, only some paths
 * clamped at time zero, only some kept the scrollbar in step, and zoom-out
 * silently stopped working below 3 px/ms. This class should translate input
 * events into those named operations and then repaint; it should not do the
 * arithmetic itself.
 *
 * <p>Rendering delegates to {@link JE802Drawable} subclasses, each of which
 * draws itself from the shared {@link java.awt.Graphics} object. That
 * sharing has caused several real bugs: a drawable that changed the font and
 * did not put it back left every later element in the same repaint rendering
 * in the wrong typeface.
 *
 * <p>The convention that emerged is narrower than "restore everything", and
 * it is worth stating precisely rather than aspirationally:
 * <ul>
 *   <li><b>Font and stroke must be saved and restored</b> by whoever changes
 *       them ({@link JE802Frame} and {@link JE802Backoff} restore the font,
 *       {@link JE802Nav} the stroke), because nothing else sets them and a
 *       leaked value silently affects unrelated elements.</li>
 *   <li><b>Color is deliberately not restored anywhere.</b> Every drawable,
 *       and every branch of {@link #drawGrid}, sets the color it wants
 *       immediately before each drawing call, so a leaked color cannot
 *       affect anything. Adding a draw call that relies on an inherited
 *       color would break that, so don't.</li>
 * </ul>
 */
@SuppressWarnings("serial")
public class JE802GuiTimePanel extends JPanel implements KeyListener, MouseWheelListener, MouseListener, MouseMotionListener {

	/**
	 * Guards the timeline data the simulation thread writes and painting
	 * reads: {@link #drawableList}, {@link #indexMap}, {@link #lastTime},
	 * {@link #verticalPositionMap}, {@link #channels} and the fields that
	 * only change with them. A private object rather than the panel itself,
	 * because AWT synchronizes on the component for its own bookkeeping.
	 * Package-private for the concurrency test.
	 */
	final Object timelineLock = new Object();

	private Map<Integer, Integer> indexMap;

	private int lastTime = 0;

	/**
	 * The longest duration of any drawable added so far, in milliseconds.
	 *
	 * <p>{@link #redraw} selects what to paint from an index keyed on each
	 * drawable's <em>start</em> time, so an element whose start has scrolled
	 * off the left edge is skipped no matter how far its duration carries it
	 * into the visible window. The lookback below has to be at least this
	 * wide or wide elements pop out of existence the moment their leading
	 * edge leaves the viewport - while the user is still looking at the
	 * middle of them.
	 */
	private double longestDrawableDuration_ms = 0.0;

	private JE802GuiContext guiContext;

	private List<JE802Drawable> drawableList;

	private int lastStart = 0;

	private int lastEnd = -1;

	private JScrollBar scrollbar;

	private List<Integer> channels;

	private int currentChannel = 0;

	private int nextChannelIndex = 0;

	private int frameDrawingState = 0;

	private Map<Integer,Integer> verticalPositionMap;

	// Click-and-drag panning (additive alongside the existing keyboard/wheel/
	// click navigation - see mousePressed/mouseDragged/mouseReleased below).
	// dragStartX/dragStartPanelMinMs snapshot the state at mouse-down so drag
	// deltas are computed from a fixed origin, not accumulated incrementally
	// (which would drift with mouse-move-event granularity). wasDragged
	// distinguishes an actual drag from a plain click, so mouseReleased's
	// existing left/right-click zoom-and-recenter behavior still fires
	// exactly as before for a click that didn't move the mouse.
	private int dragStartX;

	private double dragStartPanelMinMs;

	private boolean wasDragged;

	private static final int DRAG_THRESHOLD_PX = 3;

	/** How far one keyboard pan step ('y' / '<') moves the view, in pixels. */
	private static final double KEYBOARD_PAN_PIXELS = 40.0;

	/** How far one mouse-wheel notch pans the view, in pixels. */
	private static final double WHEEL_PAN_PIXELS = 40.0;

	/** Click-to-zoom steps by a bigger factor than the wheel's finer notch. */
	private static final double CLICK_ZOOM_FACTOR = 2.0;

	public JE802GuiTimePanel(JScrollBar scrollbar) {

		super();

		this.scrollbar = scrollbar;
		this.indexMap = new HashMap<>();
		this.drawableList = new ArrayList<>();
		this.channels = new ArrayList<>();
		this.channels.add(0);

		this.indexMap.put(0, 0);

		this.verticalPositionMap = new HashMap<>();

		guiContext = new JE802GuiContext();
		guiContext.thePanel_min_ms = 0.0;
		guiContext.thePixel_per_Station = 50;
		guiContext.thePixel_between_Stations = 10;
		guiContext.thePixel_per_ms = 10;
		guiContext.thePixel_per_ms_MAX = 100000;
		guiContext.thePixel_per_ms_MIN = .00000001;
		// Frame/backoff text labels (ms/Mbit/DA/Data/...) only draw once zoomed
		// in past this threshold. Was 1500, then 100 - both still much
		// higher than needed now that JE802Frame/JE802Backoff separately
		// gate their own label drawing on the frame's actual pixel width
		// (see MIN_WIDTH_FOR_ANY_LABEL), which is what was actually causing
		// overlapping/illegible text, not the zoom level itself. With that
		// fixed, labels can appear at a much more zoomed-out level without
		// colliding.
		guiContext.thePixel_per_ms_LABELS = 20;
		guiContext.thePanel_max_ms = guiContext.thePanel_min_ms
				+ JE802GuiContext.plotWidthPx(1200) / guiContext.thePixel_per_ms;
		guiContext.backoffs_are_wanted = true;
		guiContext.navs_are_wanted = true;
		guiContext.frames_are_wanted = true;
		guiContext.frame_lines_are_wanted = true;
		guiContext.only_fill_frames = false;

		// Paint our own canvas to match the theme we are about to draw in.
		// JE802Gui already does this from the outside right after
		// constructing us, and toggleDarkMode() does it on every later
		// switch - but until now the panel itself did not, so anything that
		// built one directly got dark-theme grid lines, labels and frame
		// outlines on Swing's default light-grey JPanel background. That is
		// the "half of it is dark, half of it is light" look, and the only
		// reason the application never showed it is that JE802Gui happened
		// to patch it up one line later.
		this.setBackground(guiContext.canvasBackground());
	}

	private void redraw(Graphics g) {
		Graphics2D g2 = (Graphics2D) g;
		g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);

		// Everything that represents simulated time is clipped to the plot
		// area, so the station-name gutter down the left stays clear no
		// matter what a drawable computes for itself.
		//
		// Reserving the gutter in timeToPixel() alone is not enough: that
		// only places an element's *start*. An element that began before the
		// current view - a long frame straddling the left edge, which is the
		// normal case after scrolling - gets a negative x and then fills
		// rightwards straight across the gutter. Clipping here makes the
		// reservation structural rather than something each of the five
		// drawables has to remember to respect.
		java.awt.Shape originalClip = g.getClip();
		g.clipRect(JE802GuiContext.LEFT_GUTTER_PX, 0,
				Math.max(0, this.getWidth() - JE802GuiContext.LEFT_GUTTER_PX), this.getHeight());

		// The grid first: it sets thePanel_max_ms from the current width, which
		// the visible range below depends on.
		this.drawGrid(g);

		// Copy what is on screen under the lock, then draw without it. Holding
		// the lock for the whole paint blocked every simulation-thread write
		// until the paint finished, and with a full timeline a paint takes
		// long enough that GUI runs crawled.
		final List<JE802Drawable> visible;
		final Map<Integer, Integer> lanes;
		synchronized (this.timelineLock) {
			visible = this.visibleDrawables();
			lanes = new HashMap<>(this.verticalPositionMap);
		}
		drawDrawables(g, visible);

		// Back to the full component: the chips live in the gutter the clip
		// above excluded, so they must be drawn outside it.
		g.setClip(originalClip);

		Font originalStationFont = g.getFont();
		g.setFont(new Font(JE802GuiContext.UI_FONT_FAMILY, Font.BOLD, 11));

		// draw station labels - a small rounded "chip" rather than the old
		// plain white-fill/black-border box. Uses the toolbar's accent blue
		// (not a dark fill) because the timeline background is now dark
		// too - a dark-on-dark chip would have disappeared.
		for (Integer stationNumber : lanes.keySet()) {
			int verticalPos = lanes.get(stationNumber);
			int y = 82 + ((verticalPos-1) * (this.guiContext.thePixel_between_Stations + this.guiContext.thePixel_per_Station));
			g2.setColor(new Color(66, 133, 244));
			g2.fillRoundRect(0, y, 78, 19, 6, 6);
			g2.setColor(Color.white);
			g2.drawString("Station " + stationNumber, 6, y + 13);
		}
		g.setFont(originalStationFont);
	}

	/**
	 * Keeps the view from scrolling to negative simulated time - nothing ever
	 * happens before 0ms, so panning/zooming past it just shows empty space
	 * with no way to tell you've gone "too far left." Clamps
	 * {@code thePanel_min_ms} to 0 and slides {@code thePanel_max_ms} along
	 * with it so the visible time window's width (i.e. current zoom level)
	 * is preserved.
	 */
	private void clampPanelMinTime() {
		if (this.guiContext.clampToStartOfTime()) {
			syncScrollbarToView();
		}
	}

	/**
	 * Pushes the current view position onto the scrollbar without letting
	 * that write echo back as a user-initiated scroll event.
	 *
	 * <p>Every pan/zoom path needs this, and forgetting it was a recurring
	 * bug: the thumb would be left where the pre-clamp (or pre-drag) value
	 * put it, so the next real scrollbar drag computed its delta from a
	 * stale origin and the timeline jumped.
	 */
	private void syncScrollbarToView() {
		AdjustmentListener[] listeners = this.scrollbar.getAdjustmentListeners();
		for (AdjustmentListener l : listeners) {
			this.scrollbar.removeAdjustmentListener(l);
		}
		this.scrollbar.setValue(this.guiContext.thePanel_min_ms.intValue());
		for (AdjustmentListener l : listeners) {
			this.scrollbar.addAdjustmentListener(l);
		}
	}

	/** One place for "the view changed": resync the scrollbar and repaint. */
	private void viewChanged() {
		syncScrollbarToView();
		this.repaint();
	}

	/** For external callers (JE802Gui's scrollbar listener) that mutate thePanel_min_ms/max_ms directly. */
	public void clampPanelMinTimeAndRepaint() {
		this.clampPanelMinTime();
		this.repaint();
	}

	public void setupStation(int number) {
		this.getVerticalPosition(number);
	}

	private void drawGrid(Graphics g) {
		if (this.isVisible()) {
			if (g != null) {
				// Only the plot area carries time; the gutter down the left is
				// reserved for the station chips. Using the full component
				// width here would overstate the visible window by a gutter's
				// worth of milliseconds and drift the grid out of step with
				// the drawables.
				this.guiContext.thePanel_max_ms = this.guiContext.thePanel_min_ms
						+ JE802GuiContext.plotWidthPx(this.getWidth()) / this.guiContext.thePixel_per_ms;
				// Below this zoom level every drawing branch in the loop is
				// gated off (they all require thePixel_per_ms > 0.2), so the
				// loop would spin producing nothing. Bail out before it.
				//
				// This is not a micro-optimization, it is a hang fix. The
				// zoom floor is 1e-8 px/ms, at which the visible window spans
				// ~1.2e11 ms; even at the coarsest 100ms step that is over a
				// billion iterations of dead work on the event dispatch
				// thread. An earlier attempt scaled the step by zoom band and
				// claimed to bound the iteration count "regardless of how
				// wide the visible time window is" - it did not, because the
				// window grows without bound while the step stops coarsening
				// at 100ms.
				if (this.guiContext.thePixel_per_ms <= 0.2) {
					return;
				}
				// Save the original font so the shared Graphics context is restored
				// exactly, rather than drifting smaller on every repaint (the old
				// code derived each new size from the already-shrunk current font).
				Font originalFont = g.getFont();
				int baseSize = originalFont.getSize();
				g.setFont(new Font(JE802GuiContext.UI_FONT_FAMILY, Font.BOLD, baseSize - 2));
				// Step size tracks the finest branch that can actually fire at
				// the current zoom, so we never iterate at a granularity whose
				// output would be discarded anyway.
				double gridStep = 0.1;
				if (this.guiContext.thePixel_per_ms <= 2) {
					gridStep = 10.0;
				} else if (this.guiContext.thePixel_per_ms <= 20) {
					gridStep = 1.0;
				}
				double gridStart = Math.ceil(this.guiContext.thePanel_max_ms / gridStep) * gridStep;
				// Every branch below needs the same two numbers - where this
				// gridline sits horizontally, and where its label sits. They
				// used to be spelled out inline twelve times over, each one a
				// separate chance to get the sign or an operand wrong; now
				// they route through the same timeToPixel() the drawables use.
				final int gridLabelInset = 4;
				final int gridLabelBaselineY = 16;
				for (double grid = gridStart; grid > this.guiContext.thePanel_min_ms; grid = grid - gridStep) {
					drawGridLine(g, grid, baseSize, gridLabelInset, gridLabelBaselineY);
				}
				g.setFont(originalFont);
			}
		}
	}



	/**
	 * The drawables that fall inside the visible time window, in time order,
	 * restricted to the channel being shown. Called with {@link #timelineLock}
	 * held; the list it returns is a copy, so it can be drawn without it.
	 *
	 * <p>Which ones those are is a lookup, not a scan: {@link #indexMap}
	 * maps each millisecond to the drawable index that was current then,
	 * so painting starts near the right place without walking the whole
	 * list. The lookback below is what makes that safe for elements wider
	 * than one millisecond - see {@link #longestDrawableDuration_ms}.
	 */
	private List<JE802Drawable> visibleDrawables() {
		int[] range = visibleDrawableRange();
		List<JE802Drawable> visible = new ArrayList<>(Math.max(0, range[1] - range[0]));
		for (int i = range[0]; i < range[1]; i++) {
			JE802Drawable drawable = drawableAt(i);
			if (drawable != null) {
				visible.add(drawable);
			}
		}
		return visible;
	}

	/**
	 * Paints the given drawables.
	 *
	 * <p>Two passes: every shape, then every label. Drawables are painted in
	 * time order, so a later one paints over an earlier one - which is correct
	 * for shapes and destroys text. See JE802Drawable.drawLabels.
	 */
	private void drawDrawables(final Graphics g, final List<JE802Drawable> visible) {
		for (JE802Drawable drawable : visible) {
			drawable.draw(g, this.guiContext);
		}
		for (JE802Drawable drawable : visible) {
			drawable.drawLabels(g, this.guiContext);
		}
	}

	/**
	 * The drawable at {@code index} if it exists and is on the channel being
	 * shown, otherwise {@code null}.
	 */
	private JE802Drawable drawableAt(final int index) {
		if (index < 0 || index >= this.drawableList.size()) {
			return null;
		}
		JE802Drawable drawable = this.drawableList.get(index);
		boolean onShownChannel =
				this.currentChannel == 0 || this.currentChannel == drawable.getChannel();
		return onShownChannel ? drawable : null;
	}

	/**
	 * The slice of {@link #drawableList} that could have anything on screen,
	 * as {@code {startInclusive, endExclusive}}.
	 *
	 * <p>A lookup rather than a scan: {@link #indexMap} maps each millisecond
	 * to the drawable index current at that instant, so painting starts near
	 * the right place without walking the whole list.
	 *
	 * <p>The window is widened backwards by {@code offset} because drawables
	 * are indexed by the instant they STARTED. Without that, an element whose
	 * start has scrolled off the left edge is skipped however far its
	 * duration carries it into view - a wide frame popping out of existence
	 * while you are still looking at the middle of it. The
	 * longest-duration term is what makes the widening sufficient rather than
	 * merely generous, and it matters most when zoomed in, since the
	 * 100px-worth-of-time term shrinks as thePixel_per_ms grows.
	 *
	 * <p>{@link #lastStart}/{@link #lastEnd} carry the previous answer
	 * forward whenever the map has no entry for an edge, which happens while
	 * the simulation is still running and the map has not caught up.
	 */
	private int[] visibleDrawableRange() {
		int size = this.drawableList.size();
		Integer guiStart = (int) (Math.round(this.guiContext.thePanel_min_ms));
		Integer guiEnd = (int) (Math.round(this.guiContext.thePanel_max_ms));
		int offset = (int) Math.ceil(Math.max(100 / this.guiContext.thePixel_per_ms,
				this.longestDrawableDuration_ms));
		if (offset < 2) {
			offset = 2;
		}
		guiStart = guiStart - offset;
		guiEnd = guiEnd + offset;
		if (guiStart < 0) {
			guiStart = 0;
		}
		if (guiEnd > this.lastTime) {
			guiEnd = this.lastTime;
		}

		Integer start = 0;
		Integer end = size;
		if (this.lastEnd == -1) {
			this.lastEnd = size;
		}

		if (!this.indexMap.isEmpty()) {

			// find start and end index
			start = this.indexMap.get(guiStart);
			if (start != null) {
				start = Math.max(this.indexMap.get(guiStart) - 1, 0);
			}
			end = this.indexMap.get(guiEnd);

			if (start == null) {
				start = lastStart;
			}

			if (end == null) {
				end = lastEnd;
			}

			lastEnd = end;
			lastStart = start;

		}
		return new int[] { start, end };
	}

	/**
	 * Draws one gridline of the time ruler, at whichever resolution tier
	 * this instant belongs to.
	 *
	 * <p>Four tiers - 100ms, 10ms, 1ms, 0.1ms - each with its own zoom
	 * threshold for the line and a higher one for the label, so labels
	 * disappear before their lines do as you zoom out. First match wins:
	 * a whole hundred is drawn as a hundred, not also as a ten.
	 *
	 * <p>The tiers differ in more than their thresholds - line weight,
	 * vertical extent, and for the sub-millisecond tier the label format
	 * and font size - which is why this is a cascade rather than a table.
	 * Collapsing it into one would mean re-expressing {@code drawLine} as
	 * {@code fillRect} and vice versa, and the two differ by a pixel at
	 * the ends.
	 */
	private void drawGridLine(final Graphics g, final double grid, final int baseSize,
			final int gridLabelInset, final int gridLabelBaselineY) {
	double pixelX = this.guiContext.timeToPixel(grid);
	int x = (int) pixelX;
	// Truncate *after* adding the inset, matching the original
	// expression: for a gridline just off the left edge
	// (-4 < pixelX < 0) truncating first would shift the label
	// by a pixel.
	int labelX = (int) (pixelX + gridLabelInset);
	if (Math.abs(Math.round(grid / 100.0) * 100.0 - grid) < 0.05) {
		if (this.guiContext.thePixel_per_ms > 0.2) {
			g.setColor(this.guiContext.gridLineColor());
			g.fillRect(x - 2, 5, 4, this.getHeight() - 10);
			if (this.guiContext.thePixel_per_ms > 0.6) {
				// if it fits, draw time labels
				g.setColor(this.guiContext.gridTextColor());
				g.drawString(Math.round(grid) + "ms", labelX, gridLabelBaselineY);
			}
		}
	} else if (Math.abs(Math.round(grid / 10.0) * 10.0 - grid) < 0.05) {
		if (this.guiContext.thePixel_per_ms > 2) {
			g.setColor(this.guiContext.gridLineColor());
			g.fillRect(x - 2, 5, 1, this.getHeight() - 10);
			if (this.guiContext.thePixel_per_ms > 6) {
				// if it fits, draw time labels
				g.setColor(this.guiContext.gridTextColor());
				g.drawString(Math.round(grid) + "ms", labelX, gridLabelBaselineY);
			}
		}
	} else if (Math.abs(Math.round(Double.valueOf(grid)) - Double.valueOf(grid)) < 0.05) {
		if (this.guiContext.thePixel_per_ms > 20) {
			g.setColor(this.guiContext.gridLineColor());
			g.drawLine(x, 5, x, this.getHeight() - 7);
			if (this.guiContext.thePixel_per_ms > 60) {
				// if it fits, draw time labels
				g.setColor(this.guiContext.gridTextColor());
				g.drawString(Math.round(grid) + "ms", labelX, gridLabelBaselineY);
			}
		}
	} else {
		if (this.guiContext.thePixel_per_ms > 200) {
			// if helpful, draw subgrid as well
			g.setColor(this.guiContext.gridLineColor());
			g.drawLine(x, 25, x, this.getHeight() - 27);
			if (this.guiContext.thePixel_per_ms > 600) {
				// if it fits, draw sub-millisecond time labels
				g.setColor(this.guiContext.gridTextColor());
				g.setFont(new Font(JE802GuiContext.UI_FONT_FAMILY, Font.BOLD, baseSize - 6));
				g.drawString(Math.round(grid * 100.0) / 100.0 + "ms", labelX, gridLabelBaselineY);
				g.setFont(new Font(JE802GuiContext.UI_FONT_FAMILY, Font.BOLD, baseSize - 2));
			}
		}
	}
	}

	/**
	 * Maintains the millisecond-to-drawable-index lookup {@link #redraw} uses
	 * to find where to start painting without scanning the whole list.
	 *
	 * <p><b>Memory note.</b> This stores one boxed {@code Integer -> Integer}
	 * entry for every millisecond of simulated time, including milliseconds
	 * in which nothing happened (the {@code diff > 1} loop backfills the
	 * gaps). A 100-second scenario therefore holds ~100k entries and an
	 * hour-long one ~3.6M - tens of megabytes, growing linearly with
	 * simulated duration rather than with the number of drawables.
	 *
	 * <p>Left as-is deliberately: the GUI is only ever opened for short
	 * demonstration runs (every scenario the harness executes sets
	 * {@code showGui="false"}), and replacing this with a binary search over
	 * the already time-ordered drawable list would change which index
	 * {@code redraw} starts from in the edge cases its {@code lastStart}/
	 * {@code lastEnd} fallbacks cover. That is a rendering-behaviour change
	 * with no test coverage behind it, so it needs a deliberate decision
	 * rather than an opportunistic rewrite. Worth revisiting if anyone ever
	 * wants the GUI on a long run.
	 */
	public void updateIndexMap(JETime time) {
		synchronized (this.timelineLock) {
			int aTime = (int) time.getTimeMs();
			if (aTime < this.lastTime) {
				// Out of time order: index it at the latest time instead. The
				// index can only move forward; winding lastTime back made the
				// next update re-point this stretch past everything recorded
				// since, and those drawables stopped being painted. The engine
				// always adds at the current time, so this only guards against
				// a caller that does not.
				aTime = this.lastTime;
			}
			int diff = aTime - this.lastTime;
			if (diff > 1) {
				for (int i = this.lastTime + 1; i < aTime; i++) {
					this.indexMap.put(i, this.drawableList.size() + 1);
				}
			}
			this.lastTime = aTime;
			if (aTime == 0) {
				aTime = 1;
			}
			this.indexMap.put(aTime, this.drawableList.size() + 1);
		}
	}

	public void changeFrameWidth(int index, JETime end) {
		synchronized (this.timelineLock) {
			JE802Frame frame = ((JE802Frame) this.drawableList.get(index));
			JETime start = frame.getaTime();
			JETime dur = new JETime(0.0);
			dur = end.minus(start);
			frame.setDur(dur);
			// A frame's real duration is only known once its transmission ends,
			// so this is where the longest frame in a run is usually established
			// - addFrame() only ever saw a placeholder.
			this.noteDuration(dur);
		}
	}

	/** Widens the redraw lookback if this element is the longest one yet. */
	private void noteDuration(JETime duration) {
		if (duration != null) {
			this.longestDrawableDuration_ms =
					Math.max(this.longestDrawableDuration_ms, duration.getTimeMs());
		}
	}

	@Override
	protected void paintComponent(Graphics g) {
		super.paintComponent(g);
		this.redraw(g);
	}

	public int addFrame(JETime aStart, JETime aDur, int aChannel, int aSta, String aLabel, String a2ndLabel, String destLabel, int channel) {
		int index;
		synchronized (this.timelineLock) {
			if (!this.channels.contains(channel)) {
				this.channels.add(channel);
				Collections.sort(this.channels);
			}
			this.updateIndexMap(aStart);
			this.noteDuration(aDur);
			index = this.drawableList.size();
			this.drawableList.add(new JE802Frame(aStart, aDur, aChannel, this.getVerticalPosition(aSta), aLabel, a2ndLabel, destLabel, channel));
		}
		this.repaint();
		return index;
	}

	public void addLine(JETime aTime, int aSta, int anAC, String aColor, int channel) {
		synchronized (this.timelineLock) {
			updateIndexMap(aTime);
			this.drawableList.add(new JE802Line(aTime, this.getVerticalPosition(aSta), anAC, aColor, channel));
		}
	}

	public void addNav(JETime aStart, JETime aDur, Integer aSta, Integer anAC, int channel) {
		synchronized (this.timelineLock) {
			updateIndexMap(aStart);
			this.noteDuration(aDur);
			this.drawableList.add(new JE802Nav(aStart, aDur, this.getVerticalPosition(aSta), anAC, channel));
		}
	}

	public void addBackoff(JETime aStart, JETime aDur, Integer aSta, Integer anAC, String aWindow, Integer aCW, JETime aCWTime,
			int channel) {
		synchronized (this.timelineLock) {
			updateIndexMap(aStart);
			this.noteDuration(aDur);
			// The contention-window bar can be wider than the elapsed bar, so it
			// is the one that decides how far back the scan has to reach.
			this.noteDuration(aCWTime);
			this.drawableList.add(new JE802Backoff(aStart, aDur, this.getVerticalPosition(aSta), anAC, aWindow, aCW, aCWTime, channel));
		}
	}

	public void addText(JETime aTime, Integer aSta, String aText, int channel) {
		synchronized (this.timelineLock) {
			updateIndexMap(aTime);
			this.drawableList.add(new JE802Text(aTime, this.getVerticalPosition(aSta), aText, channel));
		}
	}

	/**
	 * Hand-picked qualitative palette for per-channel frame coloring.
	 *
	 * <p>Two earlier attempts generated hues arithmetically and both failed on
	 * the channel numbers that actually occur. A linear {@code channel/max}
	 * spread packed 1/6/11 into a ~45-degree wedge. Replacing it with
	 * golden-ratio hue stepping fixed that only for <em>consecutive</em>
	 * integers - but real Wi-Fi channel plans step by 5 (2.4GHz: 1/6/11) or 4
	 * (5GHz: 36/40/44/48), and {@code frac(5 x 0.618034) = 0.090}, so the
	 * classic non-overlapping trio still landed within 32 degrees of each
	 * other. That was measured, not guessed (see JE802GuiPaletteTest).
	 *
	 * <p>A fixed palette sidesteps the whole problem: distinctness is chosen
	 * rather than emergent, the colors can be picked to be calm rather than
	 * garish (the generated ones were reported as visually "extreme"), and
	 * there is no magic constant tuned to make one particular scenario look
	 * right. Length 9 is deliberate - being coprime to both 4 and 5 means the
	 * 4-apart and 5-apart channel plans above never collide modulo the
	 * palette size.
	 */
	private static final Color[] CHANNEL_PALETTE = {
			new Color(120, 170, 214), // 0 sky
			new Color(100, 188, 178), // 1 teal
			new Color(220, 136, 150), // 2 rose
			new Color(140, 184, 116), // 3 sage
			new Color(170, 156, 214), // 4 lavender
			new Color(224, 146, 96),  // 5 coral
			new Color(216, 184, 92),  // 6 gold
			new Color(128, 134, 208), // 7 indigo
			new Color(196, 146, 200), // 8 plum
	};

	/**
	 * Color for a channel's frames. Deterministic, and defined for every
	 * {@code int} including negatives ({@link Math#floorMod} rather than
	 * {@code %}, which would yield a negative index).
	 */
	public static Color channel2color(int aChannel) {
		return CHANNEL_PALETTE[Math.floorMod(aChannel, CHANNEL_PALETTE.length)];
	}

	/**
	 * Picks black or white, whichever contrasts with the given background -
	 * for text drawn directly on top of a channel-colored frame block. That
	 * block's own brightness is independent of the light/dark canvas theme
	 * (it's keyed to the channel, via channel2color above), so using the
	 * theme's general label color there is wrong on its own terms: a light
	 * color (e.g. this project's current yellow) needs dark text even in
	 * dark mode, and a dark color would need light text even in light mode.
	 */
	public static Color contrastingTextColor(Color background) {
		// Decided by actual contrast ratio rather than by a threshold on a
		// simple weighted average of the RGB channels.
		//
		// The previous version was `0.299R + 0.587G + 0.114B > 150 ? black
		// : white`. That average ignores gamma, and it misjudges saturated
		// blues badly: the palette's indigo (128,134,208) scored 140.6 and
		// so got white text, even though black contrasts nearly twice as
		// well against it (6.24:1 versus 3.37:1). Comparing the two
		// candidates directly removes the arbitrary constant altogether and
		// is right by construction for every possible background.
		return contrastRatio(Color.black, background) >= contrastRatio(Color.white, background)
				? Color.black
				: Color.white;
	}

	/**
	 * WCAG 2.x relative luminance of a color, in [0,1].
	 *
	 * <p>Gamma-corrected, unlike a plain weighted RGB average - which is the
	 * distinction that makes {@link #contrastingTextColor} pick correctly on
	 * saturated colors.
	 */
	private static double relativeLuminance(Color c) {
		return 0.2126 * linearize(c.getRed()) + 0.7152 * linearize(c.getGreen())
				+ 0.0722 * linearize(c.getBlue());
	}

	private static double linearize(int channel8Bit) {
		double v = channel8Bit / 255.0;
		return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
	}

	/** WCAG contrast ratio between two colors: 1 (identical) to 21 (black on white). */
	private static double contrastRatio(Color a, Color b) {
		double lighter = Math.max(relativeLuminance(a), relativeLuminance(b));
		double darker = Math.min(relativeLuminance(a), relativeLuminance(b));
		return (lighter + 0.05) / (darker + 0.05);
	}


	/**
	 * The lane for a station, assigning the next free one the first time it is seen.
	 *
	 * <p>Growing the panel for a new lane is posted to the event dispatch
	 * thread rather than done here: this runs on the simulation thread with
	 * the timeline lock held, and resizing a component takes the AWT tree
	 * lock, which is the deadlock described in the class comment. Posting the
	 * event is safe under the lock. The panel sits in a scroll pane, so it
	 * only needs a new preferred size and {@code revalidate()}; the viewport's
	 * layout then sizes it.
	 */
	private int getVerticalPosition(int stationNumber) {
		synchronized (this.timelineLock) {
			Integer position = this.verticalPositionMap.get(stationNumber);
			if (position==null) {
				position = this.verticalPositionMap.size()+1;
				this.verticalPositionMap.put(stationNumber, position);
				// Lane n is drawn from n lane spacings down to about one station's
				// height below that, so the panel needs a spacing more than n
				// lanes, or the last lane cannot be scrolled fully into view.
				int height = ((position + 1) * (this.guiContext.thePixel_between_Stations + this.guiContext.thePixel_per_Station));
				SwingUtilities.invokeLater(() -> {
					this.setPreferredSize(new Dimension(0, height));
					this.revalidate();
				});
			}
			return position;
		}
	}

	// The four toggleXxx/cycleXxx methods below hold the actual logic for the
	// F/B/N/C keyboard shortcuts. Extracted to public methods (rather than left
	// inline in keyTyped) so the on-screen toggle buttons added to JE802Gui can
	// call the exact same code path as the keyboard shortcuts - one behavior,
	// two ways to trigger it, no risk of the two drifting apart.

	// Notified after any toggleXxx/cycleXxx call below changes state, so an
	// on-screen control (see JE802Gui's toolbar) showing that state stays in
	// sync no matter whether the change came from the keyboard or a click.
	private Runnable onStateChanged;

	public void setOnStateChanged(Runnable r) {
		this.onStateChanged = r;
	}

	private void notifyStateChanged() {
		if (this.onStateChanged != null) {
			this.onStateChanged.run();
		}
	}

	/** Flips the light/dark theme - the canvas itself isn't repainted via the
	 * shared JE802GuiContext colors alone, since its JPanel background is a
	 * Swing property set directly, not something drawn each frame. */
	public void toggleDarkMode() {
		this.guiContext.darkMode = !this.guiContext.darkMode;
		this.setBackground(this.guiContext.canvasBackground());
		this.repaint();
		this.notifyStateChanged();
	}

	public boolean isDarkMode() {
		return this.guiContext.darkMode;
	}

	public void toggleBackoffsWanted() {
		this.guiContext.backoffs_are_wanted = !this.guiContext.backoffs_are_wanted;
		this.repaint();
		this.notifyStateChanged();
	}

	public void toggleNavsWanted() {
		this.guiContext.navs_are_wanted = !this.guiContext.navs_are_wanted;
		this.repaint();
		this.notifyStateChanged();
	}

	/** Cycles frame drawing through 4 states: filled+outlined, filled-only, outline-only, hidden. */
	public void cycleFrameDrawingState() {
		this.frameDrawingState = (this.frameDrawingState + 1) % 4;
		switch (this.frameDrawingState) {
		case 0:
			this.guiContext.frames_are_wanted = true;
			this.guiContext.frame_lines_are_wanted = true;
			break;
		case 1:
			this.guiContext.only_fill_frames = true;
			break;
		case 2:
			this.guiContext.only_fill_frames = false;
			this.guiContext.frames_are_wanted = false;
			this.guiContext.frame_lines_are_wanted = true;
			break;
		case 3:
			this.guiContext.frames_are_wanted = false;
			this.guiContext.frame_lines_are_wanted = false;
			break;
		}
		this.repaint();
		this.notifyStateChanged();
	}

	/** Cycles the displayed channel through all channels seen so far, then back to "all channels" (0). */
	public void cycleChannel() {
		stepChannel(1);
	}

	/** Cycles the displayed channel the other way - Alt+wheel scrolled up. */
	public void cycleChannelBackwards() {
		stepChannel(-1);
	}

	/**
	 * Single implementation behind the 'C' key, the toolbar button and both
	 * Alt+wheel directions.
	 *
	 * <p>Alt+wheel used to inline its own copy of this and, unlike the other
	 * two entry points, never called {@link #notifyStateChanged()} - so
	 * switching channel with the wheel left the toolbar still showing the
	 * previous channel. That is the same "several handlers each with their
	 * own drifting copy" failure the pan/zoom consolidation removed, so it
	 * is worth keeping this in one place.
	 */
	private void stepChannel(int direction) {
		synchronized (this.timelineLock) {
			// the simulation thread adds to channels as new ones appear
			this.nextChannelIndex = Math.floorMod(this.nextChannelIndex + direction, this.channels.size());
			this.currentChannel = this.channels.get(this.nextChannelIndex);
		}
		this.repaint();
		this.notifyStateChanged();
	}

	public int getCurrentChannel() {
		return this.currentChannel;
	}

	/** @return 0=filled+outlined, 1=filled-only, 2=outline-only, 3=hidden - see cycleFrameDrawingState(). */
	public int getFrameDrawingState() {
		return this.frameDrawingState;
	}

	public boolean isBackoffsWanted() {
		return this.guiContext.backoffs_are_wanted;
	}

	public boolean isNavsWanted() {
		return this.guiContext.navs_are_wanted;
	}

	@Override
	public void keyTyped(KeyEvent evt) {
		if (evt.getKeyChar() == 'b' || evt.getKeyChar() == 'B') {
			this.toggleBackoffsWanted();
		} else if (evt.getKeyChar() == 'n' || evt.getKeyChar() == 'N') {
			this.toggleNavsWanted();
		} else if (evt.getKeyChar() == 'f' || evt.getKeyChar() == 'F') {
			this.cycleFrameDrawingState();
		} else if (evt.getKeyChar() == 'c' || evt.getKeyChar() == 'C') {
			this.cycleChannel();
		} else if (evt.getKeyChar() == 'y') {
			this.guiContext.panByPixels(KEYBOARD_PAN_PIXELS);
			this.viewChanged();
		} else if (evt.getKeyChar() == '<') {
			this.guiContext.panByPixels(-KEYBOARD_PAN_PIXELS);
			this.viewChanged();
		} else if (evt.getKeyChar() == '+' || evt.getKeyChar() == 'i' || evt.getKeyChar() == 'I') {
			this.guiContext.zoomInAboutCentre(this.getWidth());
			this.viewChanged();
		} else if (evt.getKeyChar() == '-' || evt.getKeyChar() == 'o' || evt.getKeyChar() == 'O') {
			this.guiContext.zoomOutAboutCentre(this.getWidth());
			this.viewChanged();
		}
	}

	@Override
	public void keyPressed(KeyEvent e) {
		// do nothing;

	}

	@Override
	public void keyReleased(KeyEvent e) {
		// do nothing
	}

	@Override
	public void mouseWheelMoved(MouseWheelEvent evt) {
		if (evt.isControlDown()) {
			// Zoom about the cursor. Uses the event's own coordinate, not
			// getMousePosition() - the latter returns null whenever the
			// pointer isn't directly over this component's current bounds
			// (e.g. blank JScrollPane viewport area before this panel's
			// content fills it), which threw a NullPointerException here on
			// the very first Ctrl+wheel zoom.
			double cursorTime_ms = this.guiContext.pixelToTime_ms(evt.getX());
			// getWheelRotation() is negative when the wheel is rotated up/away
			// from the user, positive when rotated down/toward the user. This
			// used to treat "down/toward" as zoom-in, which is backwards from
			// the near-universal convention (Google Maps, Chrome, ...): scroll
			// up/forward = zoom in. Flipped to match user expectation.
			if (evt.getWheelRotation() <= -1) {
				this.guiContext.zoomIn(cursorTime_ms, evt.getX(), this.getWidth());
			} else {
				this.guiContext.zoomOut(cursorTime_ms, evt.getX(), this.getWidth());
			}
		} else if (evt.isAltDown()) {
			if (evt.getWheelRotation() >= 1) {
				this.cycleChannel();
			} else {
				this.cycleChannelBackwards();
			}
		} else {
			// Plain wheel pans. The old version also pushed the scrollbar to
			// min +/- another whole step beyond where the view had actually
			// moved, leaving the thumb permanently one notch ahead of the
			// timeline; viewChanged() below syncs it to the real position.
			this.guiContext.panByPixels(
					evt.getWheelRotation() >= 1 ? WHEEL_PAN_PIXELS : -WHEEL_PAN_PIXELS);
		}
		this.viewChanged();
	}

	@Override
	public void mouseReleased(MouseEvent evt) {
		if (this.wasDragged) {
			// a drag just panned the view (see mouseDragged) - don't also
			// apply the click-to-zoom-and-recenter behavior below.
			this.wasDragged = false;
			return;
		}
		double clickedTime_ms = this.guiContext.pixelToTime_ms(evt.getX());
		// NOTE: this used to compare getModifiersEx() against the literal
		// values 16/4, which are BUTTON1_MASK/BUTTON3_MASK from the legacy,
		// non-extended getModifiers() API - meaningless for getModifiersEx(),
		// whose button bits live at completely different positions
		// (BUTTON1_DOWN_MASK=1024, BUTTON3_DOWN_MASK=4096). Neither branch
		// below could ever fire, so left/right-click-to-zoom has silently
		// done nothing (not even the recenter, which mathematically cancels
		// out when the zoom level doesn't actually change) for who knows how
		// long. Fixed with the correct, version-independent Swing helpers.
		//
		// The zoom arithmetic itself also used to round to a whole number of
		// pixels-per-ms and then truncate via intValue(), which collapsed to
		// 0 below 1 px/ms and divided by zero. It now shares the same
		// bounded, floating-point path as every other zoom control.
		if (SwingUtilities.isLeftMouseButton(evt)) {
			this.guiContext.zoomBy(CLICK_ZOOM_FACTOR, clickedTime_ms, evt.getX(), this.getWidth());
		} else if (SwingUtilities.isRightMouseButton(evt)) {
			this.guiContext.zoomBy(1.0 / CLICK_ZOOM_FACTOR, clickedTime_ms, evt.getX(), this.getWidth());
		}
		this.viewChanged();
	}

	public JE802GuiContext getGuiContext() {
		return guiContext;
	}

	@Override
	public void mouseEntered(MouseEvent e) {
		// do nothing
	}

	@Override
	public void mouseExited(MouseEvent e) {
		// do nothing
	}

	@Override
	public void mousePressed(MouseEvent e) {
		this.dragStartX = e.getX();
		this.dragStartPanelMinMs = this.guiContext.thePanel_min_ms;
		this.wasDragged = false;
	}

	@Override
	public void mouseDragged(MouseEvent e) {
		int deltaPx = e.getX() - this.dragStartX;
		if (Math.abs(deltaPx) >= DRAG_THRESHOLD_PX) {
			this.wasDragged = true;
		}
		if (this.wasDragged) {
			// Absolute from the drag origin, not incremental, so the view
			// can't drift with mouse-move event granularity.
			this.guiContext.panTo(this.dragStartPanelMinMs - deltaPx / this.guiContext.thePixel_per_ms);
			this.viewChanged();
		}
	}

	@Override
	public void mouseMoved(MouseEvent e) {
		// do nothing
	}

	@Override
	public void mouseClicked(MouseEvent e) {
		// do nothing
	}

}
