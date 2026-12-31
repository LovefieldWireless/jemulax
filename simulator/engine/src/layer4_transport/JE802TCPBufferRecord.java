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
import java.util.List;

import kernel.JETime;
import kernel.JETimer;
import layer2_80211Mac.JE802HopInfo;

/**
 * One slot in the sender's retransmission buffer: a packet, whether it has
 * been sent, and the timer that will fire if it is not acknowledged.
 *
 * <p>The buffer is a circular array indexed by sequence number modulo its
 * length, which is why a record has to know its own state rather than the
 * sender tracking it externally - the same slot is reused by a later packet
 * once this one is retired, and a stale timer firing against the new
 * occupant would retransmit the wrong thing.
 */
public class JE802TCPBufferRecord {

	private JE802TCPPacket packet;

	// needed to be able to fire MSDUDelivery request on repeat
	private int AC;

	// needed to be able to fire MSDUDelivery request on repeat
	private List<JE802HopInfo> hopAddresses;

	private JETimer timer;

	private boolean sent;

	/**
	 * How many times this packet has been put on the wire.
	 *
	 * <p>Deliberately separate from {@link #sent}, which means "currently
	 * counted as in flight" and is reset to {@code false} on a timeout and on
	 * a duplicate ACK so the packet can be sent again. This one only ever
	 * increases, which is what Karn's algorithm needs.
	 *
	 * <p>Karn's algorithm (RFC 2988 section 3): an acknowledgement for a
	 * retransmitted packet is ambiguous - there is no way to tell whether it
	 * answers the original or the retransmission - so it must not be used as
	 * a round-trip-time sample. Feeding those samples in is what makes an
	 * estimator collapse under loss, since every ambiguous measurement pulls
	 * the estimate towards the wrong value and shortens the timeout that
	 * caused the retransmission in the first place.
	 */
	private int transmissions;

	public JE802TCPBufferRecord(JETimer aTimer, JE802TCPPacket aPacket, int AC, List<JE802HopInfo> hopAddresses) {
		this.packet = aPacket;
		timer = aTimer;
		this.AC = AC;
		if (hopAddresses != null) {
			this.hopAddresses = new ArrayList<>(hopAddresses);
		}
	}

	public JE802TCPPacket getPacket() {
		return packet;
	}

	public void packetDelivered() {
		this.timer.stop();
	}

	public void stopTimer() {
		this.timer.stop();
	}

	public List<JE802HopInfo> getHopAddresses() {
		return hopAddresses;
	}

	public void setTimer(JETime aTimeout) {
		this.timer.stop();
		this.timer.start(aTimeout);
	}

	public int getAC() {
		return AC;
	}

	/** @see #transmissions */
	public boolean wasRetransmitted() {
		return this.transmissions > 1;
	}

	/** Whether this packet has been sent at all; it stays true until it is acknowledged. */
	public boolean wasTransmitted() {
		return this.transmissions > 0;
	}

	/** Records one more transmission of this packet. */
	public void noteTransmission() {
		this.transmissions++;
	}

	public boolean isSent() {
		return sent;
	}

	public void setSent(boolean sent) {
		this.sent = sent;
	}

	@Override
	public String toString() {
		return "Sno :" + packet.getSeqNo();
	}
}
