package gui;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Rectangle;

import kernel.JETime;

/**
 * One station's backoff countdown for one access category, drawn as a pair of
 * nested bars: the contention window it drew, and how much of it has elapsed.
 */
public class JE802Backoff extends JE802Drawable {

	/**
	 * Minimum drawn width, in pixels, before this backoff gets a text label.
	 * Matches {@code JE802Frame.MIN_WIDTH_FOR_ANY_LABEL} - the two are the
	 * same judgement about how much room a label needs.
	 */
	private static final int MIN_WIDTH_FOR_LABEL = 45;

	/** Below this drawn width a bar is too thin to be worth painting at all. */
	private static final int MIN_WIDTH_TO_DRAW_BAR = 10;

	/** Gap between the end of the bar and the start of its label. */
	private static final int LABEL_GAP_PX = 5;

	/** Padding around the label's backing plate. */
	private static final int LABEL_PLATE_PADDING_PX = 2;

	private JETime dur;
	private String window;
	private int cw;
	private JETime cwTime;

	public JE802Backoff(JETime aStart, JETime aDur, Integer aSta, Integer anAC, String aWindow, Integer aCW, JETime aCWTime,
			int channel) {
		super(aStart, aSta, anAC, channel);
		this.dur = aDur;
		this.window = aWindow;
		this.cw = aCW;
		this.cwTime = aCWTime;
	}

	/** This backoff's band in screen pixels. */
	private Rectangle bandFor(final JE802GuiContext context) {
		Rectangle rect = new Rectangle();
		rect.x = (int) Math.round(context.timeToPixel(this.aTime.getTimeMs()));
		rect.y = bandTop(context);
		rect.height = bandBottom(context) - rect.y;
		return rect;
	}

	@Override
	public void draw(Graphics g, JE802GuiContext context) {
		if (!context.backoffs_are_wanted) {
			return;
		}
		Rectangle rect = bandFor(context);
		drawBar(g, rect, widthInPixels(cwTime, context), context.backoffWindowColor());
		drawBar(g, rect, widthInPixels(dur, context), context.backoffElapsedColor());
	}

	@Override
	public void drawLabels(Graphics g, JE802GuiContext context) {
		if (!context.backoffs_are_wanted) {
			return;
		}
		int contentionWindowWidth = widthInPixels(cwTime, context);
		int elapsedWidth = widthInPixels(dur, context);
		// Gated on the *elapsed* width, the narrower and so more conservative
		// of the two. A backoff too thin to see is not worth annotating, and
		// annotating every one of them at low zoom fills the lane with text.
		if (context.thePixel_per_ms > context.thePixel_per_ms_LABELS
				&& elapsedWidth >= MIN_WIDTH_FOR_LABEL) {
			drawLabel(g, context, bandFor(context),
					Math.max(contentionWindowWidth, elapsedWidth));
		}
	}

	/** A duration in drawn pixels, floored at 1 so it never vanishes entirely. */
	private static int widthInPixels(final JETime duration, final JE802GuiContext context) {
		double pixels = duration.getTimeMs() * context.thePixel_per_ms;
		return (int) Math.round(Math.max(1.0, pixels));
	}

	private static void drawBar(final Graphics g, final Rectangle rect, final int width,
			final java.awt.Color color) {
		if (width > MIN_WIDTH_TO_DRAW_BAR) {
			g.setColor(color);
			g.fillRect(rect.x, rect.y, width, rect.height);
		}
	}

	/**
	 * Draws the {@code CW (n) t} annotation to the right of the bar,
	 * vertically centred on it, over an opaque backing plate.
	 *
	 * <p><b>Why to the right rather than above.</b> Above the bar is where it
	 * used to sit, and at any realistic lane height that is on top of the
	 * access category above: a 50px lane gives four ~12px bands, of which the
	 * drawn bar is the middle 60%, leaving about 5px of gap - while the label
	 * is about 11px tall. Every category except the first therefore wrote its
	 * label across the bar above it, which is what produced the illegible
	 * overlap two simultaneously active categories used to show. To the right,
	 * the label clears the neighbouring bands entirely and spills at most a
	 * pixel or two into the gaps above and below its own.
	 *
	 * <p><b>Why the backing plate.</b> Moving right clears the neighbouring
	 * categories, but this label still lands on top of whatever shape happens
	 * to occupy that stretch of the lane - the NAV marker for this same
	 * category, which extends rightwards too, or a frame block, which spans
	 * the full lane height. The plate repaints the canvas background behind
	 * the text, so the label reads against a known colour instead of against
	 * whatever is underneath.
	 *
	 * <p><b>This used to say the plate could not protect against a NAV that
	 * starts later, because drawables paint in simulated-time order</b> - and
	 * that the alternative, changing global paint order, was a larger change
	 * than a crossed label justified. That change was subsequently made:
	 * {@code JE802GuiTimePanel.drawVisibleDrawables} now runs two passes, all
	 * shapes and then all labels, so no shape can land on any label whatever
	 * its start time. The old note is left described here rather than deleted
	 * because it was advising against a fix that has since been applied, and
	 * that is worth one sentence of correction.
	 *
	 * <p>What the plate still cannot do is protect against another
	 * <em>label</em>: labels paint in time order within the second pass, so a
	 * later one can cover an earlier one. Nothing in the current layout does -
	 * labels sit to the right of their own bars, in their own band - but a
	 * future drawable that annotates a wide element could.
	 */
	private void drawLabel(final Graphics g, final JE802GuiContext context, final Rectangle rect,
			final int barWidth) {
		Font originalFont = g.getFont();
		g.setFont(new Font(JE802GuiContext.UI_FONT_FAMILY, Font.BOLD, originalFont.getSize() - 4));
		FontMetrics metrics = g.getFontMetrics();

		int labelX = rect.x + barWidth + LABEL_GAP_PX;
		int baselineY = rect.y + (rect.height + metrics.getAscent()) / 2 - 1;
		String label = window + " (" + cw + ") " + this.aTime.toString();

		g.setColor(context.canvasBackground());
		g.fillRect(labelX - LABEL_PLATE_PADDING_PX, baselineY - metrics.getAscent(),
				metrics.stringWidth(label) + 2 * LABEL_PLATE_PADDING_PX,
				metrics.getAscent() + metrics.getDescent());

		g.setColor(context.labelTextColor());
		g.drawString(label, labelX, baselineY);
		g.setFont(originalFont);
	}

}
