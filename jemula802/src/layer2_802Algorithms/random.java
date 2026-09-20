package layer2_802Algorithms;

import layer2_80211Mac.JE802_11Mac;
import layer2_80211Mac.JE802_11MacAlgorithm;

import statistics.JERandomVar;

/**
 * Draws and prints a random number each iteration.
 *
 * <p>A smoke test for the algorithm API and for the shared random generator.
 * Its real use is showing that randomness must come from
 * {@code theUniqueRandomGenerator} rather than from {@code Math.random()} -
 * the simulator is reproducible only because every draw goes through one
 * seeded source, and a student's algorithm that reaches for its own breaks
 * that for the whole run.
 */
public class random extends JE802_11MacAlgorithm {
	
	private JERandomVar theRandomVar;

	public random(String name, JE802_11Mac mac) {
		super(name, mac);
		this.theRandomVar = new JERandomVar(this.theUniqueRandomGenerator, "Uniform", 0.0, 10.0);
	}
	
	@Override
	public void compute() {
		message("random number between 0 and 10: " + this.theRandomVar.nextvalue());
	}
	
	@Override
	public void plot() {
		// Intentionally empty: this algorithm has nothing to plot.
		// plot() is called once at the end of a run for algorithms that
		// want to draw their own JFreeChart window; overriding it with
		// an empty body is the normal way to opt out.
	}

}
