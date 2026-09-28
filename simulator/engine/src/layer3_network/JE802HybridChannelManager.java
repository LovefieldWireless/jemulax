package layer3_network;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Random;


import station.JE802Sme;

import kernel.JEEvent;
import kernel.JEEventHandler;
import kernel.JEEventScheduler;
import kernel.JETime;
import layer0_medium.JEWirelessChannel;
import layer2_80211Mac.JE802HopInfo;

/**
 * Decides which channel a station should sit on, for multi-channel scenarios.
 *
 * <p>"Hybrid" because a station cannot simply pick the quietest channel: it
 * still has to be reachable. The manager therefore balances two competing
 * pressures - moving to a channel with lower measured usage
 * ({@code getChannelUsage}) versus staying where its neighbours can hear it -
 * and periodically re-evaluates as conditions change, switching via
 * {@code switchTo} which ultimately drives the PHY's
 * {@code PHY_ChannelSwitch_req}.
 *
 * <p>Because a switching station is deaf to the channel it just left,
 * broadcasts have to be handled explicitly: {@code broadcastIPPacketAll}
 * sends across every channel in use, while {@code broadcastIPPacketChannel}
 * targets one. Routing control traffic uses the former so that route
 * discovery is not silently confined to the sender's current channel.
 *
 * <p>Note this class is coupled fairly tightly to {@link JE802RouteManager}
 * (they exchange state directly rather than through events). Untangling that
 * was assessed during the cleanup phases and deliberately deferred - most of
 * the shared state would simply move across the new boundary, and there is
 * no per-branch test coverage here to refactor against.
 */
public class JE802HybridChannelManager extends JEEventHandler implements
JE802IChannelManager {

	private final JE802Sme theSme;

	// packet queues for each channel
	private final Map<Integer, List<JE802QueueEntry>> packetQueues;

	// list of available Channels
	private final List<JEWirelessChannel> availableChannels;

	// statistics about channel usages
	private final Map<Integer, List<JE802UsageEntry>> channelUsagesTime;

	private final Map<Integer, Integer> dataSizeOnChannel;

	private int fixedChannel;

	private JETime fixedSwitchingUntil = new JETime(0.0);

	private int switchableChannel;

	private JETime switchingUntil = new JETime(0.0);

	// current state, broadcasting or uni casting, broadcast packets have
	// priority
	private JEHybridChannelState state;

	public JE802HybridChannelManager(final JE802Sme aSme,
			final Random aGenerator, final JEEventScheduler aScheduler) {
		super(aScheduler, null);
		this.theSme = aSme;
		this.theSme.setChannelHandlerId(getHandlerId());
		this.theUniqueRandomGenerator = aGenerator;
		this.availableChannels = this.theSme.getAvailableChannels();
		this.packetQueues = new HashMap<>();
		this.channelUsagesTime = new HashMap<>();
		this.dataSizeOnChannel = new HashMap<>();
		this.state = new JEUnicastState();
		int lowestChannelNr = Integer.MAX_VALUE;
		int highestChannelNr = Integer.MIN_VALUE;
		for (JEWirelessChannel channel : this.availableChannels) {
			List<JE802QueueEntry> packetList = new ArrayList<>();
			this.packetQueues.put(channel.getChannelNumber(), packetList);
			List<JE802UsageEntry> entryList = new LinkedList<>();
			this.channelUsagesTime.put(channel.getChannelNumber(), entryList);
			this.dataSizeOnChannel.put(channel.getChannelNumber(), 0);
			lowestChannelNr = Math.min(lowestChannelNr, channel.getChannelNumber());
			highestChannelNr = Math.max(highestChannelNr, channel.getChannelNumber());
		}
		// BUG FIX: these two were never initialized, so they defaulted to 0 -
		// which is not a real channel number. The very first broadcast then
		// did channelUsagesTime.get(0), got null, and threw a
		// NullPointerException before any route could be discovered, i.e.
		// enabling routing at all crashed the run immediately. That is almost
		// certainly why every scenario in this repository ships with
		// routingEnabled="false".
		//
		// The fixed channel is seeded to the channel this station's PHY is
		// ACTUALLY on, not merely the lowest one that exists. Seeding it to
		// the lowest (a first cut at this fix) meant a station whose PHY sat
		// on channel 6 still advertised and queued for channel 1 - a channel
		// nobody was listening on - until the switching logic happened to
		// move it. The switchable channel starts on the highest available,
		// matching how checkSwitch later moves it toward the busiest.
		//
		// Safe with respect to GUIDE.md rule 1: routing is disabled in every
		// pre-existing golden-master scenario, so this code is unreachable
		// there and no baseline output can move. Verified by a full run.
		if (!this.availableChannels.isEmpty()) {
			Integer phyChannel = this.theSme.getChannelsInUse();
			this.fixedChannel = (phyChannel != null && this.channelUsagesTime.containsKey(phyChannel))
					? phyChannel
					: lowestChannelNr;
			this.switchableChannel = highestChannelNr;
		}
	}


	@Override
	public void broadcastIPPacketAll(final JE802IPPacket packet) {
		// do not further broadcast packet if TTL not big enough
		if (packet.getTTL() >= 1) {
			if (this.state instanceof JEUnicastState) {
				this.state = new JEBroadcastState();
			}
			this.state.sendPacket(packet, null);
		}
	}

	@Override
	public void event_handler(final JEEvent anEvent) {
		String anEventName = anEvent.getName();
		if (anEventName.equals("Channel_Switched_ind")) {
			state = state.handleChannelSwitched(anEvent);
		} else if (anEventName.equals("broadcast_sent")) {
			state = state.handleBroadcastSent(anEvent);
			if (state instanceof JEUnicastState) {
				state.handleBroadcastSent(anEvent);
			}
		} else if (anEventName.equals("Channel_Switch_req")) {
			state = state.handleChannelSwitchReq(anEvent);
		} else if (anEventName.equals("push_back_packet")) {
			JE802IPPacket packet = (JE802IPPacket) anEvent.getParameterList()
					.get(0);
			Integer channel = (Integer) anEvent.getParameterList().get(1);
			Integer da = (Integer) anEvent.getParameterList().get(2);
			JE802HopInfo nextHop = new JE802HopInfo(da, channel);
			List<JE802QueueEntry> queue = packetQueues.get(channel);
			if (queue != null) {
				// At the FRONT: a pushed-back packet was already at the head of
				// the MAC's queue, so putting it behind everything else would
				// reorder the flow it belongs to.
				queue.add(0, new JE802QueueEntry(packet, nextHop));
			}
		} else {
			// error(), like every other event_handler in the engine. This
			// printed to stderr and carried on, which meant an event this
			// class does not understand produced a full, plausible-looking
			// set of results with one line scrolled off the top of the
			// console - the same failure shape as the missing-algorithm bug
			// that was made fatal in JE802_11Mlme.
			//
			// Measured before changing: running the only scenario that
			// reaches this class (examples/HelloWorld_FourStations_routing)
			// emits none of the three messages this class used to print, so
			// making them fatal cannot turn a passing scenario into a
			// failing one.
			this.error("undefined event '" + anEventName + "' at the hybrid channel manager");
		}
	}

	@Override
	public void broadcastIPPacketChannel(final JE802IPPacket packet,
			final int channel) {
		// Aborting rather than printing and returning: a caller that reaches
		// here believes it has broadcast a packet, and would go on to wait for
		// responses to a transmission that never happened. An unimplemented
		// method that quietly does nothing is worse than one that is missing.
		this.error("broadcastIPPacketChannel is not implemented - "
				+ "no caller has needed per-channel broadcast until now");
	}

	@Override
	public double getChannelUsage(final int channel) {
		JEWirelessChannel aChannel = null;
		for (JEWirelessChannel chan : this.availableChannels) {
			if (chan.getChannelNumber() == channel) {
				aChannel = chan;
			}
		}
		if (aChannel != null) {
			List<JE802UsageEntry> usages = this.channelUsagesTime.get(aChannel
					.getChannelNumber());
			if (!usages.isEmpty()) {
				if (usages.size() > JE802RoutingConstants.USAGE_WINDOW) {
					int fistSize = usages.get(0).getSize();
					usages.remove(0);
					Integer newSize = dataSizeOnChannel.get(channel) - fistSize;
					dataSizeOnChannel.put(channel, newSize);
				}
				int sizeSum = dataSizeOnChannel.get(channel);

				double interval = theUniqueEventScheduler.now().getTimeMs()
						- usages.get(0).getExpiryTime().getTimeMs();
				if (interval <= 0.0) {
					// No elapsed time to measure a rate over: the oldest usage
					// still retained was recorded at this very instant. Used to
					// divide by zero and return Infinity, which does not stay
					// put - broadcast() computes a switching cost as
					// (1 - channelUsage), so an infinite usage makes that
					// -Infinity and poisons the MCR metric the routing layer
					// ranks paths by. Same shape as the Infinity that used to
					// head every throughput file; same answer.
					return 0.0;
				}
				double bytesPerSecond = sizeSum / (interval / 1000);
				double maxBytesPerSecond = 6750000;
				double usage = bytesPerSecond / maxBytesPerSecond;
				return usage;
			}
			return 0.0;
		}
		return 0.0;
	}

	@Override
	public int getFirstChannelNo() {
		return this.fixedChannel;
	}

	private boolean isSwitching() {
		return this.switchingUntil.isLaterThan(this.theUniqueEventScheduler
				.now())
				|| this.fixedSwitchingUntil
				.isLaterThan(this.theUniqueEventScheduler.now());
	}

	private boolean isSwitchingSwitchable() {
		return this.switchingUntil.isLaterThan(this.theUniqueEventScheduler.now());
	}

	private boolean isSwitchingFixed() {
		return this.fixedSwitchingUntil.isLaterThan(this.theUniqueEventScheduler.now());
	}

	private void switchFromTo(final int from, final int to, final JETime when) {
		if (isSwitching()) {
			// warning(), not error(): unlike the three checks below this is a
			// timing overlap rather than a contradiction, and the switch that
			// follows is still well defined. It goes through the logging
			// channel so it carries the station and simulated time, which a
			// bare stderr line did not.
			this.warning("channel switch requested while one is already in progress");
		}
		if (from == this.fixedChannel) {
			this.error("Trying to change fixed channel");
		} else if (to == this.fixedChannel) {
			this.error("Trying to change the switchable channel to the fixed channel");
		} else if (from == to) {
			this.error("Trying to change channel to same channel");
			return;
		}
		List<Object> parameterList = new ArrayList<>();
		parameterList.add(from);
		parameterList.add(to);
		this.switchingUntil = when;
		this.send(new JEEvent("Channel_Switch_req", this.theSme,
				this.switchingUntil, parameterList));
		this.send(new JEEvent("Channel_Switched_ind", getHandlerId(),
				this.switchingUntil, parameterList));
	}

	@Override
	public void switchTo(final int channeNum) {
		this.error("Switch to not implemented, should not be called");
	}

	@Override
	public void switchToNextChannel() {
		int maxChannelNr = 0;
		int maxSize = 0;
		for (JEWirelessChannel channel : this.availableChannels) {
			if (channel.getChannelNumber() != this.fixedChannel
					&& channel.getChannelNumber() != this.switchableChannel
					&& this.packetQueues.get(channel.getChannelNumber()).size() > maxSize) {
				maxSize = this.packetQueues.get(channel.getChannelNumber())
						.size();
				maxChannelNr = channel.getChannelNumber();
			}
		}
		// only switch if not already on the channel with the biggest number of
		// packets in queue, and not currently switching
		if (maxSize > 0 && this.switchableChannel != maxChannelNr
				&& this.fixedChannel != maxChannelNr && !isSwitching()) {
			switchFromTo(
					this.switchableChannel,
					maxChannelNr,
					this.theUniqueEventScheduler.now().plus(
							JE802RoutingConstants.CHANNEL_SWITCHING_DELAY));
			this.switchableChannel = maxChannelNr;
		} else {
			this.send(new JEEvent("Channel_Switch_req", getHandlerId(),
					this.theUniqueEventScheduler.now().plus(
							JE802RoutingConstants.MAX_SWITCHING_INTERVAL)));
		}
	}

	@Override
	public String toString() {
		return "ChannelMgr station " + this.theSme.getAddress();
	}

	@Override
	// send packet to address specified in nextHop
	public void unicastIPPacket(final JE802IPPacket packet,
			final JE802HopInfo nextHop) {
		if (packet.getTTL() >= 1) {
			if (state instanceof JEBroadcastState) {
				JEBroadcastState broadState = (JEBroadcastState) state;
				if (broadState.getBroadcastStart().isEarlierThan(
						theUniqueEventScheduler.now().minus(new JETime(20.0)))) {
					this.state = new JEUnicastState();
					this.state.sendPacket(packet, nextHop);
				}
				List<JE802QueueEntry> queue = this.packetQueues.get(nextHop
						.getChannel());
				queue.add(new JE802QueueEntry(packet, nextHop));
			} else {
				this.state.sendPacket(packet, nextHop);
			}
		}
	}

	private void addUsage(int length, int channel) {
		JE802UsageEntry usage = new JE802UsageEntry(length,
				this.theUniqueEventScheduler.now());
		channelUsagesTime.get(channel).add(usage);
		Integer newSize = dataSizeOnChannel.get(channel) + length;
		dataSizeOnChannel.put(channel, newSize);
	}

	@Override
	// checks whether to switch the fixed channel to a new channel or not
	public int checkFixedSwitch(
			final Map<Integer, Integer> neighborhoodChannelUsages) {
		int min = Integer.MAX_VALUE;
		// determine the minimal number of neighbors
		int minChannelNr = 0;
		for (JEWirelessChannel channel : availableChannels) {
			Integer count = neighborhoodChannelUsages.get(channel
					.getChannelNumber());
			if (count == null) {
				count = 0;
			}
			if (count < min) {
				min = count;
				minChannelNr = channel.getChannelNumber();
			}
		}
		// put all channels with this minimal number of neighbors into a list
		List<Integer> minimalChannels = new ArrayList<>();
		for (JEWirelessChannel channel : availableChannels) {
			Integer count = neighborhoodChannelUsages.get(channel
					.getChannelNumber());
			if (count != null) {
				if (count == min) {
					minimalChannels.add(channel.getChannelNumber());
				}
			} else {
				minimalChannels.add(channel.getChannelNumber());
			}
		}
		// of all the channels which have minimal number of neighbors, select
		// one of them randomly
		// this is done because if just the first one is taken, the channels are
		// not uniformly distributed and more stations occupy the lower numbered
		// channels, which is suboptimal
		if (minimalChannels.size() > 1) {
			minChannelNr = minimalChannels.get(theUniqueRandomGenerator
					.nextInt(minimalChannels.size()));
		}
		// only switch with a certain probability
		double rand = theUniqueRandomGenerator.nextDouble();
		if (rand <= JE802RoutingConstants.switchProbability) {
			if (minChannelNr != this.fixedChannel
					&& minChannelNr != this.switchableChannel) {
				List<Object> parameterList = new ArrayList<>();
				parameterList.add(this.fixedChannel);
				parameterList.add(minChannelNr);
				this.fixedSwitchingUntil = this.theUniqueEventScheduler.now()
						.plus(JE802RoutingConstants.CHANNEL_SWITCHING_DELAY);
				this.send(new JEEvent("Channel_Switch_req", this.theSme,
						this.fixedSwitchingUntil, parameterList));
				this.send(new JEEvent("Channel_Switched_ind", this
						.getHandlerId(), this.fixedSwitchingUntil,
						parameterList));
				this.message("Station " + this.theSme.getAddress()
						+ " switching fixed channel from " + this.fixedChannel
						+ " to " + minChannelNr);
				this.fixedChannel = minChannelNr;
				return minChannelNr;
			}
		}
		return this.fixedChannel;
	}

	private class JE802QueueEntry {

		private final JE802IPPacket packet;

		private final JE802HopInfo nextHop;

		public JE802QueueEntry(final JE802IPPacket packet,
				final JE802HopInfo nextHop) {
			this.packet = packet;
			this.nextHop = nextHop;
		}

		public JE802HopInfo getNextHop() {
			return this.nextHop;
		}

		public JE802IPPacket getPacket() {
			return this.packet;
		}

		@Override
		public boolean equals(Object obj) {
			if (obj instanceof JE802IPPacket) {
				JE802IPPacket otherPacket = (JE802IPPacket) obj;
				return otherPacket == this.packet;
			}
			return false;
		}

		@Override
		public int hashCode() {
			// equals() compares by the wrapped packet's identity, so the hash
			// must be derived from that same packet to keep the contract intact.
			return this.packet.hashCode();
		}

		@Override
		public String toString() {
			return "QueueEntry: " + this.packet + " NextHop: " + this.nextHop;
		}
	}

	private class JE802UsageEntry {

		private final JETime expiryTime;

		private final int size;

		public JE802UsageEntry(final int size, final JETime expiryTime) {
			this.size = size;
			this.expiryTime = expiryTime;
		}

		public JETime getExpiryTime() {
			return this.expiryTime;
		}

		public int getSize() {
			return this.size;
		}

		@Override
		public String toString() {
			return this.size + " at " + this.expiryTime;
		}
	}

	private class JEBroadcastState extends JEHybridChannelState {

		// queue for broadcast, special because broadcasts are sent on all
		// channels
		private final List<JE802IPPacket> broadcastQueue = new ArrayList<>();

		private final JETime broadcastStart = theUniqueEventScheduler.now();

		private List<JEWirelessChannel> toSendBroadcastChannels = new ArrayList<>(
				availableChannels);

		@Override
		protected JEHybridChannelState handleBroadcastSent(JEEvent event) {
			Integer channelNo = (Integer) event.getParameterList().get(0);
			markBroadcastDoneOn(channelNo);

			if (toSendBroadcastChannels.isEmpty()) {
				return startNextQueuedBroadcast();
			}
			// Nothing to do if the broadcast just went out on the fixed
			// channel: only the switchable radio can be moved, and it is
			// already where it needs to be.
			if (channelNo == fixedChannel) {
				return this;
			}
			if (!isSwitchingSwitchable()) {
				JEHybridChannelState finished = followBroadcastWithSwitchableRadio();
				if (finished != null) {
					return finished;
				}
			}
			return this;
		}

		/** Records that this broadcast has now gone out on {@code channelNo}. */
		private void markBroadcastDoneOn(final Integer channelNo) {
			for (int i = 0; i < toSendBroadcastChannels.size(); i++) {
				JEWirelessChannel channel = toSendBroadcastChannels.get(i);
				if (channel.getChannelNumber() == channelNo) {
					toSendBroadcastChannels.remove(i);
					break;
				}
			}
		}

		/**
		 * Moves the switchable radio to the next channel still awaiting this
		 * broadcast.
		 *
		 * @return the state to transition to, or {@code null} to stay
		 *         broadcasting - the only channel left being the fixed one
		 *         means this broadcast is effectively done, since the other
		 *         radio covers it.
		 */
		private JEHybridChannelState followBroadcastWithSwitchableRadio() {
			if (toSendBroadcastChannels.size() == 1
					&& toSendBroadcastChannels.get(0).getChannelNumber() == fixedChannel) {
				return new JEUnicastState();
			}
			// The first channel still awaiting this broadcast that is not the
			// fixed one - the fixed channel is served by the other radio, so
			// switching the switchable radio to it would leave one channel
			// permanently unserved.
			int switchTo = fixedChannel;
			for (JEWirelessChannel candidate : toSendBroadcastChannels) {
				if (candidate.getChannelNumber() != fixedChannel) {
					switchTo = candidate.getChannelNumber();
					break;
				}
			}
			if (switchTo != switchableChannel) {
				switchFromTo(
						switchableChannel,
						switchTo,
						theUniqueEventScheduler
						.now()
						.plus(JE802RoutingConstants.CHANNEL_SWITCHING_DELAY));
				switchableChannel = switchTo;
			}
			return null;
		}

		/**
		 * Drops the broadcast that just completed and starts the next one
		 * queued, on every channel a radio is currently parked on.
		 *
		 * @return the state to transition to - back to unicast once the
		 *         broadcast queue is empty.
		 */
		private JEHybridChannelState startNextQueuedBroadcast() {
			if (!broadcastQueue.isEmpty()) {
				broadcastQueue.remove(0);
			}
			if (broadcastQueue.isEmpty()) {
				return new JEUnicastState();
			}
			toSendBroadcastChannels = new ArrayList<>(
					availableChannels);
			for (JEWirelessChannel channel : availableChannels) {
				if (channel.getChannelNumber() == fixedChannel
						&& !isSwitchingFixed()) {
					broadcast(broadcastQueue.get(0), fixedChannel,
							theUniqueEventScheduler.now());
				} else if (channel.getChannelNumber() == switchableChannel
						&& !isSwitchingSwitchable()) {
					broadcast(broadcastQueue.get(0), switchableChannel,
							theUniqueEventScheduler.now());
				}
			}
			return this;
		}

		@Override
		protected JEHybridChannelState handleChannelSwitchReq(JEEvent event) {
			// ignore the event, we don't want to switch while broadcasting
			return this;
		}

		public JETime getBroadcastStart() {
			return broadcastStart;
		}

		@Override
		protected JEHybridChannelState handleChannelSwitched(JEEvent event) {
			Integer channel = (Integer) event.getParameterList().get(1);
			if (channel == fixedChannel) {
				broadcast(this.broadcastQueue.get(0), fixedChannel,
						theUniqueEventScheduler.now());
			}
			broadcast(this.broadcastQueue.get(0), switchableChannel,
					theUniqueEventScheduler.now());
			if (toSendBroadcastChannels.isEmpty()) {
				broadcastQueue.remove(0);
				if (broadcastQueue.isEmpty()) {
					return new JEUnicastState();
				}
			}
			return this;
		}

		@Override
		protected JEHybridChannelState sendPacket(JE802IPPacket packet,
				JE802HopInfo nextHop) {
			this.broadcastQueue.add(packet);
			boolean isSwitching = isSwitching();
			if (this.broadcastQueue.size() < 2 && !isSwitching) {
				// for all available channels, send broadcast on that channel,
				// send broadcast on current channel directly now
				for (JEWirelessChannel channel : availableChannels) {
					if (channel.getChannelNumber() == fixedChannel
							&& !isSwitchingFixed()) {
						this.toSendBroadcastChannels.remove(channel);
						broadcast(packet, fixedChannel,
								theUniqueEventScheduler.now());
					} else if (channel.getChannelNumber() == switchableChannel
							&& !isSwitchingSwitchable()) {
						this.toSendBroadcastChannels.remove(channel);
						broadcast(packet, switchableChannel,
								theUniqueEventScheduler.now());
					}
				}
			} else if (!isSwitching) {
				broadcast(broadcastQueue.get(0), switchableChannel,
						theUniqueEventScheduler.now());
			}
			return this;
		}

		private void broadcast(final JE802IPPacket packet, final int channel,
				final JETime when) {
			JE802IPPacket broadcastPacket = packet;
			broadcastPacket = JE802IPPacket.copyPacket(packet);
			if (broadcastPacket instanceof JE802RREQPacket) {
				JE802RREQPacket rreq = (JE802RREQPacket) broadcastPacket;
				double channelUsage = getChannelUsage(channel);
				double switchingcost = (1 - channelUsage)
						* JE802RoutingConstants.CHANNEL_SWITCHING_DELAY
						.getTimeMs() / 1000;
				rreq.setLastHopSwitchingCost(switchingcost);
			}
			addUsage(broadcastPacket.getLength(), channel);
			List<Object> parameterList = new ArrayList<>();
			JE802HopInfo DA = new JE802HopInfo(255, channel);
			parameterList.add(DA);
			parameterList.add(broadcastPacket.getAC());
			List<JE802HopInfo> hops = new ArrayList<>();
			hops.add(DA);
			parameterList.add(hops);
			parameterList.add(broadcastPacket);
			send(new JEEvent("IP_Deliv_req", theSme, when, parameterList));
		}
	}

	private class JEUnicastState extends JEHybridChannelState {

		@Override
		protected JEHybridChannelState handleBroadcastSent(JEEvent event) {
			this.sendOutstandingPackets();
			return this;
		}

		@Override
		protected JEHybridChannelState handleChannelSwitchReq(JEEvent event) {
			switchToNextChannel();
			return this;
		}

		@Override
		protected JEHybridChannelState handleChannelSwitched(JEEvent event) {
			sendOutstandingPackets();
			return this;
		}

		private void sendOutstandingPackets() {
			// send all packets in the queue for the fixed channel
			List<JE802QueueEntry> channelQueue = packetQueues.get(fixedChannel);
			for (JE802QueueEntry entry : channelQueue) {
				addUsage(entry.getPacket().getLength(), entry.getNextHop()
						.getChannel());
				List<Object> parameterList = new ArrayList<>();
				parameterList.add(entry.getNextHop());
				parameterList.add(entry.getPacket().getAC());
				List<JE802HopInfo> hops = new ArrayList<>();
				hops.add(entry.getNextHop());
				parameterList.add(hops);
				parameterList.add(entry.getPacket());
				send(new JEEvent("IP_Deliv_req", theSme,
						theUniqueEventScheduler.now(), parameterList));
			}
			channelQueue.clear();
			// send all packets in the queue for the switchable channel
			channelQueue = packetQueues.get(switchableChannel);
			if (!channelQueue.isEmpty() && !isSwitching()) {
				for (JE802QueueEntry entry : channelQueue) {
					addUsage(entry.getPacket().getLength(), entry.getNextHop()
							.getChannel());
					List<Object> parameterList = new ArrayList<>();
					parameterList.add(entry.getNextHop());
					parameterList.add(entry.getPacket().getAC());
					List<JE802HopInfo> hops = new ArrayList<>();
					hops.add(entry.getNextHop());
					parameterList.add(hops);
					parameterList.add(entry.getPacket());
					send(new JEEvent("IP_Deliv_req", theSme,
							theUniqueEventScheduler.now(), parameterList));
				}
				channelQueue.clear();
				send(new JEEvent("Channel_Switch_req", getHandlerId(),
						theUniqueEventScheduler.now().plus(
								JE802RoutingConstants.MAX_SWITCHING_INTERVAL)));
			} else {
				switchToNextChannel();
			}
		}

		// only possible if switchable queue is empty and all other queues are
		// empty except the on for the channel to switch to
		private boolean checkFastSwitchPossible(final int chan) {
			if (isSwitching() || switchableChannel == chan
					|| fixedChannel == chan) {
				return false;
			}
			for (JEWirelessChannel channel : availableChannels) {
				int channelNum = channel.getChannelNumber();
				List<JE802QueueEntry> queue = packetQueues.get(channelNum);
				if (channelNum != chan) {
					if (!queue.isEmpty()) {
						return false;
					}
				}
			}
			return true;
		}

		@Override
		protected JEHybridChannelState sendPacket(JE802IPPacket packet,
				JE802HopInfo nextHop) {
			JE802IPPacket unicastPacket = JE802IPPacket.copyPacket(packet);

			// only transmit if medium is not switching
			if (!isSwitching()
					&& (fixedChannel == nextHop.getChannel() || switchableChannel == nextHop
					.getChannel())) {
				addUsage(unicastPacket.getLength(), nextHop.getChannel());
				List<Object> parameterList = new ArrayList<>();
				parameterList.add(nextHop);
				parameterList.add(unicastPacket.getAC());
				List<JE802HopInfo> hops = new ArrayList<>();
				hops.add(nextHop);
				parameterList.add(hops);
				parameterList.add(unicastPacket);
				send(new JEEvent("IP_Deliv_req", theSme,
						theUniqueEventScheduler.now(), parameterList));
			} else {
				List<JE802QueueEntry> queue = packetQueues.get(nextHop
						.getChannel());
				queue.add(new JE802QueueEntry(unicastPacket, nextHop));
				if (checkFastSwitchPossible(nextHop.getChannel())) {
					switchFromTo(
							switchableChannel,
							nextHop.getChannel(),
							theUniqueEventScheduler
							.now()
							.plus(JE802RoutingConstants.CHANNEL_SWITCHING_DELAY));
					switchableChannel = nextHop.getChannel();
				}
			}
			return this;
		}
	}

	private abstract class JEHybridChannelState {

		protected abstract JEHybridChannelState handleChannelSwitched(
				JEEvent event);

		protected abstract JEHybridChannelState handleBroadcastSent(
				JEEvent event);

		protected abstract JEHybridChannelState handleChannelSwitchReq(
				JEEvent event);

		protected abstract JEHybridChannelState sendPacket(
				JE802IPPacket packet, JE802HopInfo nextHop);

	}

	@Override
	public boolean hasPacketsInQueue() {
		return !packetQueues.get(switchableChannel).isEmpty();
	}

	@Override
	public void sendPacketFromQueue() {
		if (state instanceof JEUnicastState) {
			List<JE802QueueEntry> queue = packetQueues.get(switchableChannel);
			if (!queue.isEmpty()) {
				JE802QueueEntry queueEntry = queue.get(0);
				this.unicastIPPacket(queueEntry.getPacket(),
						queueEntry.getNextHop());
				queue.remove(0);
			}
		}
	}
}