package layer2_802Algorithms;

import layer2_80211Mac.JE802_11Mac;
import layer2_80211Mac.JE802_11MacAlgorithm;

/**
 * The no-op MAC algorithm: leaves every parameter exactly as the scenario
 * XML configured it.
 *
 * <p>Selecting this is a positive choice, not an absence of one - it is how
 * a scenario says "no station-side adaptation, measure the configuration as
 * written". Most baseline scenarios use it, which is what makes them
 * reproducible reference points for the ones that do adapt.
 */
public class None extends JE802_11MacAlgorithm {
	
	public None(String name, JE802_11Mac mac) {
		super(name, mac);
	}
	
	@Override
	public void compute() {
		// Intentionally empty. "None" is the deliberate no-op algorithm -
		// selecting it means the station's MAC parameters are left exactly as
		// the scenario XML configured them, with nothing adapting them at
		// runtime. The empty body IS the behaviour, not unfinished work.
	}
	
	@Override
	public void plot() {
		// Intentionally empty: this algorithm has nothing to plot.
		// plot() is called once at the end of a run for algorithms that
		// want to draw their own JFreeChart window; overriding it with
		// an empty body is the normal way to opt out.
	}

}
