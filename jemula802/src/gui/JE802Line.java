package gui;

import java.awt.Color;
import java.awt.Graphics;
import java.awt.Rectangle;
import java.util.HashMap;
import java.util.Map;

import kernel.JETime;

/**
 * A thin vertical tick marking one instant in a station's access-category
 * lane.
 *
 * <p>An event marker, structurally parallel to the frame/backoff/NAV
 * drawables but carrying no duration - it says "this happened here" and
 * nothing more.
 *
 * <p><b>Currently unreachable:</b> {@code JE802Gui.addLine} has no callers
 * anywhere in either repository. Kept rather than deleted because it is a
 * general API primitive rather than an accidental leftover, and GUIDE.md §1.5
 * says GUI capabilities are added to, not removed, without the user weighing
 * in.
 */
public class JE802Line extends JE802Drawable {

	private static final Map<String, Color> NAMED_COLORS = new HashMap<>();
	static {
		NAMED_COLORS.put("red", Color.red);
		NAMED_COLORS.put("green", Color.green);
		NAMED_COLORS.put("blue", Color.blue);
		NAMED_COLORS.put("magenta", Color.magenta);
		NAMED_COLORS.put("black", Color.black);
		NAMED_COLORS.put("white", Color.white);
		NAMED_COLORS.put("orange", Color.orange);
		NAMED_COLORS.put("yellow", Color.yellow);
	}

	protected String color;

	public JE802Line(JETime aTime, int aSta, int anAC, String aColor, int channel) {
		super(aTime, aSta, anAC, channel);
		this.color = aColor;
	}

	@Override
	public void draw(Graphics g, JE802GuiContext context) {
		Rectangle rect = new Rectangle();
		double X = this.aTime.getTimeMs();
		X = context.timeToPixel(X);
		rect.x = (int) Math.round(X) - 1;
		rect.height = Double.valueOf(context.thePixel_per_Station).intValue();
		rect.height = rect.height / 4;
		rect.width = 4;
		// Deliberately NOT JE802Drawable.bandTop()/bandBottom(), which
		// JE802Nav and JE802Backoff share. Those inset their band to the
		// middle 60% of a quarter-lane; an event line is a full-height tick
		// spanning the whole quarter, which is what makes it readable at
		// 4px wide. Same (anAC - 1) convention, different geometry - so
		// unifying the two would silently change how these render.
		//
		// (anAC - 1), matching JE802Nav and JE802Backoff. This read plain
		// `anAC`, so an access category's event line would have been drawn
		// one row below its own backoff bar and NAV marker. Latent rather
		// than visible: the whole addLine -> JE802Line chain is currently
		// unreachable (JE802Gui.addLine has no callers anywhere in the
		// engine), so nothing renders these today. Fixed rather than deleted
		// so the drawable is correct if the API is ever wired up, since a
		// silently-misaligned row is exactly the kind of thing whoever
		// revives it would waste an afternoon on.
		rect.y = (anAC - 1) * (rect.height) + aSta * Double.valueOf(context.thePixel_per_Station + context.thePixel_between_Stations).intValue();
		// Fallback for an unrecognized color name is theme-aware (an
		// explicitly requested "black" line is left alone above - only the
		// *fallback* needs to track the theme, since black-on-dark is the
		// invisible failure mode).
		Color namedColor = NAMED_COLORS.get(color.toLowerCase());
		g.setColor(namedColor != null ? namedColor : context.lineDefaultColor());
		g.fillRect(rect.x, rect.y, rect.width, rect.height);
	}

}
