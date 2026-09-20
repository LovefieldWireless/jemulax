package layer3_network;

/**
 * The cost of one candidate hop: its expected transmission time, and what
 * switching to its channel would cost.
 *
 * <p>Both halves are needed to choose well. A hop on an idle channel may
 * have a lower transmission time but require a channel switch, during which
 * the radio can neither send nor receive - so the fastest link is not always
 * the cheapest one to use, and a route made of individually-best hops can be
 * worse than one that stays put.
 */
public class JE802MCRHopRecord {

	private final double ett;

	private final double switchingCost;

	private final int channel;

	// Multi Channel Routing Hop Record
	protected JE802MCRHopRecord(double ett, double switchingcost, int channel) {
		this.ett = ett;
		this.switchingCost = switchingcost;
		this.channel = channel;
	}

	protected int getChannel() {
		return channel;
	}

	protected double getEtt() {
		return ett;
	}

	protected double getSwitchingCost() {
		return switchingCost;
	}
}
