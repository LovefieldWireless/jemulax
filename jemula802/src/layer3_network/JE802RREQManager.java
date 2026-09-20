package layer3_network;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Random;


import kernel.JEEvent;
import kernel.JEEventHandler;
import kernel.JEEventScheduler;
import kernel.JETime;
import kernel.JETimer;
import layer2_80211Mac.JE802HopInfo;

/**
 * Rate-limits and de-duplicates AODV route requests.
 *
 * <p>Route discovery floods the network, so AODV needs two safeguards and
 * both live here. {@code isRREQSendAllowed()} throttles how often this
 * station may originate a new RREQ, preventing a station with no route from
 * saturating the medium with retries. The buffer of recently seen
 * {@code JE802RREQEntry} records, each with an expiry, suppresses
 * re-forwarding a request that has already been handled - without which a
 * single RREQ would circulate indefinitely around any cycle in the topology.
 *
 * <p>Entries expire rather than being deleted on use: a request must stay
 * remembered for long enough that copies arriving by slower paths are still
 * recognised as duplicates.
 */
public class JE802RREQManager extends JEEventHandler {

	private List<JE802RREQEntry> seenRREQs;

	private List<JE802RREQEntry> lastSentRREQs;

	private final JE802HopInfo ownAddress;

	private final JE802RouteManager manager;

	/**
	 * Route-discovery attempts made for each destination this station is
	 * still looking for, keyed by destination address. Cleared when the
	 * destination is found or abandoned - see {@link #removeRREQs}.
	 */
	private final Map<Integer, Integer> ownRreqAttempts = new HashMap<>();

	public JE802RREQManager(JE802RouteManager manager, JEEventScheduler scheduler, Random randomGen, JE802HopInfo ownAddress) {
		super(scheduler, randomGen);
		this.seenRREQs = new ArrayList<>();
		this.ownAddress = ownAddress;
		this.manager = manager;
		this.lastSentRREQs = new LinkedList<>();
	}

	protected void addRREQ(JE802RREQPacket rreq) {
		JETime expiry = theUniqueEventScheduler.now().plus(JE802RoutingConstants.PATH_DISCOVERY_TIME);
		JE802RREQEntry entry = new JE802RREQEntry(rreq, expiry);
		lastSentRREQs.add(new JE802RREQEntry(rreq, theUniqueEventScheduler.now()));
		if (lastSentRREQs.size() > JE802RoutingConstants.RREQ_RATE_LIMIT) {
			lastSentRREQs.remove(0);
		}
		if (rreq.getSA().equalsAddr(ownAddress)) {
			int destination = rreq.getDA().getAddress();
			ownRreqAttempts.merge(destination, 1, Integer::sum);
			List<Object> params = new ArrayList<>();
			params.add(entry);
			JEEvent timeout = new JEEvent("RREQ_expired", this.getHandlerId(), expiry, params);
			JETimer rreqTimeout = new JETimer(this.theUniqueEventScheduler, this.theUniqueRandomGenerator, timeout,
					this.getHandlerId());
			rreqTimeout.start(JE802RoutingConstants.PATH_DISCOVERY_TIME);
		}
		seenRREQs.add(entry);
	}

	protected List<JE802HopInfo> checkForExpriredRREQs() {
		// create a copy because list is modified during iteration
		List<JE802HopInfo> rreqList = new ArrayList<>();
		for (JE802RREQEntry entry : seenRREQs) {
			if (entry.getExpiryTime().isEarlierThan(theUniqueEventScheduler.now())) {
				rreqList.add(entry.getPacket().getDA());
			}
		}
		return rreqList;
	}

	public boolean isRREQSendAllowed() {
		if (lastSentRREQs.isEmpty() || lastSentRREQs.size() < JE802RoutingConstants.RREQ_RATE_LIMIT) {
			return true;
		}
		JETime timeOfEarliest = lastSentRREQs.get(0).getExpiryTime();
		return timeOfEarliest.isEarlierThan(new JETime(theUniqueEventScheduler.now().getTimeMs() - 1000));
	}

	@Override
	public void event_handler(JEEvent anEvent) {
		String eventName = anEvent.getName();
		if (eventName.equals("RREQ_expired")) {
			JE802RREQEntry entry = (JE802RREQEntry) anEvent.getParameterList().get(0);
			this.message("Station " + manager.getAddress() + " has expired RREQ: " + entry.getPacket().toString(), 70);
			seenRREQs.remove(entry);
			manager.expiredRREQ(entry.getPacket());
		} else {
			this.error("undefined event " + eventName + " at RREQManager, Station " + ownAddress);
		}
	}

	protected boolean hasPendingOwnRREQ() {
		for (JE802RREQEntry entry : seenRREQs) {
			if (entry.getSA().equalsAddr(ownAddress) && entry.getExpiryTime().isLaterThan(theUniqueEventScheduler.now())) {
				return true;
			}
		}
		return false;
	}

	protected boolean hasPendingRREQ(JE802HopInfo destAddr) {
		for (JE802RREQEntry entry : seenRREQs) {
			if (entry.packet.getDA().equalsAddr(destAddr) && entry.getSA().equalsAddr(ownAddress)
					&& entry.getExpiryTime().isLaterThan(theUniqueEventScheduler.now())) {
				return true;
			}
		}
		return false;
	}

	// also removes outdated RREQS from list
	protected boolean isDuplicateRREQ(JE802RREQPacket packet) {
		// A RREQ this station originated has come back around the flood. It is
		// always a duplicate, whatever else is in the list.
		//
		// This test used to sit inside the loop below, as the right-hand side
		// of an || whose left-hand side was a three-term &&. Because && binds
		// tighter than ||, the condition read (A && B && C) || self - so for
		// this station's own RREQ the body ran against whatever entry the
		// iteration happened to be on and returned a verdict computed from an
		// UNRELATED RREQ's hop count. When that entry's count was higher the
		// method answered "not a duplicate" and the station re-flooded its own
		// request; when seenRREQs was empty the loop did not run at all and it
		// did the same.
		if (packet.getSA().equalsAddr(ownAddress)) {
			return true;
		}
		List<JE802RREQEntry> old = new ArrayList<>();
		for (JE802RREQEntry entry : seenRREQs) {
			// duplicate if rreqId and source are same
			if (entry.getRREQId() == packet.getRreqId() && entry.getSA().equalsAddr(packet.getSA())
					&& entry.getExpiryTime().isLaterThan(theUniqueEventScheduler.now())) {
				// if cost of new path is lower, don't count it as duplicate
				// such that routing table gets updated accordingly
				if (JE802RoutingConstants.MCRMetricEnabled) {
					return entry.getPacket().getMcrCost() <= packet.getMcrCost();
				} else {
					return entry.getPacket().getHopCount() <= packet.getHopCount();
				}
			} else if (entry.getExpiryTime().isEarlierThan(theUniqueEventScheduler.now())) {
				old.add(entry);
			}
		}
		seenRREQs.removeAll(old);
		return false;
	}

	/**
	 * Whether this station may make another route-discovery attempt for
	 * {@code destAddr}, i.e. whether it has any of its
	 * {@link JE802RoutingConstants#RREQ_RETRIES} attempts left.
	 */
	protected boolean mayRetryRREQ(JE802HopInfo destAddr) {
		Integer attempts = ownRreqAttempts.get(destAddr.getAddress());
		// <= , not < : RREQ_RETRIES counts retries BEYOND the first attempt
		// (RFC 3561 section 6.3 - "up to a maximum of RREQ_RETRIES times"), so
		// the default of 2 permits one original request plus two retries,
		// three broadcasts in total.
		return attempts == null || attempts <= JE802RoutingConstants.RREQ_RETRIES;
	}

	protected void removeRREQs(JE802HopInfo da) {
		// The destination is resolved (or deliberately abandoned), so the next
		// time this station needs a route to it, it starts with a full budget
		// of attempts rather than inheriting an exhausted one.
		ownRreqAttempts.remove(da.getAddress());
		List<JE802RREQEntry> toRemove = new ArrayList<>();
		for (JE802RREQEntry entry : seenRREQs) {
			if (entry.getPacket().getDA().equalsAddr(da)) {
				toRemove.add(entry);
			}
		}
		seenRREQs.removeAll(toRemove);
	}

	private class JE802RREQEntry {

		private final JE802RREQPacket packet;

		private final JETime expiryTime;

		public JE802RREQEntry(JE802RREQPacket packet, JETime expiry) {
			this.packet = packet;
			this.expiryTime = expiry;
		}

		public JETime getExpiryTime() {
			return expiryTime;
		}

		public JE802RREQPacket getPacket() {
			return packet;
		}

		public long getRREQId() {
			return packet.getRreqId();
		}

		public JE802HopInfo getSA() {
			return packet.getSA();
		}

		@Override
		public String toString() {
			return packet.toString() + " Expires: " + expiryTime;
		}
	}
}
