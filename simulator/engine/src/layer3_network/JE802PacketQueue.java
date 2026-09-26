package layer3_network;

import java.util.ArrayList;
import java.util.List;

import kernel.JEEventScheduler;
import kernel.JEmula;
import layer2_80211Mac.JE802HopInfo;

/**
 * Holds packets that have no route yet, until one is discovered or they
 * expire.
 *
 * <p>Without it, the first packet to a new destination would simply be
 * dropped: route discovery is not instant, and something has to hold the
 * traffic that triggered it. Which is also why it needs an expiry - a
 * destination that is genuinely unreachable would otherwise accumulate
 * queued packets for the rest of the run.
 */
public class JE802PacketQueue extends JEmula {

	private List<JE802IPPacket> packetList;

	public JE802PacketQueue(JEEventScheduler scheduler) {
		this.theUniqueEventScheduler = scheduler;
		this.packetList = new ArrayList<>();
	}

	public void addPacket(JE802IPPacket packet) {
		// TODO: remove this, make queue fixed size
		if (packetList.size() < 100) {
			packetList.add(packet);
		} else {
			packetList.clear();
		}

	}

	public void discardPackets(JE802HopInfo da) {
		List<JE802IPPacket> toDiscard = new ArrayList<>();
		for (JE802IPPacket packet : packetList) {
			if (packet.getDA().equalsAddr(da)) {
				toDiscard.add(packet);
			}
		}
		packetList.removeAll(toDiscard);
	}

	public List<JE802IPPacket> getPacketsForDestination(JE802HopInfo dest) {
		List<JE802IPPacket> toRemove = new ArrayList<>();
		for (JE802IPPacket packet : packetList) {
			if (packet.getDA().equalsAddr(dest)) {
				toRemove.add(packet);
			}
		}
		packetList.removeAll(toRemove);
		return toRemove;
	}
}
