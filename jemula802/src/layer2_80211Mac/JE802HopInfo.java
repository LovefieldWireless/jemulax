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

package layer2_80211Mac;

/**
 * One hop in a route: a station address paired with the channel to reach it
 * on.
 *
 * <p>The pairing is the point. A multi-channel network can have the same
 * neighbour reachable on more than one channel, and a route is only usable
 * if it names both - an address alone does not tell a forwarder where to
 * transmit. It is used as a map key throughout the routing layer, hence
 * the value semantics and the {@code equalsAddr} variant for the cases that
 * genuinely want to ignore the channel.
 */
public final class JE802HopInfo {

	private final int address;

	private final int channel;

	public JE802HopInfo(int address, int channel) {
		this.address = address;
		this.channel = channel;
	}

	public int getAddress() {
		return address;
	}

	public int getChannel() {
		return channel;
	}

	public boolean equalsAddr(JE802HopInfo otherInfo) {
		return (this.address == otherInfo.getAddress());
	}

	@Override
	public boolean equals(Object obj) {
		if (obj instanceof JE802HopInfo) {
			JE802HopInfo info = (JE802HopInfo) obj;
			return (info.getAddress() == address && info.getChannel() == channel);
		}
		return false;
	}

	@Override
	public int hashCode() {
		// Consistent with equals() above (same two fields) - not currently
		// exercised (nothing puts this in a HashSet/HashMap today), but
		// equals() without hashCode() is a latent bug waiting for the first
		// caller that does.
		return 31 * address + channel;
	}

	@Override
	public String toString() {
		return "(" + address + "," + channel + ")";
	}

}
