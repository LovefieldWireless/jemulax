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

import kernel.JETime;
import layer2_80211Mac.JE802HopInfo;

/**
 * A transport-layer segment: sequence number, length, port, and whether it
 * carries data or is a bare acknowledgement.
 *
 * <p>Its creation time is what makes end-to-end delay measurable - the
 * statistics evaluator subtracts it from the arrival time when the packet
 * leaves the system, so this field is the origin of every delay figure a
 * student plots. It is set once and copied verbatim by the copy
 * constructor, so a retransmission keeps the ORIGINAL packet's timestamp.
 * That is deliberate: it makes the reported delay include the time lost to
 * the retransmission rather than only the successful attempt.
 */
public class JE802TCPPacket {

	static final int TCP_HEADER_BYTES = 20;

	// Copies of one packet share its delivery status. It is reclaimed with
	// the last copy, independent of statistics windows or sequence wrap.
	private static final class Delivery {
		boolean counted;
	}

	private final Delivery delivery;
	private final long seqNo;

	private final int length;

	private final int port;

	private JETime creationTime;

	private boolean ack;

	private final boolean isTCP;

	private final int sourceHandlerId;

	private ArrayList<JE802HopInfo> backRoute;

	public JE802TCPPacket(long seqNo, int length, int port, JETime creationTime, boolean isTCP, boolean isAck,
			int sourceHandlerId, ArrayList<JE802HopInfo> aBackRoute) {
		this.delivery = new Delivery();
		this.seqNo = seqNo;
		this.length = length;
		this.port = port;
		this.creationTime = creationTime;
		this.ack = isAck;
		this.backRoute = aBackRoute;
		this.isTCP = isTCP;
		this.sourceHandlerId = sourceHandlerId;
	}

	public JE802TCPPacket(JE802TCPPacket packet) {
		this.delivery = packet.delivery;
		this.seqNo = packet.seqNo;
		this.length = packet.length;
		this.port = packet.port;
		if (packet.getCreationTime() != null) {
			this.creationTime = new JETime(packet.getCreationTime());
		} else {
			creationTime = null;
		}
		this.ack = packet.ack;
		if (packet.getBackRoute() != null) {
			this.backRoute = new ArrayList<>(packet.backRoute);
		} else {
			this.backRoute = null;
		}

		this.isTCP = packet.isTCP;
		this.sourceHandlerId = packet.getSourceHandlerId();
	}

	public int getSourceHandlerId() {
		return sourceHandlerId;
	}

	public long getSeqNo() {
		return seqNo;
	}

	/** Called on the single event thread before any application statistics. */
	public boolean recordFirstDelivery() {
		if (delivery.counted) {
			return false;
		}
		delivery.counted = true;
		return true;
	}

	/** Payload offered by the application. Non-TCP delivery copies also set the ACK flag. */
	public int getPayloadLength() {
		if (!isTCP) {
			return length;
		}
		return ack ? 0 : length - TCP_HEADER_BYTES;
	}

	/** Transport bytes used by IP and the radio airtime model. */
	public int getLength() {
		return length;
	}

	public int getPort() {
		return port;
	}

	public JETime getCreationTime() {
		return creationTime;
	}

	public ArrayList<JE802HopInfo> getBackRoute() {
		return backRoute;
	}

	public boolean isAck() {
		return ack;
	}

	public boolean isTCP() {
		return isTCP;
	}

	public void setAck(boolean ack) {
		this.ack = ack;
	}

	public void setCreationTime(JETime creationTime) {
		this.creationTime = creationTime;
	}

	@Override
	public String toString() {
		return "TCPPacket: seq: " + this.seqNo + " length: " + this.length + " port: " + this.port + " isack: " + this.ack;
	}

}
