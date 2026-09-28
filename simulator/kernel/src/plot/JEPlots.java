package plot;

import java.util.ArrayList;
import java.util.List;

/**
 * Every {@link JEMultiPlotter} of this run, for the timeline recorder to
 * write out with the timeline: the built-in ones ({@link JEStatPlots}, the
 * run's statistics) first, then the algorithms' own, in creation order.
 *
 * <p>Static because algorithms create their plotters wherever they like and
 * hand them to nobody. That is safe for the same reason the simulator's
 * other per-run statics are: one JVM runs one scenario.
 */
public final class JEPlots {

	private static final List<JEMultiPlotter> BUILT_IN = new ArrayList<>();
	private static final List<JEMultiPlotter> PLOTTERS = new ArrayList<>();

	private JEPlots() {
	}

	static synchronized void register(JEMultiPlotter plotter) {
		PLOTTERS.add(plotter);
	}

	/** Moves a plotter the simulator itself made ahead of the algorithms' ones. */
	static synchronized void builtIn(JEMultiPlotter plotter) {
		PLOTTERS.remove(plotter);
		BUILT_IN.add(plotter);
	}

	/** Every plotter so far: the built-in ones, then the algorithms', each in creation order. */
	public static synchronized List<JEMultiPlotter> all() {
		List<JEMultiPlotter> all = new ArrayList<>(BUILT_IN);
		all.addAll(PLOTTERS);
		return all;
	}

	/** The algorithms' own plotters - the plots ShowPlot="true" asks to see. */
	public static synchronized List<JEMultiPlotter> algorithms() {
		return new ArrayList<>(PLOTTERS);
	}

	public static synchronized boolean isBuiltIn(JEMultiPlotter plotter) {
		return BUILT_IN.contains(plotter);
	}

	/** Forgets every plotter; for tests, which run several simulations in one JVM. */
	public static void clear() {
		// Not while holding this lock: a statistics row holds JEStatPlots' lock
		// and then takes this one, so taking them the other way round could deadlock.
		synchronized (JEPlots.class) {
			BUILT_IN.clear();
			PLOTTERS.clear();
		}
		JEStatPlots.reset();
	}
}
