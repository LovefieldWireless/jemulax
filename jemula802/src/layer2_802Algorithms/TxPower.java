package layer2_802Algorithms;

import layer2_80211Mac.JE802_11BackoffEntity;
import layer2_80211Mac.JE802_11Mac;
import layer2_80211Mac.JE802_11MacAlgorithm;

/**
 * A minimal transmit-power adaptation: raise power after repeated
 * collisions.
 *
 * <p>An example of the algorithm API rather than a good power-control
 * scheme - and worth reading as a counter-example, because raising power in
 * response to collisions is the *wrong* reflex. Collisions on a shared
 * medium usually mean too many stations talking, and shouting louder makes
 * that worse for everyone in range while doing nothing about the contention
 * that caused it. Contrast with the backoff mechanism, which responds to the
 * same signal by waiting longer.
 */
public class TxPower extends JE802_11MacAlgorithm {
	
	JE802_11BackoffEntity theBackoffEntityAC01;
	
	public TxPower(String name, JE802_11Mac mac) {
		super(name, mac);
		this.theBackoffEntityAC01 = this.mac.getBackoffEntity(1);
	}

	@Override
	public void compute() {
		if (this.theBackoffEntityAC01.getTheCollisionCnt() > 3) {
			if (this.mac.getPhy().getCurrentTransmitPower_dBm() < 0.0) {
				this.mac.getPhy().setCurrentTransmitPower_dBm(0.0);
			} else if (this.mac.getPhy().getCurrentTransmitPower_dBm() < 10.0) {
				this.mac.getPhy().setCurrentTransmitPower_dBm(10.0);
			}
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
