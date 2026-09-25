package gui;

import java.awt.Graphics;

import kernel.JETime;

/**
 * One thing the packet timeline can paint: a frame box, a backoff bar, a NAV
 * marker, an event line, a text annotation.
 *
 * <p><b>What {@code aSta} and {@code anAC} mean.</b> Both are <em>1-based</em>
 * and neither is an identifier:
 *
 * <ul>
 *   <li>{@code aSta} is a <em>row number</em>, handed out by
 *       {@code JE802GuiTimePanel.getVerticalPosition()} in first-seen order
 *       starting at 1 - not the station's MAC address, which is what every
 *       {@code addXxx} caller actually passes in before the panel translates
 *       it.
 *   <li>{@code anAC} is the EDCA access category, counted from 1, so it is
 *       used as {@code (anAC - 1)} wherever it becomes a band offset.
 * </ul>
 *
 * <p>Getting either wrong shifts a drawable into a neighbour's lane, which
 * looks plausible on screen and is invisible to the golden-master harness
 * (it forces {@code showGui=false}). {@code JE802DrawableRenderingTest} pins
 * both conventions.
 */
public abstract class JE802Drawable {

	protected JETime aTime;
	protected int aSta;
	protected int anAC;
	protected int channel;

	public JE802Drawable(JETime aTime, int aSta, int anAC, int channel) {
		this.aTime = aTime;
		this.aSta = aSta;
		this.anAC = anAC;
		this.channel = channel;
	}

	/**
	 * Paints this element's shape - its box, bar or line, but not its text.
	 *
	 * <p>See {@link #drawLabels} for why the two are separate.
	 */
	public abstract void draw(Graphics g, JE802GuiContext context);

	/**
	 * Paints this element's text, in a second pass after every shape on the
	 * timeline has been drawn.
	 *
	 * <p><b>Why this is a separate pass rather than part of {@link #draw}.</b>
	 * Drawables are painted in time order, so a later one paints over an
	 * earlier one. That is right for shapes - a NAV line genuinely does lie
	 * across the backoff beneath it - and wrong for text, which stops being
	 * readable the moment anything crosses it. Two real cases were visible in
	 * the rendered previews: a NAV line slicing through a backoff's
	 * {@code CW (15) 1.060 ms} annotation, and a backoff bar cutting the top
	 * line off a frame's {@code data 512B} label. In both the text was drawn
	 * first and correctly, then painted over by a shape belonging to a
	 * different element.
	 *
	 * <p>Drawing every shape and then every label makes text uniformly win,
	 * which is the right precedence: a shape hidden behind a label is still
	 * legible as a shape, while a label with a line through it is not legible
	 * at all.
	 *
	 * <p>Default is no-op, for the drawables that are pure geometry
	 * ({@link JE802Nav}, {@link JE802Line}).
	 */
	public void drawLabels(Graphics g, JE802GuiContext context) {
		// no text by default
	}

	/**
	 * Height of one access-category band, i.e. a quarter of a station's lane,
	 * floored at 12px so the four bands stay distinguishable when the lane is
	 * squeezed.
	 */
	protected static double bandHeight(JE802GuiContext context) {
		return Math.max(12, context.thePixel_per_Station / 4.0);
	}

	/**
	 * Y of the upper edge of this drawable's access-category band - the
	 * <em>smaller</em> of the two coordinates, since y grows downwards.
	 *
	 * <p>The band is inset to the middle 60% of its quarter-lane (0.2 to 0.8),
	 * leaving breathing room between adjacent categories.
	 *
	 * <p>This and {@link #bandBottom} were duplicated verbatim in
	 * {@link JE802Backoff} and {@link JE802Nav}, which draw on top of each
	 * other and are only readable while they agree - so the duplication was a
	 * standing invitation to edit one and silently misalign the pair. Both
	 * copies also called the 0.8 coordinate {@code y_top} and the 0.2 one
	 * {@code y_bottom}, exactly backwards for screen coordinates.
	 */
	protected int bandTop(JE802GuiContext context) {
		return bandEdge(context, 0.2);
	}

	/** Y of the lower edge of this drawable's band; see {@link #bandTop}. */
	protected int bandBottom(JE802GuiContext context) {
		return bandEdge(context, 0.8);
	}

	private int bandEdge(JE802GuiContext context, double fractionOfBand) {
		double height = bandHeight(context);
		return Double.valueOf(fractionOfBand * height + (anAC - 1) * height
				+ aSta * (context.thePixel_per_Station + context.thePixel_between_Stations)).intValue();
	}

	public int getAnAC() {
		return anAC;
	}

	public int getaSta() {
		return aSta;
	}

	public JETime getaTime() {
		return aTime;
	}

	public int getChannel() {
		return channel;
	}

}
