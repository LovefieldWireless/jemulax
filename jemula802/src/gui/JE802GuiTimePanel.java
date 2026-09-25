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
 * collections to paint. Every mutator and {@link #redraw} is therefore
 * {@code synchronized} on this panel.
 *
 * <p>That was not true until recently: this paragraph asserted it while
 * only {@code drawGrid} carried the keyword - and {@code drawGrid} touches
 * none of the shared state. So {@code drawableList},
 * {@code verticalPositionMap} and {@code indexMap} were genuinely racing,
 * and a {@code ConcurrentModificationException} during a repaint (killing
 * the timeline for the rest of the run) was a live possibility rather than
 * a theoretical one. A doc comment claiming a guarantee the code does not
 * provide is worse than no comment, because it stops the next reader
 * looking.
 *
 * <p>Only the live property-change annotations (see
 * {@code JE802Phy.reportPropertyChangeToGui}) go through
 * {@code SwingUtilities.invokeLater} instead.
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

	// How many NAV periods this run has produced. Drives whether the NAV
	// toolbar button is usable at all: a scenario with no station able to
	// overhear a frame addressed to someone else (two stations, one access
	// category each) creates none, and a toggle that silently does nothing
	// reads as a broken feature rather than an empty result.
	private int navCount = 0;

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
	/** Pan step for one press of a pan key - see JE802Gui.installKeyBindings(). */
	public static final double KEYBOARD_PAN_PIXELS = 40.0;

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
		// The zoom readout is a percentage, so it needs a defined 100%. That
		// is the zoom the window opens at - the only reference point a user
		// actually has - rather than the MIN/MAX clamps, which are arbitrary
		// limits nobody sees.
		guiContext.thePixel_per_ms_INITIAL = 10;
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

	private synchronized void redraw(Graphics g) {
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

		this.drawGrid(g);
		drawVisibleDrawables(g);

		// Back to the full component: the chips live in the gutter the clip
		// above excluded, so they must be drawn outside it.
		g.setClip(originalClip);

		Font originalStationFont = g.getFont();
		g.setFont(new Font(JE802GuiContext.UI_FONT_FAMILY, Font.BOLD, 11));

		// draw station labels - a small rounded "chip" rather than the old
		// plain white-fill/black-border box. Uses the toolbar's accent blue
		// (not a dark fill) because the timeline background is now dark
		// too - a dark-on-dark chip would have disappeared.
		for (Integer stationNumber : this.verticalPositionMap.keySet()) {
			int verticalPos = this.verticalPositionMap.get(stationNumber);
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

	public synchronized void setupStation(int number) {
		this.getVerticalPosition(number);
	}

	private synchronized void drawGrid(Graphics g) {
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
	 * Paints the drawables that fall inside the visible time window.
	 *
	 * <p>Which ones those are is a lookup, not a scan: {@link #indexMap}
	 * maps each millisecond to the drawable index that was current then,
	 * so painting starts near the right place without walking the whole
	 * list. The lookback below is what makes that safe for elements wider
	 * than one millisecond - see {@link #longestDrawableDuration_ms}.
	 */
	private void drawVisibleDrawables(final Graphics g) {
		int[] range = visibleDrawableRange();
		// Two passes: every shape, then every label. Drawables are painted in
		// time order, so a later one paints over an earlier one - which is
		// correct for shapes and destroys text. See JE802Drawable.drawLabels.
		for (int i = range[0]; i < range[1]; i++) {
			JE802Drawable drawable = drawableAt(i);
			if (drawable != null) {
				drawable.draw(g, this.guiContext);
			}
		}
		for (int i = range[0]; i < range[1]; i++) {
			JE802Drawable drawable = drawableAt(i);
			if (drawable != null) {
				drawable.drawLabels(g, this.guiContext);
			}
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
	public synchronized void updateIndexMap(JETime time) {
		int aTime = (int) time.getTimeMs();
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

	public synchronized void changeFrameWidth(int index, JETime end) {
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

	public synchronized int addFrame(JETime aStart, JETime aDur, int aChannel, int aSta, String aLabel, String a2ndLabel, String destLabel, int channel) {
		if (!this.channels.contains(channel)) {
			this.channels.add(channel);
			Collections.sort(this.channels);
		}
		this.updateIndexMap(aStart);
		this.noteDuration(aDur);
		int index = this.drawableList.size();
		this.drawableList.add(new JE802Frame(aStart, aDur, aChannel, this.getVerticalPosition(aSta), aLabel, a2ndLabel, destLabel, channel));
		this.repaint();
		return index;
	}

	public synchronized void addLine(JETime aTime, int aSta, int anAC, String aColor, int channel) {
		updateIndexMap(aTime);
		this.drawableList.add(new JE802Line(aTime, this.getVerticalPosition(aSta), anAC, aColor, channel));
	}

	public synchronized void addNav(JETime aStart, JETime aDur, Integer aSta, Integer anAC, int channel) {
		updateIndexMap(aStart);
		this.noteDuration(aDur);
		this.drawableList.add(new JE802Nav(aStart, aDur, this.getVerticalPosition(aSta), anAC, channel));
		this.navCount++;
		if (this.navCount == 1) {
			// First NAV of the run: the toolbar was built before the simulation
			// started, so its NAV button is still showing the "none" state and
			// has to be re-enabled now that there is something to show. Only on
			// the 0->1 edge - a scenario produces thousands of these, and
			// re-syncing the whole toolbar per NAV would be pure waste.
			//
			// invokeLater because this runs on the simulation thread while the
			// toolbar belongs to the AWT event dispatch thread (see the note in
			// JE802Phy.reportPropertyChangeToGui about that split).
			SwingUtilities.invokeLater(this::notifyStateChanged);
		}
	}

	public synchronized void addBackoff(JETime aStart, JETime aDur, Integer aSta, Integer anAC, String aWindow, Integer aCW, JETime aCWTime,
			int channel) {
		updateIndexMap(aStart);
		this.noteDuration(aDur);
		// The contention-window bar can be wider than the elapsed bar, so it
		// is the one that decides how far back the scan has to reach.
		this.noteDuration(aCWTime);
		this.drawableList.add(new JE802Backoff(aStart, aDur, this.getVerticalPosition(aSta), anAC, aWindow, aCW, aCWTime, channel));
	}

	public synchronized void addText(JETime aTime, Integer aSta, String aText, int channel) {
		updateIndexMap(aTime);
		this.drawableList.add(new JE802Text(aTime, this.getVerticalPosition(aSta), aText, channel));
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


	private synchronized int getVerticalPosition(int stationNumber) {
		Integer position = this.verticalPositionMap.get(stationNumber);
		if (position==null) {
			position = this.verticalPositionMap.size()+1;
			this.verticalPositionMap.put(stationNumber, position);
			int height = (position * (this.guiContext.thePixel_between_Stations + this.guiContext.thePixel_per_Station));
			this.setPreferredSize(new Dimension(0, height));
			this.setSize(this.getWidth(), height);
		}
		return position;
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
		if (!this.hasNavs()) {
			// Nothing to show either way. Disabling the button covers the mouse
			// path; this covers the 'n' key, which does not go through it.
			return;
		}
		this.guiContext.navs_are_wanted = !this.guiContext.navs_are_wanted;
		this.repaint();
		this.notifyStateChanged();
	}

	/** Whether this run produced any NAV periods at all - see {@link #navCount}. */
	public boolean hasNavs() {
		return this.navCount > 0;
	}

	/**
	 * Toggles frame drawing between the only two states worth having:
	 * filled+outlined, and outline-only.
	 *
	 * <p>This used to cycle four ways, and the other two were both dead
	 * ends. "Filled only" differed from "filled+outline" by a single hairline
	 * per frame - users cycled straight past it without noticing a change -
	 * and "hidden" erased the frames entirely, which on this timeline means
	 * erasing the thing the window exists to show, leaving a mostly blank
	 * canvas that reads as a broken render. Four states also meant three
	 * presses to get back to where you started. Two states is a toggle.
	 */
	public void cycleFrameDrawingState() {
		this.frameDrawingState = (this.frameDrawingState + 1) % 2;
		switch (this.frameDrawingState) {
		case 0:
			this.guiContext.frames_are_wanted = true;
			this.guiContext.frame_lines_are_wanted = true;
			this.guiContext.only_fill_frames = false;
			break;
		case 1:
			// Outline only. only_fill_frames is reset explicitly rather than
			// left over from a previous state - the old case 1 set it and
			// never cleared it on its own, so the flag's value depended on
			// which way you had cycled in.
			this.guiContext.frames_are_wanted = false;
			this.guiContext.frame_lines_are_wanted = true;
			this.guiContext.only_fill_frames = false;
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
		this.nextChannelIndex = Math.floorMod(this.nextChannelIndex + direction, this.channels.size());
		this.currentChannel = this.channels.get(this.nextChannelIndex);
		this.repaint();
		this.notifyStateChanged();
	}

	public int getCurrentChannel() {
		return this.currentChannel;
	}

	/** @return 0=filled+outlined, 1=outline-only - see cycleFrameDrawingState(). */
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
		// Deliberately empty.
		//
		// This used to carry every keyboard shortcut in the GUI: b, n, f, c
		// for the display toggles and i/o/+/- for zoom. A KeyListener only
		// ever fires for the focused component, and as this window grew
		// controls the focus stopped landing on the timeline - so the
		// shortcuts quietly stopped working while still being advertised in
		// the help text, which is worse than not having them.
		//
		// The toggles are gone (the toolbar buttons are the way to reach
		// them). Zoom and pan moved to InputMap/ActionMap bindings on the
		// frame's root pane - see JE802Gui.installKeyBindings() - which fire
		// on the focused *window* rather than the focused component, and so
		// work wherever the user last clicked.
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
		// getPreciseWheelRotation() rather than getWheelRotation(): the latter
		// returns whole wheel "clicks" as an int, which is right for a notched
		// mouse wheel but wrong for a high-resolution device. A Windows
		// precision trackpad emits a burst of small deltas, nearly all of which
		// truncate to 0 - and every branch below used to test the int against
		// >= 1 or <= -1, so a 0 silently took the negative branch. Two-finger
		// panning therefore jumped hard left no matter which way you swiped
		// (40px per event until the view clamped at 0ms), and Ctrl+trackpad
		// drifted the zoom outwards. The double-valued API reports those
		// fractional clicks, so direction survives and magnitude is usable.
		//
		// Note there is deliberately no separate Shift branch: this timeline is
		// a horizontal axis, so a plain wheel already pans left/right, and AWT
		// surfaces a horizontal trackpad swipe on Windows as a Shift-modified
		// wheel event. Letting Shift fall through to the same pan path is what
		// makes a sideways two-finger gesture do the obvious thing.
		double clicks = evt.getPreciseWheelRotation();
		if (clicks == 0.0) {
			// A pure no-op event carries no direction to act on. Acting anyway
			// is precisely the bug described above.
			return;
		}
		if (evt.isControlDown()) {
			// Zoom about the cursor. Uses the event's own coordinate, not
			// getMousePosition() - the latter returns null whenever the
			// pointer isn't directly over this component's current bounds
			// (e.g. blank JScrollPane viewport area before this panel's
			// content fills it), which threw a NullPointerException here on
			// the very first Ctrl+wheel zoom.
			double cursorTime_ms = this.guiContext.pixelToTime_ms(evt.getX());
			// Negative is "rotated up/away from the user". This used to treat
			// "down/toward" as zoom-in, which is backwards from the
			// near-universal convention (Google Maps, Chrome, ...): scroll
			// up/forward = zoom in. Flipped to match user expectation.
			if (clicks < 0.0) {
				this.guiContext.zoomIn(cursorTime_ms, evt.getX(), this.getWidth());
			} else {
				this.guiContext.zoomOut(cursorTime_ms, evt.getX(), this.getWidth());
			}
		} else if (evt.isAltDown()) {
			if (clicks > 0.0) {
				this.cycleChannel();
			} else {
				this.cycleChannelBackwards();
			}
		} else {
			// Plain wheel pans, by an amount proportional to the gesture rather
			// than a fixed step - on a trackpad a fixed step ignores how far you
			// actually swiped. The old version also pushed the scrollbar to
			// min +/- another whole step beyond where the view had actually
			// moved, leaving the thumb permanently one notch ahead of the
			// timeline; viewChanged() below syncs it to the real position.
			this.guiContext.panByPixels(clicks * WHEEL_PAN_PIXELS);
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
