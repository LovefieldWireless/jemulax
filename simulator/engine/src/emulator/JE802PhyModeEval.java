package emulator;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import kernel.JETime;
import layer1_802Phy.JE802PhyMode;

/**
 * Tracks which PHY mode each hop used over time.
 *
 * <p>{@code JE802_11Mac} calls {@code JE802StatEval.recordPhyMode()} for
 * every transmitted MPDU, which lands in {@link #recordTransmission} and
 * accumulates into {@code perHopModeCount}, a nested map growing with the
 * number of (source, destination) pairs and evaluation intervals.
 *
 * <p>For a long time nothing consumed any of it: the only reader,
 * {@link #getMostUsedPhymode(int, int, kernel.JETime)}, had no callers, nor
 * did {@code JE802StatEval.getPhyModeEval()}, and the class took a
 * {@code path2Results} in its constructor that it never used - so every
 * simulation paid per-transmission bookkeeping for a result nobody saw.
 *
 * <p>It now writes that time series to {@code phymodes.csv} at the end of a
 * run: one row per hop per evaluation interval, giving the PHY mode that hop
 * used most in that interval. The alternative was deleting the class and the
 * {@code recordPhyMode} call chain, but the data is exactly what a
 * rate-adaptation assignment needs - which is presumably why it was started -
 * and finishing it is cheaper than the collection already being paid for.
 *
 * <p>{@link #getMostUsedPhymode} is still uncalled from the engine. It is
 * kept as the programmatic counterpart of the file, for a student algorithm
 * that wants to make decisions from this data during a run rather than read
 * a CSV afterwards.
 *
 * <p>Rows are emitted in sorted hop order rather than map order, because
 * {@code HashMap} iteration order is unspecified and this file would
 * otherwise differ between runs of the same scenario.
 */
public class JE802PhyModeEval {

	private final JETime evalStartTime;

	private final JETime evaluationInterval;

	private JETime nextEvaluation;

	// keyed by hopSource, hopDestination
	private Map<Integer, Map<Integer, List<JE802ModeRecord>>> perHopModeCount;

	private List<JE802PhyMode> availablePhymodes;

	private final String path2Results;

	public JE802PhyModeEval(String path2Results, JETime evalStartTime, JETime evaluationInterval) {
		this.path2Results = path2Results;
		this.evalStartTime = evalStartTime;
		this.evaluationInterval = evaluationInterval;
		this.perHopModeCount = new HashMap<>();
		this.nextEvaluation = evalStartTime.plus(evaluationInterval);
	}

	public void recordTransmission(int source, int destination, JETime when, JE802PhyMode phyMode) {
		// only evaluate if time is later than evaluation Starttime
		if (when.isLaterThan(evalStartTime)) {
			// get addresses of neighbors from source
			Map<Integer, List<JE802ModeRecord>> destMap = perHopModeCount.get(source);
			if (destMap == null) {
				destMap = new HashMap<>();
				perHopModeCount.put(source, destMap);
			}
			// get the Record for the current interval
			List<JE802ModeRecord> modeCounts = destMap.get(destination);
			if (modeCounts == null) {
				modeCounts = new ArrayList<>();
				destMap.put(destination, modeCounts);
			}
			if (modeCounts.isEmpty()) {
				JE802ModeRecord rec = new JE802ModeRecord(nextEvaluation.minus(evaluationInterval));
				modeCounts.add(rec);
			}
			// increase count for the current phymode by one
			JE802ModeRecord rec = modeCounts.get(modeCounts.size() - 1);
			rec.increaseCount(phyMode);
		}
	}

	public JE802PhyMode getMostUsedPhymode(int source, int destination, JETime when) {
		Map<Integer, List<JE802ModeRecord>> destMap = perHopModeCount.get(source);
		if (destMap != null) {
			List<JE802ModeRecord> mostUsedModes = destMap.get(destination);
			if (mostUsedModes != null) {
				for (JE802ModeRecord mode : mostUsedModes) {
					if (when.isLaterEqualThan(mode.getTime()) && when.isEarlierEqualThan(mode.getTime().plus(evaluationInterval))) {
						return mode.getMostUsedPhymode();
					}
				}
			}
		}
		return null;
	}

	public void endOfEmulation() {
		this.evaluate();
		this.writeTimeSeries();
	}

	/**
	 * Writes one row per (hop, interval): the PHY mode that hop used most
	 * during that interval.
	 *
	 * <p>Intervals in which a hop transmitted nothing have no most-used mode
	 * and are skipped rather than written as a placeholder, so a gap in the
	 * series means "this hop was silent" rather than "this hop used mode 0".
	 */
	private void writeTimeSeries() {
		String filename = path2Results + "/phymodes.csv";
		try (BufferedWriter writer = new BufferedWriter(new FileWriter(new File(filename)))) {
			writer.write("time[ms],source,destination,modeId,rate[Mb/s],mode\n");
			// Sorted, not map order: HashMap iteration order is unspecified,
			// so without this the same run could emit the same rows in a
			// different sequence.
			for (Integer source : new TreeSet<>(perHopModeCount.keySet())) {
				Map<Integer, List<JE802ModeRecord>> destMap = perHopModeCount.get(source);
				for (Integer destination : new TreeSet<>(destMap.keySet())) {
					for (JE802ModeRecord record : destMap.get(destination)) {
						JE802PhyMode mode = record.getMostUsedPhymode();
						if (mode == null) {
							continue;
						}
						writer.write(record.getTime().getTimeMs() + "," + source + "," + destination + ","
								+ mode.getModeId() + "," + mode.getRateMbps() + "," + mode.getName() + "\n");
					}
				}
			}
		} catch (IOException e) {
			// Written once at the end of a run, so there is no partial-file
			// hazard here - but a silent failure would leave a student
			// wondering where the file went.
			System.err.println("This is Jemula802. Could not write the PHY-mode time series to "
					+ filename + ": " + e.getMessage());
		}
	}

	public void evaluate() {
		nextEvaluation = nextEvaluation.plus(evaluationInterval);
		for (Integer source : perHopModeCount.keySet()) {
			Map<Integer, List<JE802ModeRecord>> destMap = perHopModeCount.get(source);
			for (Integer dest : destMap.keySet()) {
				List<JE802ModeRecord> recordList = destMap.get(dest);
				recordList.get(recordList.size() - 1).endOfInterval();
				recordList.add(new JE802ModeRecord(nextEvaluation));
			}
		}
	}

	public void setPhyModes(List<JE802PhyMode> availablePhymodes) {
		this.availablePhymodes = availablePhymodes;
	}

	private class JE802ModeRecord {

		private JETime when;

		private int[] counts = new int[availablePhymodes.size() + 1];

		private JE802PhyMode mostUsedPhymode;

		public JE802ModeRecord(JETime when) {
			this.when = when;
			mostUsedPhymode = null;
		}

		public void increaseCount(JE802PhyMode mode) {
			this.counts[mode.getModeId()]++;
		}

		public void endOfInterval() {
			int maxCount = Integer.MIN_VALUE;
			for (int i = 1; i < counts.length; i++) {
				if (counts[i] > maxCount) {
					maxCount = counts[i];
					mostUsedPhymode = availablePhymodes.get(i - 1);
				}
			}
			if (maxCount == 0) {
				mostUsedPhymode = null;
			}
			counts = null;
		}

		public JETime getTime() {
			return when;
		}

		public JE802PhyMode getMostUsedPhymode() {
			return mostUsedPhymode;
		}
	}

}
