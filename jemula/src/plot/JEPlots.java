package plot;

import java.util.ArrayList;
import java.util.List;

/**
 * Every {@link JEMultiPlotter} created during this run, in creation order,
 * for the timeline recorder to write out with the timeline.
 *
 * <p>Static because algorithms create their plotters wherever they like and
 * hand them to nobody. That is safe for the same reason the simulator's
 * other per-run statics are: one JVM runs one scenario.
 */
public final class JEPlots {

	private static final List<JEMultiPlotter> PLOTTERS = new ArrayList<>();

	private JEPlots() {
	}

	static synchronized void register(JEMultiPlotter plotter) {
		PLOTTERS.add(plotter);
	}

	/** The plotters created so far, in creation order. */
	public static synchronized List<JEMultiPlotter> all() {
		return new ArrayList<>(PLOTTERS);
	}

	/** Forgets every plotter; for tests, which run several simulations in one JVM. */
	public static synchronized void clear() {
		PLOTTERS.clear();
	}
}
