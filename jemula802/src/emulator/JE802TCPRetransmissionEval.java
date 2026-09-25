package emulator;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.HashMap;
import java.util.TreeMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import kernel.JEEventScheduler;
import kernel.JEmula;

/**
 * Writes a per-connection time series of sent versus acknowledged packets,
 * and the retransmission rate implied by the gap.
 *
 * <p>The rate is what makes a TCP scenario legible: throughput alone cannot
 * distinguish a connection that is delivering steadily from one that is
 * delivering the same volume while retransmitting a third of it.
 *
 * <p>Intervals in which a connection acknowledged nothing report a rate of
 * {@code 0.0}. They used to report {@code NaN} (0/0) or {@code Infinity}
 * (sends with no acks), either of which propagated through any aggregate
 * computed over the column. The raw {@code sent} and {@code acked} counts sit
 * beside the rate on the same row, so nothing is lost by doing so - a reader
 * can still tell a quiet interval from one where everything was lost.
 */
public class JE802TCPRetransmissionEval extends JEmula {

	private String path2Results;

	private Map<Integer, Map<Integer, JE802TCPLossRecord>> recordMap;

	// for naming the files accordingly
	private Map<Integer, Map<Integer, String>> trafficTypes;

	// Filenames this run has already (re)started - see evaluate() below.
	private final Set<String> initializedFiles = new HashSet<>();

	public JE802TCPRetransmissionEval(String path2Results, JEEventScheduler aScheduler) {
		this.path2Results = path2Results;
		this.theUniqueEventScheduler = aScheduler;
		// TreeMap: evaluate() iterates this to decide which files to write and
		// in what order.
		this.recordMap = new TreeMap<>();
		this.trafficTypes = new TreeMap<>();
	}

	public void sentPacket(int station, int port) {
		Map<Integer, JE802TCPLossRecord> portMap = recordMap.get(station);
		if (portMap == null) {
			portMap = new TreeMap<>();
			recordMap.put(station, portMap);
		}
		JE802TCPLossRecord record = portMap.get(port);
		if (record == null) {
			record = new JE802TCPLossRecord();
			portMap.put(port, record);
		}
		record.increaseSent();
	}

	public void ackedPacket(int station, int port) {
		Map<Integer, JE802TCPLossRecord> portMap = recordMap.get(station);
		if (portMap == null) {
			portMap = new TreeMap<>();
			recordMap.put(station, portMap);
		}
		JE802TCPLossRecord record = portMap.get(port);
		if (record == null) {
			record = new JE802TCPLossRecord();
			portMap.put(port, record);
		}
		record.increaseAcked();
	}

	public void evaluate() {
		for (Integer station : recordMap.keySet()) {
			Map<Integer, JE802TCPLossRecord> portMap = recordMap.get(station);
			for (Integer port : portMap.keySet()) {
				JE802TCPLossRecord record = portMap.get(port);
				// Both lookups can miss: a connection can send before its
				// traffic type has been registered, and an unguarded chained
				// get() here would abort the whole run from inside a
				// statistics writer.
				Map<Integer, String> stationTypes = trafficTypes.get(station);
				String type = (stationTypes == null) ? "" : stationTypes.getOrDefault(port, "");
				String filename = path2Results + "/retransmissions_SA" + station + "_Port" + port + "_" + type + ".txt";
				// Retransmissions per delivered packet. Undefined when nothing
				// was acknowledged in this interval, which for bursty traffic
				// is most of them: sent=0, acked=0 gave 0/0 = NaN, and a
				// interval with sends but no acks gave Infinity.
				//
				// Both are reported as 0.0 instead. Nothing is lost by doing
				// so - the raw `sent` and `acked` counts are written as their
				// own columns on the same row, so a reader can still tell
				// "quiet interval" (0 0) from "everything lost" (5 0). What
				// is gained is that the rate column stays a real number, and
				// a student who sums, averages or plots it in MATLAB or
				// Octave does not get NaN for the entire remainder of the
				// series from one idle interval.
				double rate = (record.getAcked() > 0)
						? (double) record.getSent() / record.getAcked() - 1.0
						: 0.0;
				try {
					// Append within a run (each evaluate() call adds one
					// time-series row) but start fresh the first time this
					// file is touched *this run* - otherwise re-running the
					// same scenario without deleting the old results folder
					// silently doubles up every row from the previous run.
					boolean appendToExisting = !initializedFiles.add(filename);
					try (BufferedWriter writer = new BufferedWriter(new FileWriter(new File(filename), appendToExisting))) {
						String line = theUniqueEventScheduler.now().getTimeMs() + " " + record.getSent() + " " + record.getAcked()
								+ " " + rate + "\n";
						writer.write(line);
						writer.flush();
					}
				} catch (IOException e) {
					// Written once per evaluation interval for the whole run,
					// so a failure here silently punches a hole in the middle
					// of a results file rather than truncating it visibly at
					// the end - the worst shape for a file a student is going
					// to plot.
					this.error("Could not write the TCP retransmission trace to " + filename, e);
				}
				record.reset();
			}
		}
	}

	public void endOfEmulation() {
		// nothing to do here;
	}

	private class JE802TCPLossRecord {

		private int sent = 0;

		private int acked = 0;

		public void reset() {
			sent = 0;
			acked = 0;
		}

		public void increaseSent() {
			sent++;
		}

		public void increaseAcked() {
			acked++;
		}

		public int getSent() {
			return sent;
		}

		public int getAcked() {
			return acked;
		}
	}

	public void setTrafficType(int station, int port, String type) {
		Map<Integer, String> stationMap = trafficTypes.get(station);
		if (stationMap == null) {
			stationMap = new TreeMap<>();
			trafficTypes.put(station, stationMap);
		}
		stationMap.put(port, type);
	}
}
