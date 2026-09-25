package layer3_network;

import java.util.ArrayList;
import java.util.List;

import layer2_80211Mac.JE802HopInfo;

//The RERR message is sent whenever a link break causes one or more destinations to become unreachable from some of the node's neighbors.

/**
 * An AODV Route Error: tells upstream neighbours that a set of destinations
 * has become unreachable through this node.
 *
 * <p>Sent when a link breaks - the node that noticed floods it back along
 * the precursors that were using the broken route, and each of them
 * invalidates its own entry and passes it further back. This is what stops
 * a network forwarding into a hole for the whole {@code ACTIVE_ROUTE_TIMEOUT}
 * after a station moves or shuts down.
 *
 * <p>The sequence numbers travel with the addresses so a node cannot
 * re-install the same dead route from a stale reply that was already in
 * flight.
 */
public class JE802RERRPacket extends JE802IPPacket {

	// The number of unreachable destinations included in the message; MUST be
	// at least 1.
	private int destCount;

	// Unreachable Destination IP Address The IP address of the destination that
	// has become unreachable due to a link break.
	private List<JE802HopInfo> unreachDestAddr;

	// The sequence number in the route table entry for the destination listed
	// in the previous Unreachable Destination IP Address field.
	private List<Long> unreachDestSeqNo;

	public JE802RERRPacket(JE802HopInfo sourceAddr, JE802HopInfo destAddr, int sourceHandler) {
		super(sourceAddr, destAddr, null, sourceHandler, 1);
		this.unreachDestAddr = new ArrayList<>();
		this.unreachDestSeqNo = new ArrayList<>();
	}

	public JE802RERRPacket(JE802RERRPacket toCopy) {
		super(toCopy);
		this.destCount = toCopy.getDestCount();
		this.unreachDestSeqNo = new ArrayList<>(toCopy.getUnreachDestSeqNo());
		this.unreachDestAddr = new ArrayList<>(toCopy.getUnreachDestAddr());
	}

	public void addUnreachableDestination(JE802HopInfo addr, long destSeqNo) {
		this.unreachDestAddr.add(addr);
		this.unreachDestSeqNo.add(destSeqNo);
		this.destCount++;
	}

	public int getDestCount() {
		return destCount;
	}

	@Override
	public int getLength() {
		// see (5.3)
		return super.getLength() + 4 + destCount * 8;
	}

	public List<JE802HopInfo> getUnreachDestAddr() {
		return unreachDestAddr;
	}

	@Override
	public boolean isControlPacket() {
		return true;
	}

	public List<Long> getUnreachDestSeqNo() {
		return unreachDestSeqNo;
	}
}
