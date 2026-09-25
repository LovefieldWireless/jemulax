package layer3_network;

import kernel.JETime;

/**
 * The AODV protocol timers and limits, in one place.
 *
 * <p>These are the numbers RFC 3561 specifies, and the ones a student would
 * change to see how a routing protocol's responsiveness trades against its
 * overhead: shorten {@code ACTIVE_ROUTE_TIMEOUT} and routes are rediscovered
 * more often (more control traffic, faster reaction to movement); lengthen
 * it and the opposite.
 *
 * <p>Mutable statics rather than finals because the scenario XML can
 * override them - see {@code JE802Control.setRoutingConstants}.
 */
public final class JE802RoutingConstants {

	// function switches

	public static boolean routingEnabled = false;

	public static boolean channelSwitchingEnabled = false;

	public static boolean MCRMetricEnabled = false;

	// AODV CONSTANTS

	public static int maxTTL = 5;

	public static JETime ACTIVE_ROUTE_TIMEOUT = new JETime(3000.0);

	public static JETime PATH_DISCOVERY_TIME = new JETime(3000.0);

	/**
	 * Period after which an invalid route is deleted from the routing table,
	 * defined by RFC 3561 as a multiple of {@link #ACTIVE_ROUTE_TIMEOUT}.
	 *
	 * <p>This is a method rather than a field on purpose. It used to be
	 * {@code public static JETime DELETE_PERIOD = ACTIVE_ROUTE_TIMEOUT.times(5)},
	 * which Java evaluates <em>once, at class initialization</em>, against
	 * whatever {@code ACTIVE_ROUTE_TIMEOUT} held at that moment - the 3000ms
	 * default. But a scenario can override the timeout at runtime
	 * ({@code activeRouteTimeout_ms} in the XML, applied by
	 * {@code JE802Control}), and that assignment replaces the
	 * {@code ACTIVE_ROUTE_TIMEOUT} reference without touching the already-
	 * computed {@code DELETE_PERIOD}. Routes were therefore expired on a
	 * schedule derived from the default rather than from the configured
	 * value, silently, with no warning - and the derived constant is really
	 * used ({@code JE802AODVRoutingTable} consults it when invalidating a
	 * route).
	 *
	 * <p>Deriving it on each call makes staleness impossible. This changes no
	 * current output: every scenario in this repository happens to set
	 * {@code activeRouteTimeout_ms="3000"}, i.e. exactly the default, so the
	 * old and new values coincide today. The bug was live for any other
	 * value.
	 */
	public static JETime deletePeriod() {
		return ACTIVE_ROUTE_TIMEOUT.times(5);
	}

	// length of ip header
	public static int IP_HEADER_BYTE = 20;

	// after how many lost packets a link is considered as broken
	public static int LINK_BREAK_AFTER_LOSS = 10;

	public static JETime HELLO_INTERVAL_MS = new JETime(2000.0);

	// Multi channel routing parameters

	// delay needed for switching an interface to a new channel
	public static JETime CHANNEL_SWITCHING_DELAY = new JETime(1.0);

	public static JETime MAX_SWITCHING_INTERVAL = new JETime(50.0);

	public static int RREQ_RATE_LIMIT = 20;

	/**
	 * How many times this station RE-issues a route request for the same
	 * destination before giving up on it (RFC 3561 section 6.3, which uses 2).
	 *
	 * <p>These are retries beyond the first attempt, so the default permits
	 * three broadcasts in total: the original request and two retries.
	 *
	 * <p>Route discovery used to retry forever: an expiring RREQ scheduled
	 * another one, with nothing counting attempts. A destination that is
	 * simply not there - switched off, out of range, or never configured -
	 * therefore produced a flood every PATH_DISCOVERY_TIME for the whole run.
	 * Each attempt also constructed a fresh {@code JETimer}, and this kernel
	 * registers handlers permanently with no way to deregister one, so the
	 * unbounded retry was an unbounded handler leak as well.
	 */
	public static int RREQ_RETRIES = 2;

	// weight of the two different metrics
	public static double beta = 0.5;

	// fixed channel switch probability
	public static double switchProbability = 0.4;

	// time for which the channel usages should be logged
	public static int USAGE_WINDOW = 100;

}
