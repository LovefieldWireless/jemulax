package layer2_80211Mac;

import java.util.ArrayList;
import java.util.List;

import kernel.JETime;

/**
 * The bounded FIFO of frames one backoff entity is waiting to send.
 *
 * <p>Second slice extracted from {@link JE802_11BackoffEntity}, after the
 * statistics. Like that one it is a conservative choice: the state machine
 * asks this three questions - is it full, is it empty, what is next - and
 * never inspects its contents, so moving it cannot change any branch.
 *
 * <p><b>Why bounding it matters.</b> The capacity comes from the scenario's
 * {@code queuesize} attribute, and a full queue is not an error - it is the
 * simulated consequence of offering a station more traffic than the medium
 * will carry. The entity answers by discarding the frame and telling the
 * traffic generator, which is how offered load and carried load come apart
 * in the results a student plots. An unbounded queue would hide exactly that
 * effect: throughput would look the same and delay would grow without limit.
 *
 * <p>Package-private and mutable, like {@link JE802_11BackoffStatistics} -
 * internal state for one entity, not a published type.
 */
final class JE802_11TransmitQueue {

	/**
	 * A queued frame and the instant it was enqueued.
	 *
	 * <p>The timestamp exists for {@link #removeExpired}: 802.11e's
	 * {@code dot11EDCAMSDULifetime} is measured from the moment the MSDU
	 * reaches the MAC, so the queue is the only place that can know it. A
	 * record rather than a second parallel list, because two lists that must
	 * stay index-aligned is a desynchronisation waiting to happen.
	 */
	private record Queued(JE802_11Mpdu frame, JETime enqueuedAt) {
	}

	private final List<Queued> frames = new ArrayList<>();
	private final int capacity;

	JE802_11TransmitQueue(final int capacity) {
		this.capacity = capacity;
	}

	/**
	 * True when another frame cannot be accepted.
	 *
	 * <p>{@code >=} rather than {@code ==}, preserving the original
	 * comparison: a capacity of zero is then correctly always full, where
	 * {@code ==} would also be full at zero but would let a queue that had
	 * somehow overshot keep growing.
	 */
	boolean isFull() {
		return frames.size() >= capacity;
	}

	boolean isEmpty() {
		return frames.isEmpty();
	}

	void enqueue(final JE802_11Mpdu frame, final JETime now) {
		frames.add(new Queued(frame, now));
	}

	/** Removes and returns the frame at the head. Caller must check {@link #isEmpty}. */
	JE802_11Mpdu dequeue() {
		return frames.remove(0).frame();
	}

	/** Inspect the next exchange before admitting it to the remaining TXOP. */
	JE802_11Mpdu peek() {
		return frames.isEmpty() ? null : frames.get(0).frame();
	}

	/**
	 * Removes every frame that has waited longer than {@code lifetime} and
	 * returns them oldest first, for the caller to account for and report.
	 *
	 * <p>Implements 802.11e's {@code dot11EDCAMSDULifetime}: an MSDU that has
	 * been pending this long is discarded rather than transmitted. Until
	 * 2026-09-16 the attribute was parsed from every scenario and read by
	 * nothing, so frames waited indefinitely - measured at up to 1260 ms of
	 * queue residency in {@code WNMC_Moving_Stations} against the 1000 ms
	 * every scenario declares.
	 *
	 * <p><b>Why a prefix scan is enough.</b> This is a strict FIFO and the
	 * scheduler's clock never goes backwards, so enqueue times are
	 * non-decreasing from head to tail and the expired frames are exactly a
	 * prefix. Stopping at the first live frame is therefore complete, not an
	 * approximation - and it keeps this O(expired) rather than O(queue) on
	 * the common call where nothing has expired. {@code discardQueue} only
	 * ever drains, never re-inserts, so nothing can arrive out of order.
	 *
	 * <p>A lifetime of zero or less disables expiry rather than discarding
	 * everything on contact. 802.11 gives no meaning to a zero lifetime, and
	 * silently dropping every frame a station ever queued would be a
	 * spectacular way to misread a scenario typo.
	 *
	 * @param now      the current simulated time
	 * @param lifetime the configured {@code dot11EDCAMSDULifetime}
	 * @return the discarded frames, oldest first; empty if none expired
	 */
	List<JE802_11Mpdu> removeExpired(final JETime now, final JETime lifetime) {
		if (lifetime == null || lifetime.getTime() <= 0 || frames.isEmpty()) {
			return List.of();
		}
		List<JE802_11Mpdu> expired = new ArrayList<>();
		while (!frames.isEmpty()
				&& now.minus(frames.get(0).enqueuedAt()).isLaterThan(lifetime)) {
			expired.add(frames.remove(0).frame());
		}
		return expired;
	}

	int size() {
		return frames.size();
	}

	int capacity() {
		return capacity;
	}

	/** Throws away everything queued, e.g. when the station switches channel. */
	void clear() {
		frames.clear();
	}
}
