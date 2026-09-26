package layer2_802Algorithms;

import layer2_80211Mac.JE802_11BackoffEntity;
import layer2_80211Mac.JE802_11Mac;
import layer2_80211Mac.JE802_11MacAlgorithm;

/**
 * Example MAC algorithm for the station of BSS 2.
 *
 * <p><b>A template, not production code</b>, and near-identical to its
 * siblings on purpose - see {@link Bss1AccessPoint} for why that
 * duplication is deliberate rather than something to consolidate. Nothing in
 * the repository instantiates it; it exists to be copied as the starting
 * point for a student's own algorithm.
 */
public class Bss2Station extends JE802_11MacAlgorithm {
	
	private JE802_11BackoffEntity theBackoffEntity;
		
	private int theBSS;
	
	private int step;
	
	public Bss2Station(String name, JE802_11Mac aMac) {
		super(name, aMac);
		this.theBSS = 2;
		this.theBackoffEntity = this.mac.getBackoffEntity(theBSS);
		this.step = 0;
	}
	
	@Override
	public void compute() {
		this.step++;
	}
	
	@Override
	public void plot() {
	}

}
