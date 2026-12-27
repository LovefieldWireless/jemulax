/*
 * 
 * This is Jemula.
 *
 *    Copyright (c) 2009 Stefan Mangold, Fabian Dreier, Stefan Schmid
 *    All rights reserved. Urheberrechtlich geschuetzt.
 *    
 *    Redistribution and use in source and binary forms, with or without modification,
 *    are permitted provided that the following conditions are met:
 *    
 *      Redistributions of source code must retain the above copyright notice,
 *      this list of conditions and the following disclaimer. 
 *    
 *      Redistributions in binary form must reproduce the above copyright notice,
 *      this list of conditions and the following disclaimer in the documentation and/or
 *      other materials provided with the distribution. 
 *    
 *      Neither the name of any affiliation of Stefan Mangold nor the names of its contributors
 *      may be used to endorse or promote products derived from this software without
 *      specific prior written permission. 
 *    
 *    THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS" AND ANY
 *    EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE IMPLIED WARRANTIES
 *    OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE ARE DISCLAIMED.
 *    IN NO EVENT SHALL THE COPYRIGHT OWNER OR CONTRIBUTORS BE LIABLE FOR ANY DIRECT,
 *    INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR CONSEQUENTIAL DAMAGES (INCLUDING,
 *    BUT NOT LIMITED TO, PROCUREMENT OF SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA,
 *    OR PROFITS; OR BUSINESS INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY,
 *    WHETHER IN CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 *    ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE POSSIBILITY
 *    OF SUCH DAMAGE.
 *    
 */

package layer4_transport;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import emulator.JE802StatEval;

import kernel.JEEvent;
import kernel.JEEventHandler;
import kernel.JEEventScheduler;
import kernel.JETime;
import kernel.JETimer;
import layer2_80211Mac.JE802HopInfo;
import layer3_network.JE802RouteManager;

/**
 * The sending half of one simulated TCP connection.
 *
 * <p>Implements enough of TCP's congestion control for the effects that
 * matter over a wireless link to show up: slow start up to
 * {@code slowStartThreshold}, then congestion avoidance; a send window
 * ({@code cwSize}) bounded by a fixed retransmission buffer; duplicate-ACK
 * counting with fast recovery; and RFC-2988-style RTT smoothing driving the
 * retransmission timeout ({@code srtt}, {@code rttvar}, {@code rto}, floored
 * by a configurable minimum).
 *
 * <p>The pedagogical point of having TCP here at all is that 802.11's own
 * link-layer retransmissions interact badly with TCP's: a wireless loss that
 * the MAC eventually recovers from still inflates the measured RTT, and a
 * loss the MAC gives up on looks to TCP exactly like congestion. Scenarios
 * such as {@code tcp.xml} exist to make that visible.
 *
 * <p>Two long-standing defects in this class are worth knowing about if you
 * are comparing results from before and after 2026-09-13, because both moved
 * the numbers when they were fixed:
 * <ul>
 *   <li>The in-window test around the retransmission buffer was a three-way
 *       disjunction over modular arithmetic whose last term was unbounded by
 *       the buffer length, so it was very nearly always true. It is now
 *       {@link #isInSendWindow}, which handles the wrapped and unwrapped
 *       cases separately and is tested directly.</li>
 *   <li>{@code bufferSlotCollisionCount} was {@code private static}, i.e.
 *       shared across every sender in the simulation rather than per
 *       connection, so the number in its abort message was the count across
 *       all connections. It is now per-instance.</li>
 * </ul>
 */
public class JE802TCPSender extends JEEventHandler {

	// retransmission timeout
	private JETime rto = new JETime(1000.0);

	// contention window size
	private int cwSize;

	// index of contention window start in buffer
	private int cwMin = 0;

	private long seqNo = 0;

	/** RFC 5681: the packets sent, but not yet acknowledged. */
	private int flightSize() {
		int count = 0;
		for (JE802TCPBufferRecord record : buffer) {
			if (record != null && record.wasTransmitted()) {
				count++;
			}
		}
		return count;
	}

	/** First packet of the last retransmission timeout: a second one in a row must not lower the threshold again. */
	private long lastTimedOut = -1;

	/** RFC 6582: the highest packet sent when the last loss was found. Its duplicate ACKs do not report another loss. */
	private long recover = -1;

	/** Between a fast retransmit and the next new ACK. */
	private boolean inRecovery = false;

	// counter for
	private int avoidanceCount = 0;

	// seqNo of last Ack
	private long lastAcked = -1;

	// count of duplicate Acks for same seqNo
	private int lastAckedCount = 0;

	// round trip time variance
	private double rttVar = 0.0;

	// smoothed round trip time, calculated as in rfc 2988
	private double smoothedRTT = 0.0;

	// threshold for slowStart
	private int slowStartThreshold = 10;

	// indicator for a full buffer
	private boolean full = false;

	private final JE802TCPBufferRecord[] buffer;

	// Coefficients for the smoothed RTT estimator (applied in
	// adjustSmoothedRTT), per RFC 2988 section 2:
	//
	//   SRTT   = (1 - alpha) * SRTT   + alpha * R'     alpha = 1/8
	//   RTTVAR = (1 - beta)  * RTTVAR + beta  * |SRTT - R'|   beta = 1/4
	//
	// RTTVAR uses the larger coefficient because variance must react faster
	// than the mean: a sudden delay spike has to widen the RTO immediately,
	// while the smoothed mean should stay stable. These two were swapped
	// (alpha = 1/4, beta = 1/8), which inverted that relationship and made
	// the estimator chase the mean while damping the variance.
	//
	// The RTO these feed moves in two ways: down to a fresh estimate here
	// whenever an unambiguous round trip is measured, and up by doubling on
	// every timeout (RFC 2988 section 5.5, in packetTimeout). Karn's
	// algorithm decides which acknowledgements count as measurements.
	private final double alpha = 1.0 / 8.0;

	private final double beta = 1.0 / 4.0;

	// minimum timeout in ms
	private double minimumTimeout;

	/**
	 * Ceiling for the exponential retransmission back-off, in ms.
	 *
	 * <p>RFC 2988 section 2.5 allows a maximum to be placed on the RTO
	 * provided it is at least 60 seconds. Without a ceiling, a connection to
	 * a destination that never comes back doubles its timeout until the
	 * number stops meaning anything.
	 */
	private static final double RTO_MAX_MS = 60000.0;

	// tcp header bytes
	private final int tcpHeaderSize = 20;

	// number of acknowledgments needed until fast retransmit is initiated
	private final int fastRetransmitAcks = 3;

	private JETime now;

	// handlerId of traffic gen
	private final int trafficHandlerId;

	private final JE802RouteManager router;

	private long lost = 0;

	private final int bulkAcks;

	private final int port;

	private final JE802StatEval statEval;

	private final int theStationAddr;

	public JE802TCPSender(JEEventScheduler aScheduler, Random aGenerator, JE802RouteManager aRouter, int bufferSize,
			int aHandlerId, int port, int slowStartThreshold, double minimumTimeout, int bulkAcks, JE802StatEval statEval,
			int stationAddr) {
		super(aScheduler, aGenerator);

		buffer = new JE802TCPBufferRecord[bufferSize];
		this.router = aRouter;
		this.trafficHandlerId = aHandlerId;
		this.port = port;
		this.bulkAcks = bulkAcks;
		this.cwSize = bulkAcks;
		this.minimumTimeout = minimumTimeout;
		this.slowStartThreshold = slowStartThreshold;
		this.statEval = statEval;
		this.theStationAddr = stationAddr;
	}

	@Override
	public void event_handler(JEEvent anEvent) {
		String anEventName = anEvent.getName();
		this.now = anEvent.getScheduledTime();
		this.message("TCP at Station " + this.theStationAddr + " " + this.toString() + " received event '" + anEventName + "'", 10);

		// Deliberately NOT aliasing anEvent.getParameterList() onto the
		// inherited `parameterlist` field here. getParameterList() returns the
		// event's internal list without copying, so the alias made every
		// `parameterlist.clear()` in this class silently erase the payload of
		// the event currently being handled - see packetTimeout().
		if (anEventName.equals("TCP_Deliv_req")) {
			deliveryRequest(anEvent);
		} else if (anEventName.equals("TCP_ACK")) {
			receiveAck(anEvent);
		} else if (anEventName.equals("packet_timeout")) {
			packetTimeout(anEvent);
		} else {
			this.error("undefined event '" + anEventName + "' in state " + this.theState.toString());
		}
	}

	// counts how many times a not-yet-freed buffer slot gets overwritten by a
	// new delivery request - should never happen; this.error() aborts when it does.
	private int bufferSlotCollisionCount = 0;

	/**
	 * The retransmission timeout after one back-off: double, bounded above by
	 * {@link #RTO_MAX_MS} and below by the configured minimum.
	 *
	 * <p>RFC 2988 section 5.5. Static and package-visible so the arithmetic
	 * can be tested without driving a whole connection to a timeout - in
	 * particular the two bounds, which are easy to get the wrong way round
	 * and which only matter at the extremes a normal run never reaches.
	 *
	 * @param currentRto_ms     the timeout that just expired
	 * @param minimumTimeout_ms the scenario's configured floor
	 */
	static double backedOffRto(final double currentRto_ms, final double minimumTimeout_ms) {
		return Math.max(Math.min(currentRto_ms * 2.0, RTO_MAX_MS), minimumTimeout_ms);
	}

	/**
	 * Whether {@code seqNo} falls inside the send window.
	 *
	 * <p>Sequence numbers index a fixed-size retransmission buffer modulo its
	 * length, so the window {@code [cwMin, cwMin + cwSize)} is an arc on a
	 * circle and can wrap past the end of the buffer. The two cases are
	 * genuinely different tests, which is what the original condition was
	 * reaching for:
	 *
	 * <ul>
	 *   <li>not wrapped - the slot must lie between the two bounds;</li>
	 *   <li>wrapped - the slot must lie at or after {@code cwMin}, or before
	 *       the end once it has come round.</li>
	 * </ul>
	 *
	 * <p>A window at least as large as the buffer covers everything.
	 *
	 * <p>It used to be a three-way disjunction whose second and third terms
	 * largely overlapped; a comment on it observed that it "looks nearly
	 * always true", which it was - the third term {@code slot < cwMin +
	 * cwSize} is unbounded by the buffer length and so admits almost
	 * anything. Extracted and made static so the arithmetic can be tested
	 * directly instead of only through a whole simulation.
	 *
	 * @param seqNo        the packet's sequence number
	 * @param cwMin        index of the first slot in the window
	 * @param cwSize       number of slots in the window
	 * @param bufferLength size of the retransmission buffer
	 */
	static boolean isInSendWindow(final long seqNo, final int cwMin, final int cwSize,
			final int bufferLength) {
		if (cwSize >= bufferLength) {
			return true;
		}
		if (cwSize <= 0) {
			return false;
		}
		int slot = Math.floorMod(seqNo, bufferLength);
		int start = Math.floorMod(cwMin, bufferLength);
		int end = Math.floorMod((long) cwMin + cwSize, bufferLength);
		if (start < end) {
			return slot >= start && slot < end;
		}
		return slot >= start || slot < end;
	}

	@SuppressWarnings("unchecked")
	private void deliveryRequest(JEEvent anEvent) {
		int size = (Integer) anEvent.getParameterList().get(0);
		int AC = (Integer) anEvent.getParameterList().get(4);
		ArrayList<JE802HopInfo> hopAddresses = (ArrayList<JE802HopInfo>) anEvent.getParameterList().get(5);
		int packetPort = (Integer) anEvent.getParameterList().get(6);

		this.message(("Delivery Request for " + seqNo + ", Port: " + packetPort), 10);
		if (!full) {
			ArrayList<JE802HopInfo> returnRoute = new ArrayList<>(hopAddresses);
			Collections.reverse(returnRoute); // reverse Route, to be replaced
			// when routing is implemented
			int channel = returnRoute.remove(0).getChannel(); // remove first
			// station
			// because its
			// your own
			// address after
			// reversing
			// add yourself at end of reversed list, such that you are the final
			// destination of the reversed route
			returnRoute.add(new JE802HopInfo(this.router.getAddress(), channel));

			int lastChannel = channel;
			for (int i = 0; i < returnRoute.size(); i++) {
				JE802HopInfo hop = returnRoute.remove(i);
				channel = hop.getChannel();
				hop = new JE802HopInfo(hop.getAddress(), lastChannel);
				returnRoute.add(i, hop);
				lastChannel = channel;
			}

			JE802TCPPacket packet = new JE802TCPPacket(seqNo, size + tcpHeaderSize, packetPort, now, true, false,
					this.getHandlerId(), returnRoute);
			// A list of its own, not the shared field: this event is held by
			// a JETimer and re-sent on every retransmission, so it outlives
			// this call by arbitrarily long.
			List<Object> timeOutParameters = new ArrayList<>();
			timeOutParameters.add(seqNo);

			JEEvent timeOutEvent = new JEEvent("packet_timeout", this.getHandlerId(), null, timeOutParameters);
			JETimer timeOut = new JETimer(theUniqueEventScheduler, null, timeOutEvent, this.getHandlerId());

			JE802TCPBufferRecord record = new JE802TCPBufferRecord(timeOut, packet, AC, hopAddresses);
			if (buffer[(int) seqNo % buffer.length] != null) {
				bufferSlotCollisionCount++;
				this.error("Buffer slot collision #" + bufferSlotCollisionCount);
			}
			buffer[(int) seqNo % buffer.length] = record;

			// only transmit if seqNo is in the send window
			if (isInSendWindow(seqNo, cwMin, cwSize, buffer.length)) {
				transmit(record);
				record.setSent(true);
			}
			seqNo++;
			// check if buffer is full
			if (isBufferFull()) {
				full = true;
				this.send(new JEEvent("TCPBufferFull", trafficHandlerId, now));
			} else {
				this.send(new JEEvent("TCPBufferReady", trafficHandlerId, now));
				full = false;
			}
		} else {
			this.message("Buffer full", 10); // packet is lost, because the tcp window cannot take it any more.
		}
	}

	private void receiveAck(JEEvent anEvent) {
		JE802TCPPacket ack = (JE802TCPPacket) anEvent.getParameterList().get(0);
		long sequenceNo = ack.getSeqNo();
		this.message("Ack for " + sequenceNo + "received, Port: " + ack.getPort(), 10);
		if (sequenceNo == lastAcked) { // we received a duplicate Ack, packet
			receiveDuplicateAck(ack, sequenceNo);
		} else if (sequenceNo > lastAcked) {
			receiveCumulativeAck(ack, sequenceNo);
		}
		int nullCount = 0;
		for (int i = 0; i < buffer.length; i++) {
			if (buffer[i] == null) {
				nullCount++;
			}
		}
		if (nullCount > 0) {
			this.send(new JEEvent("TCPBufferReady", trafficHandlerId, now));
			full = false;
		}
	}

	// when timeout occurs, packet is repeated
	private void packetTimeout(JEEvent anEvent) {
		// A retransmission timeout event carries exactly one element: the
		// sequence number that timed out. It used to be necessary to check,
		// because sometimes four arrived instead, and the original author left
		// a TODO calling it "a nasty bug ... this is just an ugly workaround".
		//
		// The mechanism, established by instrumenting both ends and matching
		// event identity:
		//
		//   1. JEEvent's constructor DOES defensively copy the list it is
		//      given, and always has - so an event is safe from the caller's
		//      list.
		//   2. But JEEvent.getParameterList() hands back that internal list
		//      directly, with no copy.
		//   3. event_handler aliased it onto the inherited `parameterlist`
		//      field, so the field pointed INTO the event just delivered.
		//      transmit() then cleared that field and refilled it with
		//      [DA, AC, hopAddresses, packet], overwriting the delivered
		//      event's own payload.
		//   4. JETimer re-sends the SAME event object on every restart, and
		//      setTimer() restarts the retransmission timer each time.
		//
		// So the first firing of a timer corrupted its own event and a second
		// firing was handed the wreckage. Over my-simulations/scenarios/examples/tcp.xml:
		// 4367 timeout events constructed, all with one element; 694 delivered
		// with one; exactly one delivered with four, matching a construction
		// record by identity. On that one the workaround's else branch read
		// .get(1) - the ACCESS CATEGORY, 2 - and retransmitted sequence
		// number 2 instead of the 180 the packet actually carried.
		//
		// Fixed at the source rather than here: nothing in this class reuses
		// the shared `parameterlist` field any more, so no delivered event can
		// have its payload rewritten underneath a timer. The size check is
		// therefore gone too - a timeout event now always carries one element,
		// and if that ever stops being true the cast below should fail loudly
		// rather than silently retransmit whatever happens to be at index 1.
		long sequenceNo = (Long) anEvent.getParameterList().get(0);
		if (buffer[(int) sequenceNo % buffer.length] != null) {
			JE802HopInfo DA = buffer[(int) sequenceNo % buffer.length].getHopAddresses().get(0);
			List<Object> parameterList = new ArrayList<>();
			parameterList.add(DA);

			if (lastTimedOut != lastAcked + 1) { // kept if the same packet times out again
				// RFC 2581 section 3.1: ssthresh = max(FlightSize/2, 2*SMSS).
				// The floor is a CONSTANT two segments, which is what makes
				// this a back-off: the threshold halves toward a floor rather
				// than tracking the window.
				//
				// This window is counted in segments, not bytes (cwSize is a
				// buffer-slot count), so 2*SMSS is literally 2 here.
				//
				// It used to read `2 * cwSize` - twice the *current* window -
				// so every timeout RAISED ssthresh to double the present
				// window and the sender never backed off at all. Each
				// slow-start restart began higher than the last, and a
				// student plotting cwnd from my-simulations/scenarios/examples/tcp.xml saw
				// the inverse of the textbook sawtooth. Avoiding congestion
				// collapse is the one thing TCP congestion control exists to
				// demonstrate, which made this the highest-value correctness
				// fix in the simulator.
				slowStartThreshold = Math.max(flightSize() / 2, 2);
				lastTimedOut = lastAcked + 1;
			}
			recover = highestSent();
			inRecovery = false;
			// RFC 2988 section 5.5: back off the timer - RTO <- RTO * 2,
			// bounded by a maximum (section 2.5 permits one of at least 60s).
			//
			// This is the other half of backing off, and it was missing
			// entirely: the window shrank on a timeout but the sender kept
			// retrying at the same interval, so a link that had genuinely
			// gone away was probed just as hard after the tenth failure as
			// after the first. Doubling is what turns repeated failure into
			// exponentially less traffic, and it pairs with the ssthresh
			// floor above - a student watching only one of the two sees half
			// the mechanism.
			//
			// The backed-off value stands until a round-trip measurement
			// replaces it in adjustSmoothedRTT, and Karn's algorithm means
			// that only happens when a packet sent exactly once is
			// acknowledged. That is the intended pairing: hold the
			// conservative timeout until there is an unambiguous measurement
			// to replace it with.
			rto = new JETime(backedOffRto(rto.getTimeMs(), minimumTimeout));
			for (int i = 0; i < buffer.length; i++) {
				if (buffer[i] != null) {
					buffer[i].setSent(false);
					// RFC 6298 section 5: one timer per connection. The packets sent
					// again below start theirs; the others must not expire meanwhile.
					buffer[i].stopTimer();
				}
			}
			cwSize = bulkAcks;
			lost += cwSize;
			this.message("timeout packet" + sequenceNo, 10);
			// Go-Back-N: on a retransmission timeout every still-unacknowledged
			// packet in the window goes out again.
			//
			// The guard used to be a condition on `sequenceNo` - the packet
			// that timed out - rather than on `i`, the slot being considered.
			// It did not mention the loop variable at all, so it was
			// loop-invariant: it either admitted every slot in the window or
			// none of them, and the per-packet test it looked like it was
			// doing was not happening. It also read
			// `A && B && C || D`, and && binds tighter than ||, so the
			// trailing disjunct alone could admit a packet that the leading
			// `sequenceNo > lastAcked` was there to exclude - retransmitting
			// data the receiver had already acknowledged.
			for (int i = cwMin; i < cwMin + cwSize; i++) {
				JE802TCPBufferRecord record = buffer[i % buffer.length];
				if (record != null && record.getPacket().getSeqNo() > lastAcked) {
					transmit(record);
					record.setSent(true);
					this.message(("retransmit packet" + record.getPacket().getSeqNo()), 10);
				}
			}
		}

	}

	// calculate weighted adjustment of rtt as in rfc 2988
	private void adjustSmoothedRTT(double rtt) {
		if (smoothedRTT == 0.0) {
			smoothedRTT = rtt;
			rttVar = 0.5 * rtt;
			double newRto = rtt + 4 * rttVar;
			if (newRto < minimumTimeout) {
				rto = new JETime(minimumTimeout);
			} else {
				rto = new JETime(newRto);
			}

		} else {
			// RFC 6298 section 2.3: in this order, the variance uses the old mean.
			rttVar = (1 - beta) * rttVar + beta * (Math.abs(smoothedRTT - rtt));
			smoothedRTT = (1 - alpha) * smoothedRTT + alpha * rtt;
			double newRto = smoothedRTT + 4 * rttVar;
			if (newRto < minimumTimeout) {
				rto = new JETime(minimumTimeout);
			} else {
				rto = new JETime(newRto);
			}
		}
	}

	private void transmit(JE802TCPBufferRecord record) {
		statEval.tcpPacketSent(theStationAddr, port);
		// Counted here rather than derived from isSent(), which means
		// "currently in flight" and is cleared on timeout and duplicate ACK -
		// so a genuine retransmission often arrives with isSent() false.
		// Used by Karn's algorithm in receiveAck.
		record.noteTransmission();
		record.setTimer(rto);
		record.getPacket().setCreationTime(now);// for having accurate rtt
		List<Object> deliveryParameters = new ArrayList<>();
		deliveryParameters.add(record.getHopAddresses().get(0)); // Destination
		deliveryParameters.add(record.getAC());
		deliveryParameters.add(new ArrayList<>(record.getHopAddresses()));
		deliveryParameters.add(record.getPacket());
		this.send(new JEEvent("TCP_Deliv_req", this.router.getHandlerId(), now, deliveryParameters));
	}

	/** RFC 5681 section 3.2: send the missing packet again and halve the window. */
	private void fastRetransmit() {
		slowStartThreshold = Math.max(flightSize() / 2, 2);
		recover = highestSent();
		JE802TCPBufferRecord missing = buffer[(int) ((lastAcked + 1) % buffer.length)];
		transmit(missing);
		lost++;
		this.message(("Fast retransmit of Packet " + missing.getPacket().getSeqNo() + " Port " + port), 10);
		// The three duplicate ACKs stand for three packets that have left the network.
		cwSize = Math.min(slowStartThreshold + fastRetransmitAcks, buffer.length);
		inRecovery = true;
	}

	private long highestSent() {
		long highest = lastAcked;
		for (JE802TCPBufferRecord record : buffer) {
			if (record != null && record.wasTransmitted()) {
				highest = Math.max(highest, record.getPacket().getSeqNo());
			}
		}
		return highest;
	}

	@Override
	public String toString() {
		return "TCPSender at port" + port;
	}

	public long getTransmittedPackets() {
		return lastAcked;
	}

	public long getLostPackets() {
		return lost;
	}

	public int getPort() {
		return this.port;
	}

	public boolean isBufferFull() {
		int nullCount = 0;
		for (int i = 0; i < buffer.length; i++) {
			if (buffer[i] == null) {
				nullCount++;
			}
		}
		return nullCount == 0;
	}

	public boolean isBufferEmpty() {
		int nullCount = 0;
		for (int i = 0; i < buffer.length; i++) {
			if (buffer[i] == null) {
				nullCount++;
			}
		}
		return nullCount == buffer.length;
	}

	/**
	 * A repeat of the last ACK, meaning a segment went missing and the
	 * receiver is still asking for it.
	 *
	 * <p>Three of these trigger fast retransmit rather than waiting for the
	 * retransmission timer, which is the whole point of counting them.
	 */
	private void receiveDuplicateAck(final JE802TCPPacket ack, final long sequenceNo) {
		// was lost
		this.message("Duplicate ACK for " + sequenceNo + "Count: " + lastAckedCount + " Port " + ack.getPort(), 10);
		JE802TCPBufferRecord next = buffer[(int) ((lastAcked + 1) % buffer.length)];
		if (next == null || !next.wasTransmitted()) {
			return; // nothing is missing
		}
		lastAckedCount++;
		if (inRecovery) {
			// One more packet has left the network: a new one may follow.
			cwSize = Math.min(cwSize + 1, buffer.length);
			transmitWithinWindow();
		} else if (lastAckedCount == fastRetransmitAcks && lastAcked >= recover) {
			fastRetransmit();
		}

		// packet delivered successfully, notify traffic gen
	}

	/**
	 * An ACK that advances the window: retire everything it covers, grow the
	 * congestion window, and update the RTT estimate.
	 *
	 * <p>A single ACK can retire several packets - TCP acknowledges
	 * cumulatively.
	 */
	private void receiveCumulativeAck(final JE802TCPPacket ack, final long sequenceNo) {
		// contention window shall never be larger than buffer
		if (cwSize >= buffer.length) {
			cwSize = buffer.length - 1;
		}

		retireAcknowledgedPackets(sequenceNo);
		lastAcked = sequenceNo;
		lastAckedCount = 0;
		cwMin = (int) (sequenceNo + 1) % buffer.length;
		if (inRecovery) {
			cwSize = slowStartThreshold; // the loss is repaired: continue with half the window
			inRecovery = false;
		} else {
			growCongestionWindow();
		}
		if (cwSize > buffer.length) {
			cwSize = buffer.length;
			this.warning("buffer too small");
		}
		this.message("cwSize: " + cwSize + "avc: " + avoidanceCount + " Port " + ack.getPort(), 10);
		transmitWithinWindow();
	}

	/**
	 * Retires every buffered packet this cumulative ACK covers: tells the
	 * layer above each one arrived, folds its round-trip time into the
	 * estimator, and frees its buffer slot.
	 */
	private void retireAcknowledgedPackets(final long sequenceNo) {
		for (int i = 0; i < buffer.length; i++) {
			// on arrival of cumulative ack, inform higher layer of
			// successful delivery of all packets which where successfully
			// delivered
			JE802TCPBufferRecord currentRecord = buffer[i % buffer.length];
			if (currentRecord != null && currentRecord.getPacket().getSeqNo() <= sequenceNo) {
				currentRecord.packetDelivered();
				statEval.tcpPacketAcked(theStationAddr, port);
				JE802TCPPacket packet = currentRecord.getPacket();
				// Karn's algorithm, RFC 2988 section 3: an ACK for a packet
				// that was sent more than once cannot be attributed to a
				// particular transmission, so it is not a usable RTT sample.
				// Taking it anyway measures from the latest send and so reads
				// short, which shortens the RTO that produced the
				// retransmission - the estimator chases its own tail exactly
				// when the network is worst.
				if (!currentRecord.wasRetransmitted()) {
					double rtt = theUniqueEventScheduler.now().getTimeMs() - packet.getCreationTime().getTimeMs();
					adjustSmoothedRTT(rtt);
				}
				List<Object> exitParameters = new ArrayList<>();
				exitParameters.add(packet);
				this.send(new JEEvent("packet_exiting_system_ind", trafficHandlerId, now, exitParameters));
				this.message("exiting " + packet.getSeqNo(), 10);
				buffer[i % buffer.length] = null;
			}
		}
	}

	/**
	 * Opens the congestion window by one segment, in whichever of TCP's two
	 * regimes we are in.
	 *
	 * <p>Below {@code slowStartThreshold} the window grows once per ACK -
	 * exponentially per round trip. Above it, congestion avoidance grows it
	 * once per windowful, i.e. linearly. That switch is the sawtooth a
	 * student is asked to plot, which is why it is worth a name of its own
	 * rather than being fifteen lines in the middle of an ACK handler.
	 *
	 * <p>The threshold this reads is set on timeout to
	 * {@code max(FlightSize/2, 2)} per RFC 2581 section 3.1. It used to be
	 * {@code max(FlightSize/2, 2 * cwSize)} - twice the CURRENT window - so
	 * every timeout raised the threshold instead of halving it and the sender
	 * never backed off at all.
	 */
	private void growCongestionWindow() {
		// adjust contention window
		if (cwSize < slowStartThreshold) {
			// still in Slow Start
			avoidanceCount = 0;
			cwSize++;
		} else {
			// in congestion avoidance mode
			avoidanceCount += bulkAcks;
			if (avoidanceCount >= cwSize) {
				avoidanceCount = 0;
				cwSize++;
			}
		}
	}

	/** Sends any unsent packets that now fit inside the congestion window. */
	private void transmitWithinWindow() {
		// send more packets
		for (int i = cwMin; i < cwMin + cwSize; i++) {
			JE802TCPBufferRecord currentRecord = buffer[i % buffer.length];
			if (currentRecord != null && !currentRecord.isSent()) {
				transmit(currentRecord);
				currentRecord.setSent(true);
			}
		}
	}

}
