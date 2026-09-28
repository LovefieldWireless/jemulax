package emulator;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.HashMap;
import java.util.TreeMap;
import java.util.Map;

import kernel.JETime;
import kernel.JEmulaFatalException;

/**
 * Accumulates how long each station's radio spent transmitting, receiving
 * and idle, and writes a per-station and overall energy report.
 *
 * <p>The point it makes is that idle is not free. A radio that hears the
 * medium but is not using it still burns power, and for most of a typical
 * scenario that is what every station is doing - so the overall figure is
 * usually dominated by stations that sent nothing at all. That is the
 * result worth looking at, and it is why the report separates the three
 * states rather than reporting one total.
 *
 * <p>Only samples after the evaluation start time are counted, so a
 * scenario's warm-up does not distort the energy figures the way it would
 * distort throughput.
 */
public class JE802PowerEval {

	private String path2Results;

	private JETime evalStartTime;

	private JETime evalEndTime;

	// TreeMap: this is iterated to write the power results, so its order is
	// the row order of a file a student reads. HashMap order is unspecified.
	private Map<Integer, Map<Integer, JE802PowerMeter>> powerConsumptions = new TreeMap<>();

	public JE802PowerEval(String path2Results, JETime evaluationStart, JETime evaluationEnd) {
		this.path2Results = path2Results;
		this.evalStartTime = evaluationStart;
		this.evalEndTime = evaluationEnd;
	}

	public void recordPowerTx(int station, int phyId, JETime when, JETime duration) {
		if (when.isLaterThan(evalStartTime)) {
			Map<Integer, JE802PowerMeter> stationMap = powerConsumptions.get(station);
			if (stationMap == null) {
				stationMap = new TreeMap<>();
				powerConsumptions.put(station, stationMap);
			}
			JE802PowerMeter powerMeter = stationMap.get(phyId);
			if (powerMeter == null) {
				powerMeter = new JE802PowerMeter(evalEndTime.minus(evalStartTime));
				stationMap.put(phyId, powerMeter);
			}
			powerMeter.addPowerTx(when, duration);
		}
	}

	public void recordPowerRx(int station, int phyId, JETime when, JETime duration) {
		if (when.isLaterThan(evalStartTime)) {
			Map<Integer, JE802PowerMeter> stationMap = powerConsumptions.get(station);
			if (stationMap == null) {
				stationMap = new TreeMap<>();
				powerConsumptions.put(station, stationMap);
			}
			JE802PowerMeter powerMeter = stationMap.get(phyId);
			if (powerMeter == null) {
				powerMeter = new JE802PowerMeter(evalEndTime.minus(evalStartTime));
				stationMap.put(phyId, powerMeter);
			}
			powerMeter.addPowerRx(when, duration);
		}
	}

	public void evaluatePowerConsumption() {
		// Write power Files
		double totalRxPowerConsumption = 0.0;
		double totalTxPowerConsumption = 0.0;
		double totalIdlePowerConsumption = 0.0;
		for (Integer addr : powerConsumptions.keySet()) {
			File powerFile = new File(path2Results + "/power_Station " + addr + ".txt");
			try (FileWriter powerFileWriter = new FileWriter(powerFile)) {
				Map<Integer, JE802PowerMeter> powerAtStation = powerConsumptions.get(addr);
				int i = 1;
				double stationTotal = 0.0;
				for (JE802PowerMeter meter : powerAtStation.values()) {
					String id = "Station " + addr + " Phy " + i;
					// Named for what they hold. These were `tx` holding the Rx
					// line and `rx` holding the Tx line - the emitted text was
					// right, but anyone editing here would trust the names.
					String rxLine = id + " Rx: " + meter.getRxTotalConsumption_J() + " J\n";
					String txLine = id + " Tx: " + meter.getTxTotalConsumption_J() + " J\n";
					String idle = id + " Idle: " + meter.getIdleConsumption_J() + " J\n";
					String total = id + " Total: " + meter.getTotalConsumption_J() + " J\n";
					powerFileWriter.append(rxLine);
					powerFileWriter.append(txLine);
					powerFileWriter.append(idle);
					powerFileWriter.append(total);
					totalRxPowerConsumption += meter.getRxTotalConsumption_J();
					totalTxPowerConsumption += meter.getTxTotalConsumption_J();
					totalIdlePowerConsumption += meter.getIdleConsumption_J();
					stationTotal += meter.getTotalConsumption_J();
					i++;
				}
				powerFileWriter.append("Station " + addr + " Total " + stationTotal + " J\n");
			} catch (IOException e) {
				// These files ARE the result of the run. Printing and carrying
				// on left a truncated per-station report behind, with the
				// stack trace scrolled off the top of the console by the
				// remaining stations - so the failure looked like a complete
				// set of results that happened to be missing a few rows.
				throw new JEmulaFatalException(
						"Could not write the per-station power report under " + path2Results, e);
			}
		}
		File powerFile = new File(path2Results + "/power_Overall.txt");
		try (FileWriter powerFileWriter = new FileWriter(powerFile)) {
			powerFileWriter.append("Overall Rx: " + totalRxPowerConsumption + " J\n");
			powerFileWriter.append("Overall Tx: " + totalTxPowerConsumption + " J\n");
			powerFileWriter.append("Overall Idle: " + totalIdlePowerConsumption + " J\n");
			powerFileWriter.append("Overall: " + (totalTxPowerConsumption + totalRxPowerConsumption + totalIdlePowerConsumption)
					+ " J\n");
		} catch (IOException e) {
			throw new JEmulaFatalException(
					"Could not write " + powerFile.getPath(), e);
		}
	}

	private class JE802PowerMeter {

		private double rxTotalConsumption_J = 0.0;

		private double txTotalConsumption_J = 0.0;

		private final double txPowerLevel_W = 1.280;

		private final double rxPowerLevel_W = 0.820;

		private final double idlePowerLevel_W = 0.045;

		private double activeDuration_ms = 0.0;

		private final JETime evaluationLength;

		public JE802PowerMeter(JETime evaluationLength) {
			this.evaluationLength = evaluationLength;
		}

		// when intended for possible later use, if a more complex model would
		// be needed
		public void addPowerTx(JETime when, JETime duration) {
			txTotalConsumption_J += duration.getTimeS() * txPowerLevel_W;
			activeDuration_ms += duration.getTimeMs();
		}

		// when intended for possible later use, if a more complex model would
		// be needed
		public void addPowerRx(JETime when, JETime duration) {
			rxTotalConsumption_J += duration.getTimeS() * rxPowerLevel_W;
			activeDuration_ms += duration.getTimeMs();
		}

		public double getRxTotalConsumption_J() {
			return rxTotalConsumption_J;
		}

		public double getIdleConsumption_J() {
			double idleTime_S = (evaluationLength.getTimeMs() - activeDuration_ms) / 1000;
			return idleTime_S * idlePowerLevel_W;
		}

		public double getTxTotalConsumption_J() {
			return txTotalConsumption_J;
		}

		public double getTotalConsumption_J() {
			return rxTotalConsumption_J + txTotalConsumption_J + getIdleConsumption_J();
		}

		/**
		 * Total energy in watt-hours.
		 *
		 * <p>Was dead code (no callers, silenced with
		 * {@code @SuppressWarnings("unused")}) AND wrong: it returned only the
		 * <em>transmit</em> energy, ignoring receive and idle, despite being
		 * named "total". Corrected so whoever wires it up does not inherit a
		 * silently-wrong number.
		 */
		public double getTotalConsumption_Wh() {
			return getTotalConsumption_J() / 3600;
		}
	}
}
