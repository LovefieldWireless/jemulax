package layer1_802Phy;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import kernel.JETime;
import kernel.JEmula;

/**
 * Parses the whitespace-separated {@code time lat lon} format emitted by
 * external mobility simulators.
 *
 * <p>No accuracy field: every sample is taken as given, because these traces
 * are generated rather than measured. Timestamps are seconds and are
 * converted to the simulator's milliseconds on read.
 *
 * <p>The only implementation of {@link JE802TraceParser}. There used to be a
 * second, {@code JE802TxtTraceParser}, for a labelled
 * {@code lat:/lon:/alt:/time:/accuracy:} format - deleted on 2026-09-15
 * because nothing could reach it: {@code JE802Mobility} constructs this class
 * by name, no scenario attribute selects a parser, and no file in that format
 * ships with the repository. It is in git history if that format ever turns
 * up again.
 */
public class JE802MobilitySimTraceParser extends JEmula implements JE802TraceParser {

	private File txtFile;

	private JETime startTime_ms;

	public JE802MobilitySimTraceParser(String filename, JETime startTimeMs) {
		txtFile = emulator.JE802Starter.resolveFile(filename);
		if (!txtFile.exists()) {
			txtFile = new File(TraceFiles.getInstance().getRandomTraceFile());
			this.message("Mobility trace file '" + filename + "' not found; using bundled sample "
					+ txtFile + " instead.", 10);
		}
		this.startTime_ms = startTimeMs;
	}

	@Override
	public List<JE802LocationInfo> parseFile() {
		List<JE802LocationInfo> infos = new ArrayList<>();
		try (BufferedReader reader = new BufferedReader(new InputStreamReader(new FileInputStream(txtFile)))) {
			String line;
			while ((line = reader.readLine()) != null) {
				// split at whitespace
				String[] parts = line.split("\\s+");
				double lat = Double.valueOf(parts[1]);
				double lon = Double.valueOf(parts[2]);
				double timeStamp = Double.valueOf(parts[0]) * 1000;
				JE802LocationInfo info = new JE802LocationInfo(lat, lon, 0, new JETime(timeStamp), 0);
				infos.add(info);
			}
		} catch (IOException e) {
			// FileNotFoundException is an IOException, so one branch covers
			// both cases the two separate catches did.
			//
			// Returning the empty list on failure meant a station whose
			// mobility trace could not be read simply never moved. The run
			// finished, wrote a full set of results, and looked like a
			// perfectly ordinary static-topology simulation - with no
			// indication anywhere that the trace the scenario asked for had
			// not been loaded.
			this.error("Mobility trace '" + txtFile + "' could not be read.", e);
		}
		Collections.sort(infos);
		for (JE802LocationInfo info : infos) {
			double newTime = startTime_ms.getTimeMs() + (info.getTime().getTimeMs());
			info.setTime(new JETime(newTime));
		}
		return infos;
	}


	/**
	 * Supplies a fallback trace file when a scenario's mobile station names
	 * one that doesn't exist. Used to point at
	 * {@code H:/MobilitySim/Ugur_test/Filter_0} - a path on one former
	 * developer's machine that existed nowhere else, so this fallback never
	 * actually worked for anyone else (see _project/notes/inventory.md in
	 * the modernization repo for how this was found). Now points at the
	 * sample traces in {@code my-simulations/scenarios/traces/}, which every
	 * scenario run can already reach (that's the working directory Jemula
	 * itself runs from).
	 */
	private static class TraceFiles {

		private static TraceFiles instance;

		private final File[] listOfFiles;
		private int nextIndex = 0;

		private TraceFiles() {
			File folder = emulator.JE802Starter.resolveFile("my-simulations" + File.separator + "scenarios" + File.separator + "traces");
			File[] found = folder.listFiles((dir, name) -> name.endsWith(".txt"));
			this.listOfFiles = (found != null) ? found : new File[0];
		}

		public String getRandomTraceFile() {
			if (listOfFiles.length == 0) {
				throw new IllegalStateException(
						"No mobility trace files found under my-simulations/scenarios/traces/ - cannot supply a fallback trace.");
			}
			return listOfFiles[nextIndex++ % listOfFiles.length].getAbsolutePath();
		}

		public static TraceFiles getInstance() {
			if (instance == null) {
				instance = new TraceFiles();
			}
			return instance;
		}
	}

}
