package gui;

import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.RoundRectangle2D;

import kernel.JETime;

/**
 * One transmitted frame on the packet timeline: a coloured box spanning the
 * time it occupied the medium, labelled with what it carried.
 *
 * <p>The width is the airtime, which is the point - a student can see
 * directly that a 1500-byte frame at 6 Mb/s occupies the medium for two
 * milliseconds while the ACK answering it takes forty microseconds, and that
 * the gap between them is a SIFS. Colour is keyed to the RF channel, so
 * concurrent transmissions on different channels are distinguishable at a
 * glance.
 */
public class JE802Frame extends JE802Drawable {

	// Below this pixel width, a frame is too narrow to hold readable text at
	// all (short control frames like RTS/CTS at typical zoom levels) - skip
	// labels entirely rather than let them spill into whatever is drawn
	// next, which used to render as illegible overlapping text.
	private static final int MIN_WIDTH_FOR_ANY_LABEL = 45;
	// Below this width there's room for the start-time label but not also
	// the end-time label without the two overlapping each other.
	private static final int MIN_WIDTH_FOR_END_TIME_LABEL = 100;

	private JETime dur;
	/**
	 * The RF channel number this frame was transmitted on, taken from the
	 * PPDU.
	 *
	 * <p>Deliberately NOT called `channel`: {@link JE802Drawable} already has
	 * a protected field of that name holding the PHY's channel *id*, and the
	 * two are different values at the call site
	 * ({@code JE802_11Phy} passes `aPpdu.getChannelNumber()` here and
	 * `this.theChannelId` to super). While this field shadowed the inherited
	 * one, frames were COLOURED by RF channel number but FILTERED (and listed
	 * in the toolbar's channel cycle) by PHY channel id, so the two could
	 * disagree with nothing in the code hinting at it. Renaming keeps the
	 * existing behaviour exactly while making the distinction impossible to
	 * miss.
	 */
	private int rfChannelNumber;
	private String label;
	private String secLabel;
	private String destLabel;

	public JE802Frame(JETime aStart, JETime aDur, int aChannel, int aSta, String aLabel, String a2ndLabel, String destLabel,
			int channel) {
		super(aStart, aSta, 0, channel);
		this.dur = aDur;
		this.rfChannelNumber = aChannel;
		this.label = aLabel;
		this.secLabel = a2ndLabel;
		this.destLabel = destLabel;
	}

	/** This frame's box in screen pixels. */
	private Rectangle boxFor(final JE802GuiContext context) {
		Rectangle rect = new Rectangle();
		rect.x = (int) Math.round(context.timeToPixel(this.aTime.getTimeMs()));
		rect.y = 2 + aSta * Double.valueOf(context.thePixel_per_Station + context.thePixel_between_Stations).intValue();
		rect.height = Double.valueOf(context.thePixel_per_Station).intValue() - 4;
		rect.width = (int) Math.round(Math.max(1.0, dur.getTimeMs() * context.thePixel_per_ms));
		return rect;
	}

	/** Whether this frame is being drawn wide enough to carry any text. */
	private boolean labelsFit(final JE802GuiContext context, final Rectangle rect) {
		return context.thePixel_per_ms > context.thePixel_per_ms_LABELS
				&& rect.width >= MIN_WIDTH_FOR_ANY_LABEL;
	}

	@Override
	public void draw(Graphics g, JE802GuiContext context) {
		if (!context.frames_are_wanted && !context.frame_lines_are_wanted) {
			return;
		}
		drawBlock((Graphics2D) g, context, boxFor(context));
	}

	@Override
	public void drawLabels(Graphics g, JE802GuiContext context) {
		if (!context.frames_are_wanted && !context.frame_lines_are_wanted) {
			return;
		}
		Rectangle rect = boxFor(context);
		if (labelsFit(context, rect)) {
			drawLabels(g, rect);
		}
	}

	/**
	 * Paints the frame's box: a channel-coloured fill, an outline, or both,
	 * depending on which the user has switched on.
	 *
	 * <p>Rounded and flat, replacing the old {@code fill3DRect}/
	 * {@code draw3DRect} bevelled look - that reads as dated Java-Swing
	 * default styling rather than a deliberate visual choice.
	 */
	private void drawBlock(final Graphics2D g2, final JE802GuiContext context, final Rectangle rect) {
		RoundRectangle2D roundRect =
				new RoundRectangle2D.Double(rect.x, rect.y, rect.width, rect.height, 4, 4);
		if (context.frames_are_wanted) {
			g2.setColor(JE802GuiTimePanel.channel2color(rfChannelNumber));
			if (context.only_fill_frames) {
				g2.fillRect(rect.x, rect.y, rect.width, rect.height);
			} else {
				g2.fill(roundRect);
			}
		}
		if (context.frame_lines_are_wanted || !context.frames_are_wanted) {
			g2.setColor(context.frameOutlineColor());
			if (!context.only_fill_frames) {
				g2.draw(roundRect);
			}
		}
	}

	/**
	 * Writes as many of this frame's description lines as actually fit inside
	 * its own box, most-identifying first.
	 *
	 * <p><b>Only as many as fit.</b> The old code always drew four lines at a
	 * fixed 14px spacing regardless of {@code rect.height}, so the top line's
	 * ascent routinely rendered above the box entirely - a box is typically
	 * ~46px, and four lines need more than that once ascent and descent are
	 * counted, not just the 42px of raw baseline spacing the fixed offsets
	 * assumed.
	 *
	 * <p><b>Most-identifying first</b>, so that when only one or two lines fit,
	 * what survives is what the frame IS ("data 1500B", "DA:2") rather than its
	 * timestamp - which the grid ruler above it already gives you.
	 *
	 * <p><b>Coloured against the block, not the theme.</b> The fill is keyed to
	 * the channel and is the same in light and dark mode, so a light channel
	 * colour needs dark text even when everything around it is dark.
	 *
	 * <p>The font is saved and restored as a {@link Font} object rather than by
	 * re-deriving its size, which is what this used to do - and which
	 * permanently switched the shared Graphics context to "Verdana" for every
	 * draw call after the first labelled frame in a repaint.
	 */
	private void drawLabels(final Graphics g, final Rectangle rect) {
		Font originalFont = g.getFont();
		g.setColor(JE802GuiTimePanel.contrastingTextColor(
				JE802GuiTimePanel.channel2color(rfChannelNumber)));
		g.setFont(new Font(JE802GuiContext.UI_FONT_FAMILY, Font.BOLD, 10));
		FontMetrics metrics = g.getFontMetrics();
		int lineHeight = metrics.getHeight();

		int maxLines = Math.max(0, (rect.height - 2) / lineHeight);
		String[] linesByPriority = { label, destLabel, secLabel, this.aTime.toString() };
		int linesToDraw = Math.min(maxLines, linesByPriority.length);
		int y = rect.y + metrics.getAscent();
		for (int i = 0; i < linesToDraw; i++) {
			g.drawString(linesByPriority[i], rect.x + 2, y);
			y += lineHeight;
		}

		// The end-time only makes sense paired with the start-time, so it waits
		// until the start-time (lowest priority, hence last) has made the cut.
		// Right-aligned inside this frame's own box so it cannot bleed into
		// whatever is drawn next.
		if (linesToDraw == linesByPriority.length && rect.width >= MIN_WIDTH_FOR_END_TIME_LABEL) {
			String endLabel = this.aTime.plus(dur).toString();
			int endLabelX = rect.x + rect.width - metrics.stringWidth(endLabel) - 2;
			g.drawString(endLabel, endLabelX, rect.y + metrics.getAscent());
		}
		g.setFont(originalFont);
	}

	public void setDur(JETime dur) {
		this.dur = dur;
	}

}
