package gui;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import kernel.JETime;
import plot.JEMultiPlotter;
import plot.JEPlots;

/**
 * Records a run's timeline and writes it out for the browser viewer.
 *
 * <p>Needs no display, so it works in a container, in CI, and for scenarios
 * with {@code showGui="false"} - which is every scenario the golden-master
 * harness runs. The Swing window and this class are fed by exactly the same
 * calls (see {@link JE802TimelineSink}), so what the browser draws comes from
 * the same events the window would have drawn.
 *
 * <p><b>Why the output looks like this.</b> A four-station run produces
 * around 23,500 frames on a single access category, and every frame sets a
 * NAV on each backoff entity it is not addressed to - sixteen of them in that
 * scenario. The record count lands in the hundreds of thousands, so the file
 * format matters more than it would for a few hundred rows. Two decisions
 * follow:
 *
 * <ul>
 *   <li><b>Columnar, not one object per drawable.</b> {@code {"t":1.5,"d":0.3,
 *       "sta":2}} repeated 400,000 times is mostly punctuation and repeated
 *       key names. Parallel arrays drop the same data to roughly a third of
 *       the size, and browsers parse them faster.</li>
 *   <li><b>Labels are dictionary-encoded.</b> Frame labels repeat heavily
 *       ("data", "ack", a handful of rates), so they are written once and
 *       referenced by index.</li>
 * </ul>
 *
 * <p>The payload is written as {@code timeline.js} assigning a global rather
 * than as {@code timeline.json}. That is deliberate: a browser refuses to
 * {@code fetch()} a sibling file over {@code file://}, so a JSON file would
 * only work behind a web server, while a classic {@code <script>} tag loads
 * fine either way. Double-clicking the HTML works, and so does serving the
 * folder over HTTP.
 */
public final class JE802TimelineRecorder implements JE802TimelineSink, JE802SpectrumSink {

	/** Entry point for all views of a saved run, including runs without packets. */
	public static final String RESULTS_PAGE = "index.html";

	/** Times are milliseconds; three decimals is well under one microsecond. */
	private static final int TIME_DECIMALS = 3;

	private final String scenarioName;
    private final long runStartedAt = System.currentTimeMillis();
	private String animationFile;
    private String kmzFile;
    public synchronized void setKmzFile(String kmz) { kmzFile = kmz; }

	/** Link the completed run to its sibling JemulaX Earth player. */
	public synchronized void setAnimationFile(String file) {
		animationFile = file;
	}

	// LinkedHashMap: station rows appear in the order the scenario declared
	// them, matching what the Swing panel does with getVerticalPosition().
	private final Map<Integer, String> stationNames = new LinkedHashMap<>();

	@Override
	public synchronized void setupStation(int number, String name) {
		setupStation(number);
		if (!name.isBlank()) stationNames.put(number, name.strip());
	}

	private final Map<Integer, Integer> stationRows = new LinkedHashMap<>();
	private final Map<String, Integer> labelIds = new LinkedHashMap<>();
	private final List<Integer> channels = new ArrayList<>();

	/**
	 * Events recorded from the start of a run; after that the timeline stops.
	 * A big run produces millions: keeping every one in memory ran the long
	 * course scenario out of heap, and writing them all made timelines of
	 * 140-250 MB (2 GB for the long one) that a browser takes seconds and most
	 * of a gigabyte to open, or cannot open at all. Cut off here, a timeline
	 * stays under about 20 MB, and the page says where it stops and why.
	 */
	static final int MAX_EVENTS = 600_000;

	/** Events that may still be recorded. */
	private int budget;
	/** Where the timeline stops: the start of the first event not recorded, or -1. */
	private double cutMs = -1;
	private long skipped;
	/** The latest start time of any event, recorded or not: how far the run got. */
	private double latestMs;

	private final Column frames = new Column(9);
	private final Column backoffs = new Column(7);
	private final Column navs = new Column(5);
	private final Column txops = new Column(6);
	private final Column texts = new Column(4);
    private final Column spectrum = new Column(11);
    static final int MAX_SPECTRUM_SIGNALS = 100_000;
    private boolean spectrumEnabled;
    private long spectrumEndUs;
    private double spectrumCutMs = -1;

    /** Spectrum collection is separate from packet drawing and its event budget. */
    public synchronized void setSpectrumEnabled(double endMs) {
        spectrumEnabled = true;
        spectrumEndUs = Math.round(endMs * 1000);
    }

    @Override
    public synchronized void addSpectrumSignal(JETime start, JETime duration, int receiver, int channel,
            int source, String type, long sequence, double powerMw, double noiseMw,
            double centerMhz, double bandwidthMhz) {
        if (!spectrumEnabled || start.getTime() >= spectrumEndUs) return;
        // Clip the observation only. The receiver still sees the entire signal.
        long observedUs = Math.min(duration.getTime(), spectrumEndUs - start.getTime());
        if (spectrum.rows.size() >= MAX_SPECTRUM_SIGNALS) {
            if (spectrumCutMs < 0) spectrumCutMs = start.getTimeMs();
            return;
        }
        if (!Double.isFinite(powerMw) || powerMw < 0 || !Double.isFinite(noiseMw) || noiseMw <= 0
                || !Double.isFinite(centerMhz) || !Double.isFinite(bandwidthMhz) || bandwidthMhz <= 0) {
            throw new IllegalArgumentException("Spectrum samples require finite power and positive noise/bandwidth");
        }
        this.row(receiver);
        spectrum.add(start.getTimeMs(), observedUs / 1000.0, receiver, channel, source, labelId(type),
                sequence, powerMw, noiseMw, centerMhz, bandwidthMhz);
    }

    private void writeSpectrum(Writer out) throws IOException {
        if (!spectrumEnabled) return;
        out.write(",\n\"spectrumEnabled\":true,\n\"spectrumEndMs\":" + spectrumEndUs / 1000.0);
        out.write(",\n\"spectrumCutMs\":" + (spectrumCutMs < 0 ? "null" : spectrumCutMs));
        out.write(",\n\"spectrumFields\":[\"t\",\"dur\",\"receiver\",\"channel\",\"source\",\"type\",\"seq\","
                + "\"power_mW\",\"noise_mW\",\"center_MHz\",\"bandwidth_MHz\"]");
        out.write(",\n\"spectrum\":[");
        boolean first = true;
        for (double[] sample : spectrum.rows) {
            for (double value : sample) {
                if (!first) out.write(',');
                // Tiny RF powers must not be rounded by the packet-coordinate formatter.
                out.write(Double.toString(value));
                first = false;
            }
        }
        out.write(']');
    }

    private void copySpectrumResources(File directory) throws IOException {
        String[][] resources = {{"/viewer/spectrum.html", "spectrum.html"},
                {"/viewer/spectrum-view.js", "spectrum-view.js"},
                {"/lib/plotly-3.1.0.min.js", "plotly-3.1.0.min.js"},
                {"/lib/plotly-LICENSE.txt", "plotly-LICENSE.txt"}};
        for (String[] resource : resources) {
            Path target = directory.toPath().resolve(resource[1]);
            if (resource[1].startsWith("plotly-") && Files.exists(target)) continue;
            try (var input = JE802TimelineRecorder.class.getResourceAsStream(resource[0])) {
                if (input == null) throw new IOException("Missing spectrum resource " + resource[0]);
                Files.copy(input, target, StandardCopyOption.REPLACE_EXISTING);
            }
        }
    }

	/** One drawable kind's parallel arrays. */
	private static final class Column {
		private final List<double[]> rows = new ArrayList<>();
		private final int width;

		private Column(int width) {
			this.width = width;
		}

		private void add(double... values) {
			if (values.length != this.width) {
				throw new IllegalArgumentException("expected " + this.width + " values, got " + values.length);
			}
			this.rows.add(values);
		}
	}

	public JE802TimelineRecorder(String aScenarioName) {
		this(aScenarioName, MAX_EVENTS);
	}

	JE802TimelineRecorder(String aScenarioName, int maxEvents) {
		this.scenarioName = aScenarioName == null ? "" : aScenarioName;
		this.budget = maxEvents;
	}

	/**
	 * Whether this run records its packet timeline - showGui="true". Without
	 * it the page still carries the run's statistics and the algorithms'
	 * plots; it just has no Packets tab.
	 */
	private volatile boolean packets = true;

	public void setPackets(boolean aPackets) {
		this.packets = aPackets;
	}

	public boolean hasPackets() {
		return this.packets;
	}

	/** Whether an event starting at {@code tMs} is recorded: every one until the budget is used up, then none. */
	private boolean take(double tMs) {
		if (tMs > this.latestMs) {
			this.latestMs = tMs;
		}
		if (this.cutMs < 0 && this.budget > 0) {
			this.budget--;
			return true;
		}
		if (this.cutMs < 0) {
			this.cutMs = tMs;
		}
		this.skipped++;
		return false;
	}

	/** @return where the timeline stops in ms, or -1 when it holds the whole run. */
	public synchronized double cutMs() {
		return this.cutMs;
	}

	/** @return how many events were not recorded (see {@link #MAX_EVENTS}). */
	public synchronized long skipped() {
		return this.skipped;
	}

	@Override
	public synchronized void setupStation(int number) {
		this.stationRows.putIfAbsent(number, this.stationRows.size());
	}

	@Override
	public synchronized int addFrame(JETime aStart, JETime aDur, int aChannel, int aSta, String aLabel,
			String a2ndLabel, String destLabel, int channel) {
		this.noteChannel(channel);
		if (!this.take(aStart.getTimeMs())) {
			return -1;
		}
		// The caller hands us "data 449824" - the type with the sequence number
		// already pasted on. Stored whole, every frame yields a distinct label and
		// the dictionary stops being one: 1.58M entries, 19MB of a 63MB file on a
		// fifteen-minute run. Split it here and the dictionary holds a dozen type
		// names, while the number rides along as a value the viewer can format.
		String typeName = aLabel;
		double sequence = -1.0;
		int firstSpace = aLabel == null ? -1 : aLabel.indexOf(' ');
		if (firstSpace > 0) {
			int secondSpace = aLabel.indexOf(' ', firstSpace + 1);
			String number = secondSpace < 0 ? aLabel.substring(firstSpace + 1)
					: aLabel.substring(firstSpace + 1, secondSpace);
			try {
				sequence = Double.parseDouble(number);
				// Anything after the number (" RREQ", " RREP5") stays on the name,
				// keeping those variants dictionary entries rather than per-frame.
				typeName = secondSpace < 0 ? aLabel.substring(0, firstSpace)
						: aLabel.substring(0, firstSpace) + aLabel.substring(secondSpace);
			} catch (NumberFormatException notASequenceNumber) {
				typeName = aLabel;   // some other label shape; keep it whole
			}
		}
		this.frames.add(aStart.getTimeMs(), aDur.getTimeMs(), this.row(aSta), aChannel, channel,
				this.labelId(typeName), this.labelId(a2ndLabel), this.labelId(destLabel), sequence);
		// The Swing sink returns an index so a frame's width can be corrected
		// later; nothing outside this package uses the value, and this
		// recorder has no equivalent correction, so the row index is returned
		// purely to honour the contract.
		return this.frames.rows.size() - 1;
	}

	@Override
	public synchronized void addBackoff(JETime aStart, JETime aDur, int aSta, int anAC, String aWindow, int aCW,
			JETime aCWTime, int channel) {
		this.noteChannel(channel);
		if (!this.take(aStart.getTimeMs())) {
			return;
		}
		this.backoffs.add(aStart.getTimeMs(), aDur.getTimeMs(), this.row(aSta), anAC, aCW,
				aCWTime == null ? 0.0 : aCWTime.getTimeMs(), channel);
	}

	@Override
	public synchronized void addNav(JETime aStart, JETime aDur, Integer aSta, Integer anAC, int channel) {
		this.noteChannel(channel);
		if (!this.take(aStart.getTimeMs())) {
			return;
		}
		this.navs.add(aStart.getTimeMs(), aDur.getTimeMs(), this.row(aSta), anAC, channel);
	}

	@Override
	public synchronized int addTxop(JETime start, JETime duration, int station, int peer, int ac, int channel) {
		this.noteChannel(channel);
		if (!this.take(start.getTimeMs())) return -1;
		this.txops.add(start.getTimeMs(), duration.getTimeMs(), this.row(station), this.row(peer), ac, channel);
		return this.txops.rows.size() - 1;
	}

	@Override
	public synchronized void updateTxop(int index, JETime duration) {
		if (index >= 0 && index < this.txops.rows.size()) {
			this.txops.rows.get(index)[1] = Math.max(0, duration.getTimeMs());
		}
	}

	@Override
	public synchronized void addText(JETime aTime, Integer aSta, String aText, int channel) {
		this.noteChannel(channel);
		if (!this.take(aTime.getTimeMs())) {
			return;
		}
		this.texts.add(aTime.getTimeMs(), this.row(aSta), channel, this.labelId(aText));
	}

	/**
	 * A station's row. Stations normally announce themselves through
	 * {@link #setupStation}, but a drawable for an unannounced station is
	 * given a row rather than dropped - losing data silently because of a
	 * missing declaration would be the worst possible failure here.
	 */
	private int row(Integer station) {
		if (station == null) {
			return 0;
		}
		Integer existing = this.stationRows.get(station);
		if (existing != null) {
			return existing;
		}
		int next = this.stationRows.size();
		this.stationRows.put(station, next);
		return next;
	}

	private int labelId(String label) {
		String text = label == null ? "" : label;
		Integer existing = this.labelIds.get(text);
		if (existing != null) {
			return existing;
		}
		int next = this.labelIds.size();
		this.labelIds.put(text, next);
		return next;
	}

	private void noteChannel(int channel) {
		if (!this.channels.contains(channel)) {
			this.channels.add(channel);
		}
	}

	/** @return how many drawables were recorded, for the run's console summary. */
	public synchronized int size() {
		return this.frames.rows.size() + this.backoffs.rows.size() + this.navs.rows.size()
				+ this.texts.rows.size() + this.txops.rows.size();
	}

	/**
	 * Writes {@code timeline.js} and the results page {@code index.html} into
	 * the given directory.
	 *
	 * @return the viewer file, for the caller to report
	 */
	public synchronized File writeTo(File directory) throws IOException {
		return this.writeTo(directory, 0);
	}

	/**
	 * Writes the timeline, keeping at most {@code maxRowsPerKind} of the
	 * oldest entries of each kind.
	 *
	 * <p>This exists for the live view. A finished run is written once and can
	 * afford to be complete; a run being watched is rewritten on every
	 * ten-percent boundary, and a complete rewrite grows without bound - 41 MB
	 * at forty percent of a ten-minute scenario, by which point the browser
	 * cannot fetch and parse one snapshot before the next replaces it, so the
	 * frame never shows anything at all. The viewer opens at the start of the
	 * run and stays there, so the snapshot keeps the start: a leading window,
	 * which loads promptly and fills in as the run gets going.
	 *
	 * @param directory      where to write
	 * @param maxRowsPerKind oldest rows to keep per kind, or {@code 0} for all
	 * @return the viewer file, for the caller to report
	 */
	public synchronized File writeTo(File directory, int maxRowsPerKind) throws IOException {
		if (!directory.isDirectory() && !directory.mkdirs()) {
			throw new IOException("could not create " + directory);
		}
		File payload = new File(directory, "timeline.js");
		// Write beside it and rename into place. A snapshot is megabytes and takes
		// seconds to write; truncating the live file and filling it in means any
		// browser fetching during that window gets a half-written script and
		// reports "timeline.js was not loaded". The rename is atomic, so a reader
		// sees either the previous snapshot or the new one, never half of either.
		Path finalPath = payload.toPath();
		Path tempPath = finalPath.resolveSibling("timeline.js.tmp");
		try (Writer out = new BufferedWriter(
				new OutputStreamWriter(Files.newOutputStream(tempPath), StandardCharsets.UTF_8))) {
			this.writePayload(out, maxRowsPerKind);
		}
		try {
			Files.move(tempPath, finalPath, StandardCopyOption.REPLACE_EXISTING,
					StandardCopyOption.ATOMIC_MOVE);
		} catch (java.nio.file.AtomicMoveNotSupportedException filesystemCannot) {
			Files.move(tempPath, finalPath, StandardCopyOption.REPLACE_EXISTING);
		}
		File viewer = new File(directory, RESULTS_PAGE);
		copyViewerTemplate(viewer);
        if (spectrumEnabled) copySpectrumResources(directory);
        // Publish completed runs only. Live snapshots update many times per run.
        if (maxRowsPerKind == 0) {
            try {
                SavedResults.updateCatalog(Path.of("results"), directory.toPath());
            } catch (IOException unavailable) {
                System.err.println("Could not update the saved-simulation picker. " + unavailable.getMessage());
            }
        }

		return viewer;
	}

	private void writePayload(Writer out, int maxRowsPerKind) throws IOException {
		out.write("window.JEMULA_TIMELINE = {\n");
		out.write("\"scenario\":");
		writeJsonString(out, this.scenarioName);
        out.write(",\n\"runStartedAt\":" + runStartedAt);
        if (kmzFile != null) {
            out.write(",\n\"kmzFile\":"); writeJsonString(out, kmzFile);
        }
		if (animationFile != null) {
			out.write(",\n\"animationFile\":");
			writeJsonString(out, animationFile);
		}
		out.write(",\n\"packets\":" + this.packets);
		out.write(",\n\"stations\":[");
		boolean first = true;
		for (Integer station : this.stationRows.keySet()) {
			if (!first) {
				out.write(',');
			}
			out.write(Integer.toString(station));
			first = false;
		}
		if (!stationNames.isEmpty()) {
			out.write("],\n\"stationNames\":[");
			first = true;
			for (Integer station : stationRows.keySet()) {
				if (!first) out.write(',');
				writeJsonString(out, stationNames.getOrDefault(station, ""));
				first = false;
			}
		}
		out.write("],\n\"channels\":[");
		for (int i = 0; i < this.channels.size(); i++) {
			if (i > 0) {
				out.write(',');
			}
			out.write(Integer.toString(this.channels.get(i)));
		}
		out.write("],\n\"labels\":[");
		first = true;
		for (String label : this.labelIds.keySet()) {
			if (!first) {
				out.write(',');
			}
			writeJsonString(out, label);
			first = false;
		}
		out.write("],\n");
		// Field order is documented here rather than repeated as keys on every
		// row - that repetition is the whole cost this format avoids.
		out.write("\"frameFields\":[\"t\",\"dur\",\"row\",\"rf\",\"ch\",\"label\",\"label2\",\"dest\",\"seq\"],\n");
		writeColumn(out, "frames", this.frames, maxRowsPerKind);
		out.write(",\n\"backoffFields\":[\"t\",\"dur\",\"row\",\"ac\",\"cw\",\"cwTime\",\"ch\"],\n");
		writeColumn(out, "backoffs", this.backoffs, maxRowsPerKind);
		out.write(",\n\"navFields\":[\"t\",\"dur\",\"row\",\"ac\",\"ch\"],\n");
		writeColumn(out, "navs", this.navs, maxRowsPerKind);
		out.write(",\n\"txopFields\":[\"t\",\"dur\",\"row\",\"peerRow\",\"ac\",\"ch\"],\n");
		writeColumn(out, "txops", this.txops, maxRowsPerKind);
		out.write(",\n\"textFields\":[\"t\",\"row\",\"ch\",\"label\"],\n");
		writeColumn(out, "texts", this.texts, maxRowsPerKind);
		// Where the timeline stops, if it was cut off: the viewer says so there.
		out.write(",\n\"cutMs\":");
		if (this.cutMs < 0) {
			out.write("null");
		} else {
			writeNumber(out, this.cutMs);
		}
		out.write(",\n\"skipped\":" + this.skipped + ",\n\"lastMs\":");
		writeNumber(out, this.latestMs);
		writeSpectrum(out);
		writePlots(out);
		out.write("\n};\n");
	}

	private static void writeColumn(Writer out, String name, Column column) throws IOException {
		writeColumn(out, name, column, 0);
	}

	private static void writeColumn(Writer out, String name, Column column, int maxRows)
			throws IOException {
		out.write('"');
		out.write(name);
		out.write("\":[");
		// Keep the oldest rows: the viewer opens at the start of the run.
		int from = 0;
		int to = maxRows > 0 ? Math.min(column.rows.size(), maxRows) : column.rows.size();
		for (int i = from; i < to; i++) {
			if (i > from) {
				out.write(',');
			}
			// A newline every so often keeps the file from being one
			// multi-megabyte line, which chokes editors and diff tools.
			if (i > from && (i - from) % 200 == 0) {
				out.write('\n');
			}
			double[] row = column.rows.get(i);
			for (int j = 0; j < row.length; j++) {
				out.write(j == 0 ? "" : ",");
				writeNumber(out, row[j]);
			}
		}
		out.write(']');
	}

	/** Trims trailing zeros - across hundreds of thousands of rows it matters. */
	private static void writeNumber(Writer out, double value) throws IOException {
		double rounded = Math.round(value * 1000.0) / 1000.0;
		if (rounded == Math.rint(rounded) && !Double.isInfinite(rounded)) {
			out.write(Long.toString((long) rounded));
			return;
		}
		String text = String.format(java.util.Locale.ROOT, "%." + TIME_DECIMALS + "f", rounded);
		int end = text.length();
		while (end > 0 && text.charAt(end - 1) == '0') {
			end--;
		}
		if (end > 0 && text.charAt(end - 1) == '.') {
			end--;
		}
		out.write(text, 0, end);
	}

	/**
	 * Points kept per plot series. A plot is a line over the run, so its
	 * series are small next to the timeline; this only stops a runaway one.
	 * Past it the series stops, as the timeline does, and the page says so.
	 */
	static final int MAX_PLOT_POINTS = 200_000;

	/**
	 * Every plot of the run - the statistics' (built-in) and the algorithms' -
	 * for the page's plot tabs.
	 */
	private static void writePlots(Writer out) throws IOException {
		out.write(",\n\"plots\":[");
		List<JEMultiPlotter> plots = JEPlots.all();
		for (int p = 0; p < plots.size(); p++) {
			JEMultiPlotter plot = plots.get(p);
			out.write(p == 0 ? "\n{" : ",\n{");
			out.write("\"title\":");
			writeJsonString(out, plot.getTitle());
			out.write(",\"builtIn\":" + JEPlots.isBuiltIn(plot));
			out.write(",\"xLabel\":");
			writeJsonString(out, plot.getXAxisLabel());
			out.write(",\"yLabel\":");
			writeJsonString(out, plot.getYAxisLabel());
			out.write(",\"duration\":");
			writePlotNumber(out, plot.getDuration());
			out.write(",\"legend\":" + plot.isShowLegend() + ",\"fixedY\":" + plot.hasFixedYRange() + ",\"yMin\":");
			writePlotNumber(out, plot.getYMin());
			out.write(",\"yMax\":");
			writePlotNumber(out, plot.getYMax());
			out.write(",\"series\":[");
			List<JEMultiPlotter.Series> series = plot.getSeries();
			for (int s = 0; s < series.size(); s++) {
				JEMultiPlotter.Series one = series.get(s);
				int n = Math.min(one.size(), MAX_PLOT_POINTS);
				out.write(s == 0 ? "{\"name\":" : ",{\"name\":");
				writeJsonString(out, one.getName());
				out.write(",\"cut\":" + (one.size() > n) + ",\"x\":[");
				for (int i = 0; i < n; i++) {
					if (i > 0) {
						out.write(i % 200 == 0 ? ",\n" : ",");
					}
					writePlotNumber(out, one.x(i));
				}
				out.write("],\"y\":[");
				for (int i = 0; i < n; i++) {
					if (i > 0) {
						out.write(i % 200 == 0 ? ",\n" : ",");
					}
					writePlotNumber(out, one.y(i));
				}
				out.write("]}");
			}
			out.write("]}");
		}
		out.write("]");
	}

	/**
	 * A plot value as written: whole numbers without a fraction, others with
	 * enough digits to read back the same (unlike times, which keep three
	 * decimals), and null for what JSON has no number for.
	 */
	private static void writePlotNumber(Writer out, double value) throws IOException {
		if (Double.isNaN(value) || Double.isInfinite(value)) {
			out.write("null");
		} else if (value == Math.rint(value) && Math.abs(value) < 1e15) {
			out.write(Long.toString((long) value));
		} else {
			out.write(Double.toString(value));
		}
	}

	static void writeJsonString(Writer out, String value) throws IOException {
		out.write('"');
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			switch (c) {
			case '"':
				out.write("\\\"");
				break;
			case '\\':
				out.write("\\\\");
				break;
			case '\n':
				out.write("\\n");
				break;
			case '\r':
				out.write("\\r");
				break;
			case '\t':
				out.write("\\t");
				break;
			default:
				if (c < 0x20) {
					out.write(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
				} else {
					out.write(c);
				}
				break;
			}
		}
		out.write('"');
	}

	/** The viewer ships as a classpath resource so it works from a jar too. */
	private static void copyViewerTemplate(File target) throws IOException {
		try (java.io.InputStream in = JE802TimelineRecorder.class.getResourceAsStream("/viewer/" + RESULTS_PAGE)) {
			if (in == null) {
				throw new IOException("viewer template /viewer/" + RESULTS_PAGE + " is missing from the classpath");
			}
			Files.copy(in, target.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		}
	}
}
