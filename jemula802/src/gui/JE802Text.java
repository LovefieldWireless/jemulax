package gui;

import java.awt.Graphics;

import kernel.JETime;

/**
 * A free-text annotation pinned to one station's lane at one instant.
 *
 * <p>The general-purpose marker for anything worth calling out that is not a
 * frame, a backoff or a NAV - a PHY mode change, a channel switch, an
 * algorithm decision. Deliberately unstructured: it exists so that new
 * things can be surfaced on the timeline without inventing a drawable for
 * each one.
 */
public class JE802Text extends JE802Drawable {

	private String text;

	public JE802Text(JETime aTime, Integer aSta, String aText, int channel) {
		super(aTime, aSta, 0, channel);
		this.text = aText;
	}

	@Override
	/** Nothing to draw in the shape pass - this drawable is only text. */
	public void draw(Graphics g, JE802GuiContext context) {
		// see drawLabels
	}

	@Override
	public void drawLabels(Graphics g, JE802GuiContext context) {
		double X = aTime.getTimeMs();
		X = context.timeToPixel(X);
		int aXPos = (int) Math.round(X) - 4;
		int aYPos = aSta * Double.valueOf(context.thePixel_per_Station + context.thePixel_between_Stations).intValue() + 2;
		// Theme-aware - see JE802GuiContext.labelTextColor().
		g.setColor(context.labelTextColor());
		g.drawString(text, aXPos, aYPos);
	}

}
