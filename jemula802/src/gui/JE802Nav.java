package gui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Stroke;
import kernel.JETime;

/**
 * A NAV period on the timeline: the interval during which this station is
 * deferring because it heard someone else reserve the medium.
 *
 * <p>Drawn as an arrow rather than a block on purpose - a NAV is not a
 * transmission, it is a station choosing to stay silent, and it should not
 * look like airtime being used. Reading it next to the frames that caused
 * it is how virtual carrier sense becomes visible: the RTS sets it, the CTS
 * extends it to stations that could not hear the RTS, and that is the
 * hidden-terminal problem being solved on screen.
 */
public class JE802Nav extends JE802Drawable {

	private final JETime dur;
	// Brighter/more saturated than the old dark chameleon green, and drawn
	// with a thicker stroke below - single-pixel dark-green lines were easy
	// to miss entirely against the timeline background and the
	// frame boxes drawn at the same time positions.
	// static: a scenario creates one JE802Nav per NAV period, so a
	// per-instance Color meant thousands of identical objects.
	private static final Color NAV_GREEN = new Color(0, 200, 90);

	public JE802Nav(JETime aStart, JETime aDur, Integer aSta, Integer anAC, int channel) {
		super(aStart, aSta, anAC, channel);
		this.dur = aDur;
	}

	@Override
	public void draw(Graphics g, JE802GuiContext context) {
		if (context.navs_are_wanted) {
			JETime aStart = aTime;
			double X = aStart.getTimeMs();
			X = context.timeToPixel(X);
			double W = dur.getTimeMs();
			W = W * context.thePixel_per_ms;
			if (W < 1.0) {
				W = 1.0;
			}
			W = W + X;
			int xx = (int) X;
			int ww = (int) W;

			// Shared with JE802Backoff so the NAV marker and the backoff bar
			// for the same station/category cannot drift apart - see
			// JE802Drawable.bandTop().
			int top = bandTop(context);
			int bottom = bandBottom(context);
			int middle = bottom + (top - bottom) / 2;

			g.setColor(NAV_GREEN);
			Graphics2D g2 = (Graphics2D) g;
			Stroke oldStroke = g2.getStroke();
			g2.setStroke(new BasicStroke(2.0f));
			// A left-pointing arrowhead at the start of the NAV period, with
			// the two diagonals meeting the horizontal extent at ww.
			g.drawLine(xx, bottom, xx, top);
			g.drawLine(xx, bottom, ww, middle);
			g.drawLine(xx, top, ww, middle);
			g2.setStroke(oldStroke);
		}

	}
}
