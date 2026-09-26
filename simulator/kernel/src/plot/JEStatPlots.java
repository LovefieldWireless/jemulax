package plot;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The run's statistics as plots on the timeline page, ahead of the
 * algorithms' own: Throughput and Delay over time, from the very numbers
 * written to the .csv rows, so a run shows its results without opening a file.
 *
 * <p>One line per station pair and access category - the files
 * thrp_SA2_DA1_AC2_ID_.. of that pair, its flows added up, and its delay
 * averaged over their packets - plus total_thrp, total_offer and total_delay
 * when the scenario evaluates them. The per-AC files (thrp_AC2) are left out:
 * they repeat the pairs and the totals. An interval without a packet has no
 * delay, so its point is left out rather than drawn as zero.
 *
 * <p>These plots do not make a run from the command line open a browser, as
 * an algorithm's plot does; see {@link JEPlots#algorithms()}.
 */
public final class JEStatPlots {

	private static final Pattern FLOW = Pattern.compile("(thrp|delay|offer)_SA(\\d+)_DA(\\d+)_AC(\\d+)_ID_.*");
	private static final Pattern TOTAL = Pattern.compile("total_(thrp|delay|offer)");

	private static double runLength_ms;
	private static JEMultiPlotter throughput;
	private static JEMultiPlotter delay;
	private static final Map<String, Line> LINES = new HashMap<>();

	/** One line of a plot, and what its files have added up to in the current interval. */
	private static final class Line {
		final JEMultiPlotter plotter;
		final int index;
		double time_ms = Double.NaN;
		double sum;
		long packets;

		Line(JEMultiPlotter plotter, int index) {
			this.plotter = plotter;
			this.index = index;
		}
	}

	private JEStatPlots() {
	}

	/** The run's length, for the plots' time axis; set before the first row. */
	public static synchronized void setRunLength_ms(double aRunLength_ms) {
		runLength_ms = aRunLength_ms;
	}

	/**
	 * One row of a statistics file, as it is written.
	 *
	 * @param file    the file's name without .csv, e.g. thrp_SA2_DA1_AC2_ID_15_data__End
	 * @param time_ms the row's time
	 * @param value   its figure for the interval: Mb/s for throughput and offered
	 *                load, the average delay in ms for delay
	 * @param packets the packets that figure covers
	 */
	public static synchronized void row(String file, double time_ms, double value, int packets) {
		String kind;
		String name;
		Matcher m = TOTAL.matcher(file);
		if (m.matches()) {
			kind = m.group(1);
			name = "offer".equals(kind) ? "offered (total)" : "total";
		} else if ((m = FLOW.matcher(file)).matches() && !"offer".equals(m.group(1))) {
			kind = m.group(1);
			name = "SA" + m.group(2) + "→DA" + m.group(3) + " AC" + m.group(4);
		} else {
			return;
		}
		boolean isDelay = "delay".equals(kind);
		Line line = LINES.computeIfAbsent((isDelay ? "delay:" : "thrp:") + name, key -> newLine(isDelay, name));
		if (time_ms != line.time_ms) {
			line.time_ms = time_ms;
			line.sum = 0.0;
			line.packets = 0;
		}
		double y;
		if (isDelay) {
			line.sum += value * packets;
			line.packets += packets;
			y = line.packets > 0 ? line.sum / line.packets : Double.NaN;
		} else {
			line.sum += value;
			y = line.sum;
		}
		line.plotter.plotOrUpdate(time_ms / 1000.0, y, line.index);
	}

	private static Line newLine(boolean isDelay, String name) {
		JEMultiPlotter plotter = isDelay ? delay : throughput;
		if (plotter == null) {
			plotter = isDelay
					? new JEMultiPlotter("Delay", name, "time [s]", "average delay per interval [ms]", runLength_ms / 1000.0, true)
					: new JEMultiPlotter("Throughput", name, "time [s]", "throughput per interval [Mb/s]", runLength_ms / 1000.0, true);
			JEPlots.builtIn(plotter);
			if (isDelay) {
				delay = plotter;
			} else {
				throughput = plotter;
			}
			return new Line(plotter, 0);
		}
		plotter.addSeries(name);
		return new Line(plotter, plotter.getSeries().size() - 1);
	}

	/** Forgets the plots; with {@link JEPlots#clear()}. */
	static synchronized void reset() {
		runLength_ms = 0.0;
		throughput = null;
		delay = null;
		LINES.clear();
	}
}
