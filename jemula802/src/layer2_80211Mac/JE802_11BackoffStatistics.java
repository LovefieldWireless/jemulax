package layer2_80211Mac;

/**
 * The counters one backoff entity keeps about its own traffic: what it sent,
 * what was acknowledged, what collided, what it gave up on, and how deep its
 * retry ladders ever went.
 *
 * <p>Extracted from {@link JE802_11BackoffEntity} as the first slice of that
 * class, taken once characterization tests existed for it
 * ({@code JE802_11BackoffEntityStateTest}) as GUIDE.md §1.6 requires. It is
 * a deliberately conservative slice: these seven fields are only ever
 * incremented, set and read, and nothing in the state machine branches on
 * them, so moving them cannot change control flow. §1.6 warns that splitting
 * a class whose methods all share the same state just relocates the
 * coupling - this is the part that genuinely does not.
 *
 * <p>What it buys is smaller than the file it came out of, and worth being
 * honest about: seven fewer fields on a class that still has dozens, and one
 * place to look for "what does this station measure about itself" instead of
 * five scattered declarations. The value is that the next slice is now a
 * smaller step.
 *
 * <p>Package-private and mutable by design - it is internal bookkeeping for
 * one entity, not a published type. The entity's own public accessors
 * delegate here, so nothing outside this package sees the change.
 */
final class JE802_11BackoffStatistics {

	private long discarded;
	private long transmitted;
	private long transmittedBytes;
	private long acknowledged;
	private int collisions;
	private int maxShortRetries;
	private int maxLongRetries;

	/** A transmission attempt, carrying {@code bodyBytes} of frame body. */
	void countTransmission(final int bodyBytes) {
		transmitted++;
		transmittedBytes += bodyBytes;
	}

	void countAcknowledgement() {
		acknowledged++;
	}

	/**
	 * A frame sent and not answered.
	 *
	 * <p>"Collision" is an inference, not an observation - a station cannot
	 * see a collision, only the absence of an acknowledgement, which could
	 * equally be a weak signal or a busy receiver. The name is the
	 * simulator's, kept for continuity with the statistics students read.
	 */
	void countCollision() {
		collisions++;
	}

	void countDiscard() {
		discarded++;
	}

	/** Used when a whole queue is thrown away at once, e.g. on channel switch. */
	void countDiscards(final int howMany) {
		discarded += howMany;
	}

	void noteShortRetries(final int retries) {
		maxShortRetries = Math.max(maxShortRetries, retries);
	}

	void noteLongRetries(final int retries) {
		maxLongRetries = Math.max(maxLongRetries, retries);
	}

	long getDiscarded() {
		return discarded;
	}

	/** Retained because the existing public API on the entity allows a reset. */
	void setDiscarded(final long aDiscardedCounter) {
		discarded = aDiscardedCounter;
	}

	long getTransmitted() {
		return transmitted;
	}

	long getTransmittedBytes() {
		return transmittedBytes;
	}

	long getAcknowledged() {
		return acknowledged;
	}

	int getCollisions() {
		return collisions;
	}

	int getMaxShortRetries() {
		return maxShortRetries;
	}

	void setMaxShortRetries(final int value) {
		maxShortRetries = value;
	}

	int getMaxLongRetries() {
		return maxLongRetries;
	}

	void setMaxLongRetries(final int value) {
		maxLongRetries = value;
	}
}
