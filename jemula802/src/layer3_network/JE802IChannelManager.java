package layer3_network;

import java.util.Map;

import layer2_80211Mac.JE802HopInfo;

/**
 * How the routing layer asks for a packet to be put on the air, without
 * knowing which channel strategy is in force: AODV decides <em>where</em> a
 * packet should go, an implementation of this decides <em>on which
 * channel</em> and what that costs.
 *
 * <p><b>Multi-channel operation is experimental and not finished.</b> That is
 * not a warning about polish - it is a list of specific gaps, all of them
 * measured on 2026-09-15:
 *
 * <ul>
 *   <li>Every scenario in the repository sets
 *       {@code channelSwitchingEnabled="false"}, so none of the switching
 *       logic has ever run outside a unit test.</li>
 *   <li>{@link JE802HybridChannelManager} is constructed directly by
 *       {@code JE802RouteManager}; no scenario attribute selects a strategy.
 *       A second implementation, {@code JE802FixedChannelManager}, existed as
 *       the documented "baseline to compare against" and was unreachable - it
 *       was deleted rather than left looking usable (it is in git history).</li>
 *   <li>{@link JE802HybridChannelManager#broadcastIPPacketChannel} calls
 *       {@code error()}: the one implementation of this interface refuses one
 *       of its methods.</li>
 *   <li>{@link #hasPacketsInQueue} and {@link #sendPacketFromQueue} have no
 *       caller. They are the hook a switching radio needs so packets held
 *       while it is between channels get released, and the call site in
 *       {@code JE802RouteManager.handleEmptyQueueInd} existed only as a
 *       commented-out block. They are kept, un-called, because they are the
 *       only in-code record of what enabling this feature would require.</li>
 * </ul>
 *
 * <p>So: read the multi-channel path as a sketch. Finishing it means adding
 * strategy selection to the scenario schema, implementing the per-channel
 * broadcast, wiring the queue drain, and giving it a scenario and a baseline -
 * in that order, with a test for each.
 */
public interface JE802IChannelManager {

	public void broadcastIPPacketAll(JE802IPPacket packet);

	public void broadcastIPPacketChannel(JE802IPPacket packet, int channel);

	public double getChannelUsage(int channel);

	public int getFirstChannelNo();

	public void switchTo(int channeNum);

	public void switchToNextChannel();

	public void unicastIPPacket(JE802IPPacket packet, JE802HopInfo nextHop);

	public int checkFixedSwitch(Map<Integer, Integer> neighborhoodChannelUsages);

	public boolean hasPacketsInQueue();

	public void sendPacketFromQueue();

}
