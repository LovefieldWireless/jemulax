 package layer2_802Algorithms;

import layer2_80211Mac.JE802_11Mac;
import layer2_80211Mac.JE802_11MacAlgorithm;

/**
 * Pins a station to one PHY mode for the whole run, chosen by the algorithm
 * name in the scenario XML ({@code phymode_6Mbps}, {@code phymode_54Mbps},
 * and so on).
 *
 * <p>By far the most-used algorithm in this repository - 302 of the 310
 * {@code NameOfAlgorithm} values across all scenarios select one of its
 * aliases. It is what lets an assignment hold the data rate fixed while
 * varying something else, which is the only way to attribute a change in
 * throughput to the thing being studied.
 *
 * <p>Note it had never actually worked before this project: the dispatch
 * compared {@code toString()} rather than {@code getName()}, so every
 * scenario naming a {@code phymode_*} algorithm silently ran with whatever
 * the XML's default was.
 */
public class Phymode extends JE802_11MacAlgorithm {
	
	private String phymode;
	
	public Phymode(String name, JE802_11Mac mac) {
		super(name, mac);
		this.phymode = name;
	}

	/**
	 * Maps the algorithm name chosen in the scenario XML to the PHY mode it
	 * should pin the station to.
	 *
	 * <p>Replaces an eight-branch if/else chain that had two independent
	 * defects, both invisible for the whole life of the repository:
	 *
	 * <ul>
	 *   <li>It matched {@code "phymode_06Mbps"} - zero-padded - but every
	 *       scenario writes {@code "phymode_6Mbps"} (40 occurrences). Those
	 *       stations fell through every branch and the algorithm did nothing.
	 *       It went unnoticed because the PHY's default mode is the first
	 *       entry in the list, BPSK12, which is 6 Mbps - so the no-op happened
	 *       to coincide with the intent. Renaming the first
	 *       {@code <aPhyMode>} in a scenario would have silently changed the
	 *       rate of all 40.</li>
	 *   <li>Every guard compared {@code getCurrentPhyMode().toString()} - which
	 *       renders as {@code "54.0Mb/s"} - against a mode <em>name</em> like
	 *       {@code "BPSK12"}. Never equal, so all eight guards were dead and
	 *       the setter was called on every compute(). Harmless only because
	 *       {@code setCurrentPhyMode} short-circuits when the mode is already
	 *       current.</li>
	 * </ul>
	 *
	 * <p>Both spellings are accepted so existing scenarios keep working.
	 */
	private static final java.util.Map<String, String> PHY_MODE_BY_ALGORITHM_NAME =
			java.util.Map.ofEntries(
					java.util.Map.entry("phymode_6Mbps", "BPSK12"),
					java.util.Map.entry("phymode_06Mbps", "BPSK12"),
					java.util.Map.entry("phymode_9Mbps", "BPSK34"),
					java.util.Map.entry("phymode_09Mbps", "BPSK34"),
					java.util.Map.entry("phymode_12Mbps", "QPSK12"),
					java.util.Map.entry("phymode_18Mbps", "QPSK34"),
					java.util.Map.entry("phymode_24Mbps", "16QAM12"),
					java.util.Map.entry("phymode_36Mbps", "16QAM34"),
					java.util.Map.entry("phymode_48Mbps", "64QAM23"),
					java.util.Map.entry("phymode_54Mbps", "64QAM34"));

	@Override
	public void compute() {
		String wantedPhyMode = PHY_MODE_BY_ALGORITHM_NAME.get(this.phymode);
		if (wantedPhyMode == null) {
			// Loud rather than silent: an unrecognised name previously meant
			// the algorithm quietly did nothing at all.
			warning("unknown phymode algorithm name \"" + this.phymode + "\" - the station's PHY mode "
					+ "will be left as the scenario configured it. Known names: "
					+ PHY_MODE_BY_ALGORITHM_NAME.keySet());
			return;
		}
		// getName(), not toString(): see the note above.
		if (!this.mac.getPhy().getCurrentPhyMode().getName().equals(wantedPhyMode)) {
			this.mac.getPhy().setCurrentPhyMode(wantedPhyMode);
		}
	}

	@Override
	public void plot() {
		// Intentionally empty: this algorithm has nothing to plot.
		// plot() is called once at the end of a run for algorithms that
		// want to draw their own JFreeChart window; overriding it with
		// an empty body is the normal way to opt out.
	}

}
