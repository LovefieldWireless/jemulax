package layer3_network;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import layer0_medium.JEWirelessChannel;

/**
 * Tracks per-link delivery success so the channel manager can prefer links
 * that actually work.
 *
 * <p>A link that needs three retries to deliver is worse than one that
 * succeeds first time, even though both eventually deliver - and hop count
 * alone cannot see that difference. This is what lets route selection
 * account for link quality rather than only path length.
 */
public class JE802RoutingStatistics {

	// per channel, per neighbor
	private Map<Integer, Map<Integer, Double>> linkFailureProbabilities;

	public JE802RoutingStatistics(List<JEWirelessChannel> channels) {
		linkFailureProbabilities = new HashMap<>();
		for (JEWirelessChannel channel : channels) {
			Map<Integer, Double> linkfailures = new HashMap<>();
			linkFailureProbabilities.put(channel.getChannelNumber(), linkfailures);
		}
	}

	public void addPacketReport(int channel, int destination, boolean delivered, int retries) {
		Map<Integer, Double> probabilitiesPerLink = linkFailureProbabilities.get(channel);
		Double probability = probabilitiesPerLink.get(destination);
		if (probability == null) {
			probabilitiesPerLink.put(destination, 0.0);
			probability = 0.0;
		}

		// exponentially-weighted moving average of the failure probability:
		// each retry is one more failed-attempt sample (pulls towards 1.0),
		// each iteration compounding on the previous one, not on the original value.
		double pNew = probability;
		for (int i = 0; i < retries; i++) {
			pNew = 0.99 * pNew + 0.01 * 1.0;
		}
		if (delivered) {
			pNew = 0.99 * pNew;
		}
		pNew = Math.min(pNew, 1);
		probabilitiesPerLink.put(destination, pNew);
	}

	public double getETT(int channel, int destination) {
		Map<Integer, Double> linkFailureProb = linkFailureProbabilities.get(channel);
		Double prob = linkFailureProb.get(destination);
		if (prob == null) {
			prob = 0.0;
		}
		double etx = 1 / (1 - prob);
		double bytePerSecond = 54 / 8.0 * 1E6; // assumes highest phymode
		double ett = etx * (1024 / bytePerSecond);
		return ett;
	}
}
