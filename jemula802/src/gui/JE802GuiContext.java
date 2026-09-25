package gui;

import java.awt.Color;

/**
 * Shared render state for the packet timeline: the visible time window, the
 * zoom level, which element types are switched on, and the active theme.
 *
 * <p>Passed to every {@link JE802Drawable} on each {@code draw()} call, so
 * a drawable can convert simulated time to pixels and pick theme-correct
 * colors without knowing anything about the panel or Swing.
 *
 * <p>It also owns the pan/zoom <em>operations</em>, not just the fields -
 * see the viewport section at the bottom. Keeping the arithmetic next to the
 * state it mutates is what stopped six input handlers in
 * {@link JE802GuiTimePanel} from each maintaining their own drifting copy of
 * it, and it is why that arithmetic can be unit tested at all: this class
 * has no Swing dependency and is constructible in one line.
 */
public class JE802GuiContext {

	public Double thePanel_min_ms;
	public Double thePanel_max_ms;
	public int thePixel_per_Station;
	public int thePixel_between_Stations;
	public double thePixel_per_ms;
	public double thePixel_per_ms_MAX;
	public double thePixel_per_ms_MIN;
	public double thePixel_per_ms_LABELS;
	/** The zoom the window opened at; 100% on the zoom readout. */
	public double thePixel_per_ms_INITIAL = 10;
	public boolean frames_are_wanted;
	public boolean frame_lines_are_wanted;
	public boolean backoffs_are_wanted;
	public boolean navs_are_wanted;
	public boolean only_fill_frames;

	// Dark by default (matches the toolbar/status bar), but user feedback
	// was that a full dark timeline can be "a bit much" - offered as a
	// toggle rather than forced, with every drawable pulling its colors
	// from here instead of hardcoding one theme's palette.
	public boolean darkMode = true;

	public Color canvasBackground() {
		return darkMode ? new Color(24, 26, 34) : new Color(236, 236, 244);
	}

	public Color gridLineColor() {
		return darkMode ? new Color(58, 62, 76) : new Color(165, 168, 182);
	}

	public Color gridTextColor() {
		return darkMode ? new Color(190, 193, 205) : new Color(60, 63, 75);
	}

	/** Text drawn on top of a colored frame/backoff block - needs to read against both themes. */
	public Color labelTextColor() {
		return darkMode ? new Color(235, 236, 240) : Color.black;
	}

	/** Fallback color for a JE802Line whose scenario-supplied name isn't recognized. */
	public Color lineDefaultColor() {
		return darkMode ? new Color(200, 200, 210) : Color.black;
	}

	/**
	 * Font family for every label the timeline draws.
	 *
	 * <p>These were hardcoded to {@code "Segoe UI"} in eight places. That
	 * font ships only with Windows; everywhere else Java silently resolves
	 * the unknown name to {@code Dialog}, which has different metrics - so
	 * the text-fitting thresholds that decide whether a frame label is drawn
	 * at all ({@code MIN_WIDTH_FOR_ANY_LABEL} and friends, all tuned by eye
	 * on Windows) behaved differently per platform, with no indication why.
	 *
	 * <p>Resolved once at class-load: use Segoe UI where it genuinely
	 * exists, and otherwise the JRE's logical sans-serif family, which every
	 * platform maps to a sensible native UI font.
	 */
	public static final String UI_FONT_FAMILY = resolveUiFontFamily();

	private static String resolveUiFontFamily() {
		try {
			for (String available : java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment()
					.getAvailableFontFamilyNames()) {
				if ("Segoe UI".equals(available)) {
					return "Segoe UI";
				}
			}
		} catch (Throwable headlessOrNoFonts) {
			// A headless or font-less environment (CI, a container) has no
			// business failing class initialization over a typeface.
		}
		return java.awt.Font.SANS_SERIF;
	}

	/** Outline drawn around a frame block. */
	public Color frameOutlineColor() {
		return darkMode ? new Color(90, 90, 100) : new Color(120, 120, 132);
	}

	/**
	 * The elapsed portion of a backoff countdown, drawn on top of
	 * {@link #backoffWindowColor()}.
	 *
	 * <p>Was a hardcoded {@code Color.white}, which is nearly invisible
	 * against the light theme's own near-white canvas - the bar was only
	 * legible in dark mode.
	 */
	public Color backoffElapsedColor() {
		return darkMode ? Color.white : new Color(60, 64, 78);
	}

	/** The full contention window a backoff is counting down within. */
	public Color backoffWindowColor() {
		return darkMode ? new Color(114, 159, 206) : new Color(150, 180, 214);
	}

	// ---------------------------------------------------------------------
	// Viewport (pan / zoom) operations
	//
	// These live here, next to the state they act on, rather than being
	// re-derived at each input handler in JE802GuiTimePanel. Previously the
	// same arithmetic was written out by hand at six-plus call sites -
	// keyboard '<' / 'y' / '+' / '-', Ctrl+wheel, plain wheel, click-to-zoom
	// and drag-to-pan - and they had drifted apart: the wheel zoomed the
	// wrong way, only some sites clamped at 0ms, and only some kept the
	// scrollbar in step. Every one of those was a separately-reported bug.
	// Consolidating them means a fix lands once, and - because this class
	// has no Swing dependencies at all - the arithmetic is finally unit
	// testable (see JE802GuiContextViewportTest).
	// ---------------------------------------------------------------------

	/** Multiplicative step per zoom notch, shared by the keyboard and the wheel. */
	private static final double ZOOM_STEP = 1.2;

	/**
	 * Width of the reserved strip down the left edge that the station name
	 * chips live in, and that no timeline content is drawn into.
	 *
	 * <p>The chips are pinned to the viewport (they must be, or you lose
	 * track of which row is which as soon as you scroll) and were painted
	 * last, straight on top of the timeline. Anything in the leftmost ~80px
	 * was therefore hidden behind them - permanently, since the chips do not
	 * scroll away. That is at its worst exactly when it matters most: zoomed
	 * out, a whole run compresses into the first hundred pixels, so the chips
	 * covered essentially all of it.
	 *
	 * <p>Reserving the strip instead is what every timeline UI does, and here
	 * it costs two lines, because {@link #timeToPixel} and
	 * {@link #pixelToTime_ms} are the only places in the GUI that convert
	 * between time and horizontal position - drawables, grid lines and mouse
	 * hit-testing all route through them, so they cannot disagree about where
	 * the plot area starts.
	 */
	public static final int LEFT_GUTTER_PX = 84;

	/**
	 * The drawable width of the plot area: the component width less the
	 * gutter. Floored at 1 so a not-yet-laid-out component (width 0) cannot
	 * produce a zero or negative visible time window.
	 */
	public static int plotWidthPx(int viewportWidthPx) {
		return Math.max(1, viewportWidthPx - LEFT_GUTTER_PX);
	}

	/** Width of the currently visible time window, in simulated milliseconds. */
	/**
	 * Current zoom as a percentage of the zoom the window opened at, so the
	 * readout means something without the reader knowing what a "pixel per
	 * millisecond" is. Guarded against a zero/absent baseline: the field has
	 * a default, but a context built directly by a test need not have run
	 * the panel's initialisation.
	 */
	public double zoomPercent() {
		if (this.thePixel_per_ms_INITIAL <= 0) {
			return 100.0;
		}
		return 100.0 * this.thePixel_per_ms / this.thePixel_per_ms_INITIAL;
	}

	public double visibleWidth_ms() {
		return this.thePanel_max_ms - this.thePanel_min_ms;
	}

	/** Simulated time at a given horizontal pixel offset from the component's left edge. */
	public double pixelToTime_ms(double pixelX) {
		return this.thePanel_min_ms + (pixelX - LEFT_GUTTER_PX) / this.thePixel_per_ms;
	}

	/** Horizontal pixel offset from the component's left edge for a given simulated time. */
	public double timeToPixel(double time_ms) {
		return LEFT_GUTTER_PX + (time_ms - this.thePanel_min_ms) * this.thePixel_per_ms;
	}

	/**
	 * Zooms in one notch, keeping {@code anchor_ms} pinned under the same
	 * on-screen pixel so the view grows around the point of interest rather
	 * than jumping.
	 */
	public void zoomIn(double anchor_ms, double anchorPixelX, int viewportWidthPx) {
		setZoom(this.thePixel_per_ms * ZOOM_STEP, anchor_ms, anchorPixelX, viewportWidthPx);
	}

	/** Zooms out one notch about the same anchor. See {@link #zoomIn}. */
	public void zoomOut(double anchor_ms, double anchorPixelX, int viewportWidthPx) {
		setZoom(this.thePixel_per_ms / ZOOM_STEP, anchor_ms, anchorPixelX, viewportWidthPx);
	}

	/**
	 * Multiplies the zoom level by an arbitrary factor about an anchor -
	 * used by click-to-zoom, which steps by 2x rather than the wheel's 1.2x.
	 */
	public void zoomBy(double factor, double anchor_ms, double anchorPixelX, int viewportWidthPx) {
		setZoom(this.thePixel_per_ms * factor, anchor_ms, anchorPixelX, viewportWidthPx);
	}

	/** Zooms one notch about the centre of the view - the keyboard's behavior. */
	public void zoomInAboutCentre(int viewportWidthPx) {
		zoomIn(centre_ms(), centrePixelX(viewportWidthPx), viewportWidthPx);
	}

	/** @see #zoomInAboutCentre */
	public void zoomOutAboutCentre(int viewportWidthPx) {
		zoomOut(centre_ms(), centrePixelX(viewportWidthPx), viewportWidthPx);
	}

	/**
	 * The pixel that {@link #centre_ms} sits on: the middle of the <em>plot
	 * area</em>, not of the component, since the gutter is not part of the
	 * time axis.
	 */
	private static double centrePixelX(int viewportWidthPx) {
		return LEFT_GUTTER_PX + plotWidthPx(viewportWidthPx) / 2.0;
	}

	private double centre_ms() {
		return this.thePanel_min_ms + visibleWidth_ms() / 2.0;
	}

	/**
	 * Applies a new zoom level, clamped to the configured bounds, then
	 * repositions the window so {@code anchor_ms} still falls on
	 * {@code anchorPixelX}.
	 *
	 * <p>The zoom level is deliberately <em>not</em> rounded to a whole
	 * number of pixels-per-ms. It used to be ({@code Math.round(zoom * 1.2)}),
	 * which silently broke zooming altogether at low magnifications: from the
	 * default of 10, zooming out walked 10-8-7-6-5-4-3 and then stopped dead,
	 * because {@code round(3 / 1.2) == 3}. Zoom-in was stuck at the same
	 * point for the mirrored reason. The configured floor of 1e-8 was
	 * therefore unreachable by eight orders of magnitude, and users just saw
	 * "zoom stops working" at 3 px/ms.
	 */
	private void setZoom(double desiredPixelPerMs, double anchor_ms, double anchorPixelX, int viewportWidthPx) {
		this.thePixel_per_ms = Math.max(this.thePixel_per_ms_MIN,
				Math.min(this.thePixel_per_ms_MAX, desiredPixelPerMs));
		this.thePanel_min_ms = anchor_ms - (anchorPixelX - LEFT_GUTTER_PX) / this.thePixel_per_ms;
		this.thePanel_max_ms = this.thePanel_min_ms + plotWidthPx(viewportWidthPx) / this.thePixel_per_ms;
		clampToStartOfTime();
	}

	/** Slides the view by a pixel delta, preserving the zoom level. */
	public void panByPixels(double deltaPixels) {
		double delta_ms = deltaPixels / this.thePixel_per_ms;
		this.thePanel_min_ms = this.thePanel_min_ms + delta_ms;
		this.thePanel_max_ms = this.thePanel_max_ms + delta_ms;
		clampToStartOfTime();
	}

	/** Moves the left edge to an absolute time, preserving the zoom level. */
	public void panTo(double newMin_ms) {
		double width = visibleWidth_ms();
		this.thePanel_min_ms = newMin_ms;
		this.thePanel_max_ms = newMin_ms + width;
		clampToStartOfTime();
	}

	/**
	 * Keeps the view from scrolling to negative simulated time - nothing ever
	 * happens before 0ms, so panning or zooming past it just shows empty
	 * space with no way to tell you have gone too far left. The visible
	 * width (i.e. the zoom level) is preserved.
	 *
	 * @return true if the view actually had to be clamped, which callers use
	 *         to decide whether an attached scrollbar needs resyncing
	 */
	public boolean clampToStartOfTime() {
		if (this.thePanel_min_ms >= 0) {
			return false;
		}
		double width = visibleWidth_ms();
		this.thePanel_min_ms = 0.0;
		this.thePanel_max_ms = width;
		return true;
	}
}
