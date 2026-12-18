package emulator;

import layer2_80211Mac.JE802_11Mpdu;
import layer2_80211Mac.JE802_11Mpdu.JE80211MpduType;
import layer3_network.JE802IPPacket;
import layer3_network.JE802RERRPacket;
import layer3_network.JE802RREPPacket;
import layer3_network.JE802RREQPacket;
import layer4_transport.JE802TCPPacket;

/**
 * Counts frames at each layer - MPDUs on the air, IP packets, TCP segments -
 * so the ratios between them can be read at the end of a run.
 *
 * <p>Those ratios are the interesting output, not the raw totals. Far more
 * MPDUs than TCP segments means retransmissions and control frames are
 * eating the medium; the gap between IP and MPDU counts is the MAC's
 * overhead made visible. A student comparing throughput between two
 * configurations usually wants to know which of these moved.
 */
public class JE802PacketCountEval {

	private long[] mpduCounts;

	private long[] ipCounts;

	private long[] tcpCounts;

	public JE802PacketCountEval() {
		mpduCounts = new long[5];
		ipCounts = new long[4];
		tcpCounts = new long[2];
	}

	// Per-type packet counts are tracked (see addTransmittedPacket/addIpCounts/
	// addTcpCounts below) but never written out anywhere - reporting them to a
	// results file instead of System.out is a real feature gap (was left as a
	// TODO by the original author), not something this cleanup pass adds.
	public void endOfEmulation() {
		// intentionally empty until a real reporting destination exists.
	}

	public void addTransmittedPacket(JE802_11Mpdu aMpdu) {
		JE80211MpduType type = aMpdu.getType();
		switch (type) {
		case beacon:
			mpduCounts[4]++;
			break;
		case ack:
			mpduCounts[0]++;
			break;
		case cts:
			mpduCounts[1]++;
			break;

		case rts:
			mpduCounts[2]++;
			break;
		case data:
			mpduCounts[3]++;
			JE802IPPacket ipPacket = aMpdu.getPayload();
			if (ipPacket != null) {
				addIpCounts(ipPacket);
			}
			break;
		default:
			break;
		}
	}

	private void addIpCounts(JE802IPPacket packet) {
		if (packet instanceof JE802RREQPacket) {
			ipCounts[0]++;
		} else if (packet instanceof JE802RREPPacket) {
			ipCounts[1]++;
		} else if (packet instanceof JE802RERRPacket) {
			ipCounts[2]++;
		} else {
			ipCounts[3]++;
			JE802TCPPacket tcpPacket = packet.getPayload();
			if (tcpPacket != null) {
				addTcpCounts(tcpPacket);
			}
		}
	}

	private void addTcpCounts(JE802TCPPacket tcpPacket) {
		if (tcpPacket.isAck()) {
			tcpCounts[0]++;
		} else {
			tcpCounts[1]++;
		}
	}
}
