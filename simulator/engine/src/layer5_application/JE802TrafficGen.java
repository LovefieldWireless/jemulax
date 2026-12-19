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

package layer5_application;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;

import kernel.JEEvent;
import kernel.JEEventHandler;
import kernel.JEEventScheduler;
import kernel.JETime;

import layer2_80211Mac.JE802HopInfo;
import layer3_network.JE802RoutingConstants;
import layer4_transport.JE802TCPManager;
import layer4_transport.JE802TCPPacket;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import statistics.JERandomVar;
import statistics.JEStatEvalDelay;
import statistics.JEStatEvalThrp;
import emulator.JE802StatEval;

/**
 * @author Stefan Mangold
 * 
 */
public class JE802TrafficGen extends JEEventHandler {

	private int AC; // access category

	private int DA; // destination address

	private ArrayList<JE802HopInfo> hopAddresses;

	private int port;

	private int stationAddress;

	private TrafficType type;

	private int seqNo; // sequence number

	private long dataSizeByte;

	private int minPacketSizeByte;

	private int max_packet_size_byte; // maximum size of packet [byte]

	private double mean_load_Mbps; // load [Mb/s]

	private boolean EvalOffer;

	private boolean EvalThrp;

	private boolean EvalDelay;

	private int theHistogramNumOfBins;

	private double theHistogramMax_ms;

	private JERandomVar var_data_size_byte;

	private JERandomVar var_interarr_ms;

	private JE802TCPManager tcp;

	private JE802StatEval theStatEval;

	// end to end throughput results
	private JEStatEvalThrp endThrpResults;

	// end to end delay results
	private JEStatEvalDelay endDelayResults;

	private JEStatEvalThrp theOffer;

	private JETime startTime;

	private JETime stopTime;

	private boolean stopped = false;

	private boolean bufferBlocked = false;

	private boolean isTcpStream;

	private String fileSuffix;

	// traffic type
	private enum TrafficType {
		data, cbr, saturation, disabled, saturation_fixed
	}

	public JE802TrafficGen(JEEventScheduler theScheduler, Random aGenerator, Node aTopLevelNode, int aStationAddress,
			JE802StatEval theStatEval, JE802TCPManager aTCP) throws XPathExpressionException {
		super(theScheduler, aGenerator);
		Element trafficElem = (Element) aTopLevelNode;
		if (trafficElem.getNodeName().equals("JE802TrafficGen")) {
			this.message("XML definition " + aTopLevelNode.getNodeName() + " found.", 1);
			this.stationAddress = aStationAddress;
			this.theStatEval = theStatEval;
			this.tcp = aTCP;
			this.initFromXml(trafficElem);

			if (this.type == TrafficType.data) {
				this.var_data_size_byte = new JERandomVar(aGenerator, "Uniform",
						this.minPacketSizeByte, this.max_packet_size_byte / 2.0);
				this.var_interarr_ms = new JERandomVar(aGenerator, "NegExp", 0.0,
						((this.minPacketSizeByte + this.max_packet_size_byte) / 2.0 * 8.0)
						/ this.mean_load_Mbps * 1e3 / 1e6);

			} else if (this.type == TrafficType.cbr) {
				this.var_data_size_byte = new JERandomVar("cbr", this.max_packet_size_byte);
				this.var_interarr_ms = new JERandomVar("cbr", (this.max_packet_size_byte * 8.0) / this.mean_load_Mbps
						* 1e3 / 1e6);

			} else if (this.type == TrafficType.saturation) {
				this.var_data_size_byte = new JERandomVar(aGenerator, "Uniform",
						this.minPacketSizeByte, this.max_packet_size_byte / 2.0);
				this.var_interarr_ms = null;

			} else if (this.type == TrafficType.disabled) {
				// no activity, this generator remains in sleep mode, define
				// default 'cbr' anyway
				this.var_data_size_byte = new JERandomVar("cbr", this.max_packet_size_byte);
				this.var_interarr_ms = new JERandomVar("cbr", ((this.minPacketSizeByte + this.max_packet_size_byte) / 2.0 * 8.0)
						/ this.mean_load_Mbps * 1e3 / 1e6);

			} else if (this.type == TrafficType.saturation_fixed) {
				this.var_data_size_byte = new JERandomVar("cbr", this.max_packet_size_byte);
				this.var_interarr_ms = null;

			} else {
				this.error("unknown type of traffic: " + this.type);
			}
			if (this.type != TrafficType.disabled) {
				this.theStatEval.setTcpTrafficType(stationAddress, port, fileSuffix);
				String aPath2Results = theStatEval.getPath2Results();

				if (this.EvalThrp) {
					String filename = "thrp_SA" + this.stationAddress + "_DA" + this.DA + "_AC" + this.AC + "_ID_"
							+ this.getHandlerId() + "_" + this.type + "_" + fileSuffix;
					this.endThrpResults = new JEStatEvalThrp(aPath2Results, filename + "_End");
					this.endThrpResults.setEvaluationStartTime_ms(theStatEval.getEvaluationStarttime().getTimeMs());
				}

				if (this.EvalOffer) {
					String filename = "offer_SA" + this.stationAddress + "_DA" + this.DA + "_AC" + this.AC + "_ID_"
							+ this.getHandlerId() + "_" + this.type + "_" + fileSuffix;
					this.theOffer = new JEStatEvalThrp(aPath2Results, filename);
					this.theOffer.setEvaluationStartTime_ms(theStatEval.getEvaluationStarttime().getTimeMs());
				}

				if (this.EvalDelay) {
					String filename = "delay_SA" + this.stationAddress + "_DA" + this.DA + "_AC" + this.AC + "_ID_"
							+ this.getHandlerId() + "_" + this.type + "_" + fileSuffix;
					this.endDelayResults = new JEStatEvalDelay(aPath2Results, filename + "_End",
							this.theHistogramNumOfBins, this.theHistogramMax_ms);
				}
				this.send(new JEEvent("eval_start_req", this, this.theStatEval.getEvaluationStarttime()));
			}
		} else {
			this.message("WARNING: messed up xml, dude.", 10);
		}
	}

	/*
	 * (non-Javadoc)
	 * 
	 * @see jemula.kernel.JEEventHandler#event_handler(jemula.kernel.JEEvent)
	 */

	public void event_handler(JEEvent anEvent) {
		JETime now = anEvent.getScheduledTime();
		String anEventName = anEvent.getName();
		this.theState = state.active;
		// an event arrived
		this.message("TG at Station " + this.stationAddress + " " + this.toString() + " received event '" + anEventName + "'", 10);
		this.theLastRxEvent = anEvent;
		if (anEventName.equals("start_req")) {
			handleStartReq(now);
		} else if (anEventName.equals("stop_req")) {
			if (now.isLaterThan(new JETime(0.0))) {
				stopped = true;
			}
		} else if (anEventName.equals("eval_start_req")) {
			handleEvalStartReq(now);
		} else if (anEventName.equals("TCPBufferFull")) {
			bufferBlocked = true;
		} else if (anEventName.equals("TCPBufferReady")) {
			handleTcpBufferReady(now);
		} else if (anEventName.equals("eval_req")) {
			handleEvalReq(now);
		} else if (anEventName.equals("empty_queue_ind")) {
			handleEmptyQueueInd(anEvent, now);
		} else if (anEventName.equals("TCPPacket_discarded_ind")) {
			// ignore this indication. It could be used for evaluation if
			// needed.
		} else if (anEventName.equals("TCPPacket_delivered_ind")) {
			// ignore this indication. It could be used for evaluation if
			// needed.
		} else if (anEventName.equals("hop_evaluation")) {
			// per-hop throughput/delay evaluation is not implemented; only
			// end-to-end evaluation (packet_exiting_system_ind below) is used.
		} else if (anEventName.equals("packet_exiting_system_ind")) {
			handlePacketExitingSystem(anEvent, now);
		} else if (anEventName.equals("newpacket_ind")) {
			handleNewPacketInd(now);
		} else {
			this.error("undefined event '" + anEventName + "' in state " + this.theState.toString());
		}
	}

	private void tcpDelivery(JETime deliveryTime) {
		if (dataSizeByte > 0) {
			this.parameterlist.clear();
			int packetSize = (int) this.var_data_size_byte.nextvalue();
			dataSizeByte -= packetSize;
			this.parameterlist.add(packetSize);
			this.parameterlist.add(this.seqNo);
			this.parameterlist.add(hopAddresses.get(0));
			this.parameterlist.add(this.getHandlerId());
			this.parameterlist.add(this.AC);
			this.parameterlist.add(hopAddresses.clone());
			this.parameterlist.add(port);
			this.parameterlist.add(isTcpStream);
			this.message("TG at Station " + this.stationAddress + " " + this.toString() + " sending TCP delivery request", 10);

			this.send(new JEEvent("TCPDeliv_req", this.tcp.getHandlerId(), deliveryTime, this.parameterlist));
			seqNo++;
		}
	}

	public int getAC() {
		return AC;
	}

	public void end_of_emulation() {
		if (this.type != TrafficType.disabled) {
			tcp.end_of_emulation();
			if (this.EvalThrp) {
				this.endThrpResults.end_of_emulation();
			}
			if (this.EvalDelay) {
				this.endDelayResults.end_of_emulation();
			}
			if (this.EvalOffer) {
				theOffer.end_of_emulation();
			}
			this.message("last packet seqno: " + this.seqNo + " | type: " + this.type, 10);
		}
	}

	public List<JEStatEvalThrp> getThrpResults() {
		if (endThrpResults == null) {
			return null;
		}
		List<JEStatEvalThrp> thrp = new ArrayList<>();
		thrp.add(endThrpResults);
		return thrp;
	}

	public List<JEStatEvalDelay> getDelayResults() {
		return null;
	}

	public JEStatEvalThrp getOffer() {
		return theOffer;
	}

	public boolean isEvaluatingOffer() {
		return EvalOffer;
	}

	public boolean isEvaluatingThrp() {
		return EvalThrp;
	}

	public boolean isEvaluatingDelay() {
		return EvalDelay;
	}

	public int getDA() {
		return DA;
	}

	public JETime getStartTime() {
		return this.startTime;
	}

	public JETime getStopTime() {
		return this.stopTime;
	}

	public int getEvaluationStartTimeStep() {
		double interval = theStatEval.getEvaluationInterval().getTimeMs();
		return (int) Math.floor(startTime.getTimeMs() / interval);
	}

	public int getEvaluationStopTimeStep() {
		double interval = theStatEval.getEvaluationInterval().getTimeMs();
		if (stopTime.getTimeMs() != 0.0) {
			return (int) Math.floor(stopTime.getTimeMs() / interval);
		}
		return theStatEval.getSampleCount();
	}

	public ArrayList<JE802HopInfo> getHopAddresses() {
		return hopAddresses;
	}

	public JE802StatEval getStatEval() {
		return theStatEval;
	}

	@Override
	public String toString() {
		return "DA:" + DA + " AC:" + AC;
	}

	private void initFromXml(Element trafficElem) throws XPathExpressionException {
		this.startTime = new JETime(Double.valueOf(trafficElem.getAttribute("starttime_ms")));
		this.stopTime = new JETime(Double.valueOf(trafficElem.getAttribute("stoptime_ms")));

		this.AC = Integer.valueOf(trafficElem.getAttribute("AC")); // Access
		// Category

		String typeStr = trafficElem.getAttribute("type"); // traffic type
		if (typeStr.equals("data")) {
			this.type = TrafficType.data;
		} else if (typeStr.equals("saturation")) {
			this.type = TrafficType.saturation;
		} else if (typeStr.equals("cbr")) {
			this.type = TrafficType.cbr;
		} else if (typeStr.equals("disabled")) {
			this.type = TrafficType.disabled;
		} else if (typeStr.equals("saturation_fixed")) {
			this.type = TrafficType.saturation_fixed;
		} else {
			// Was a bare System.err.println (without even a separating space:
			// "Undefined traffic typedta") that then carried on, leaving
			// `type` at its default null. Two ways that ends, neither of
			// them a readable error:
			//
			//   - mean_load_Mbps and max_packet_size_byte both positive:
			//     `type` stays null, and the first `switch (this.type)` in
			//     handleNewPacketInd throws NullPointerException. The
			//     switch's own `default:` branch cannot catch it - switching
			//     on a null enum throws before any case is considered - so
			//     the report names neither the attribute nor the station.
			//   - either of those at zero: the guard a few lines below
			//     rewrites `type` to `disabled`, and the station silently
			//     generates no traffic at all. The run completes and the
			//     results look like a quiet station rather than a typo.
			//
			// Same failure shape as the three System.err.printlns already
			// removed from JE802HybridChannelManager, and the same fix: this
			// is a scenario that cannot be simulated, so stop.
			this.error("Undefined traffic type '" + typeStr + "'. Valid values are"
					+ " data, saturation, saturation_fixed, cbr and disabled.");
		}
		this.seqNo = 0;
		String minimumSize = trafficElem.getAttribute("min_packet_size_byte");
		minPacketSizeByte = minimumSize.isEmpty() ? 0 : Integer.parseInt(minimumSize);
		this.max_packet_size_byte = Integer.valueOf(trafficElem.getAttribute("max_packet_size_byte")); // packet
		if (minPacketSizeByte < 0 || (minPacketSizeByte > 0 && minPacketSizeByte >= max_packet_size_byte)) {
			error("min_packet_size_byte must be nonnegative and below max_packet_size_byte");
		}
		// size
		this.mean_load_Mbps = Double.valueOf(trafficElem.getAttribute("mean_load_Mbps")); // offered
		// traffic

		if ((this.mean_load_Mbps < 1e-12) || (this.max_packet_size_byte < 1e-12)) {
			this.type = TrafficType.disabled;
		}
		String isTcp = trafficElem.getAttribute("isTcpTraffic");
		if (isTcp.equals("")) {
			this.isTcpStream = false;
		} else {
			this.isTcpStream = Boolean.valueOf(isTcp);
		}

		fileSuffix = trafficElem.getAttribute("fileSuffix");

		String portStr = trafficElem.getAttribute("port");
		// when there is no port attribute or when port is zero, we just
		// generate a random port
		if (portStr != null && !portStr.equals("") && !portStr.equals("0")) {
			this.port = Integer.valueOf(portStr);
		} else {
			this.port = theUniqueRandomGenerator.nextInt(1000000000);
			this.warning("no port specified in trafficgen, using random port " + this.port);
		}
		this.EvalOffer = Boolean.valueOf(trafficElem.getAttribute("EvalOffer"));
		this.EvalThrp = Boolean.valueOf(trafficElem.getAttribute("EvalThrp"));
		this.EvalDelay = Boolean.valueOf(trafficElem.getAttribute("EvalDelay"));
		this.theHistogramNumOfBins = Integer.valueOf(trafficElem.getAttribute("HistogramNumOfBins"));
		this.theHistogramMax_ms = Double.valueOf(trafficElem.getAttribute("HistogramMax_ms"));
		XPath xpath = XPathFactory.newInstance().newXPath();
		hopAddresses = new ArrayList<>();
		String fileSizeStr = trafficElem.getAttribute("fileSizeByte");
		if (fileSizeStr.equals("")) {
			this.dataSizeByte = Long.MAX_VALUE;
		} else {
			this.dataSizeByte = Long.valueOf(fileSizeStr);
		}
		NodeList hops = (NodeList) xpath.evaluate("MeshRoute/@*", trafficElem, XPathConstants.NODESET);
		if (hops.getLength() != 0) {
			this.warning("old mesh route format found, please change to new one!");
			for (int i = 0; i < hops.getLength(); i++) {
				hopAddresses.add(new JE802HopInfo(Integer.valueOf(hops.item(i).getNodeValue()), 6));
			}
		} else {
			Node route = (Node) xpath.evaluate("@MeshRoute", trafficElem, XPathConstants.NODE);
			if (route != null) {
				String routeString = route.getNodeValue();
				// remove first and last parenthesis
				routeString = routeString.substring(1, routeString.length() - 1);
				String[] hopList = routeString.split("\\);\\(");
				for (int i = 0; i < hopList.length; i++) {
					String[] parts = hopList[i].split(",");
					int address = Integer.valueOf(parts[0]);
					int channel = Integer.valueOf(parts[1]);
					hopAddresses.add(new JE802HopInfo(address, channel));
				}
			}
		}

		// Add destination address as last element of hop addresses
		String daString = trafficElem.getAttribute("DA");
		JE802HopInfo daInfo;
		int channel;
		// address has the format DA="(DA,channel)"
		if (daString.startsWith("(")) {
			daString = daString.substring(1, daString.length() - 1);
			String[] parts = daString.split(",");
			this.DA = Integer.valueOf(parts[0]);
			channel = Integer.valueOf(parts[1]);
			// address has old format DA="da"
		} else {
			channel = 6;
			this.DA = Integer.valueOf(daString);
		}
		daInfo = new JE802HopInfo(this.DA, channel);
		this.hopAddresses.add(daInfo);
	}

	/**
	 * Schedules this generator's first packet according to its traffic
	 * model - random inter-arrival, constant bit rate, or trace-driven.
	 */
	private void handleStartReq(final JETime now) {
		if (this.type == TrafficType.data) { // random data model
			JETime aNextPacketArrivalTime = JETime.add(now, new JETime(this.var_interarr_ms.nextvalue()));
			this.send(new JEEvent("newpacket_ind", this.getHandlerId(), aNextPacketArrivalTime));
		} else if (this.type == TrafficType.cbr) { // deterministic data
			// model
			JETime aNextPacketArrivalTime = JETime.add(now, new JETime(this.var_interarr_ms.nextvalue()));
			this.send(new JEEvent("newpacket_ind", this.getHandlerId(), aNextPacketArrivalTime));
		} else if (this.type == TrafficType.saturation) { // random data
			// model
			this.send(new JEEvent("newpacket_ind", this.getHandlerId(), now));
		} else if (this.type == TrafficType.saturation_fixed) { // random
			// data model
			this.send(new JEEvent("newpacket_ind", this.getHandlerId(), now));

		} else if (this.type == TrafficType.disabled) {
			// do nothing
		} else {
			this.error("unknown type of traffic: " + this.type);
		}
	}

	/**
	 * Start of the evaluation window: clear the accumulators so warm-up
	 * traffic does not contribute to the results.
	 */
	private void handleEvalStartReq(final JETime now) {
		if (this.EvalThrp) {
			this.endThrpResults.reset();
		}
		if (this.EvalDelay) {
			this.endDelayResults.reset();
		}
		if (this.EvalOffer) {
			theOffer.reset();
		}
		this.send(new JEEvent("eval_req", this, now));
	}

	/**
	 * The TCP send buffer has room again, so generation can resume.
	 */
	private void handleTcpBufferReady(final JETime now) {
		if (stopped) {
			return;
		}
		if (this.type == TrafficType.saturation || this.type == TrafficType.saturation_fixed) {
			if (!tcp.isBufferFull(port)) {
				this.send(new JEEvent("newpacket_ind", this.getHandlerId(), now));
			}
		}
		bufferBlocked = false;
	}

	/**
	 * One evaluation interval elapsed: write a row to each enabled
	 * per-generator statistic and re-arm.
	 */
	private void handleEvalReq(final JETime now) {
		this.send(new JEEvent("eval_req", this, now.plus(this.theStatEval.getEvaluationInterval())));
		double timeMs = now.getTimeMs();
		if (this.EvalThrp) {
			this.endThrpResults.evaluation(timeMs);
		}
		if (this.EvalOffer) {
			theOffer.evaluation(timeMs);
		}
		if (this.EvalDelay) {
			this.endDelayResults.evaluation(timeMs);
		}
	}

	/**
	 * The MAC's queue drained. For traffic models that only generate on
	 * demand, this is the cue to produce the next packet.
	 */
	private void handleEmptyQueueInd(final JEEvent anEvent, final JETime now) {
		int channel = (Integer) anEvent.getParameterList().get(1);
		// just make a new packet if the empty queue event was on our
		// channel
		boolean onSameChannel;
		if (JE802RoutingConstants.channelSwitchingEnabled) {
			// since we don't know on which channel we finally send, we just
			// generate a new packet
			onSameChannel = true;
		} else {
			onSameChannel = channel == hopAddresses.get(0).getChannel();
		}
		if (onSameChannel && (this.type == TrafficType.saturation || this.type == TrafficType.saturation_fixed)) {
			if (!isTcpStream) {
				this.send(new JEEvent("newpacket_ind", this.getHandlerId(), now));
			}
		}
	}

	/**
	 * A packet completed its journey: record it against this generator's own
	 * delay and throughput statistics.
	 */
	private void handlePacketExitingSystem(final JEEvent anEvent, final JETime now) {
		JE802TCPPacket packet = (JE802TCPPacket) anEvent.getParameterList().get(0);
		if (!packet.recordFirstDelivery()) {
			return;
		}
		if (EvalThrp) {
			endThrpResults.sample(now.getTimeMs(), packet.getSourceHandlerId(), packet.getSeqNo(),
					packet.getPayloadLength());
		}
		if (EvalDelay) {
			double delay = now.getTimeMs() - packet.getCreationTime().getTimeMs();
			endDelayResults.sample(now.getTimeMs(), packet.getSourceHandlerId(), packet.getSeqNo(), delay);
		}
		anEvent.getParameterList().add(this.AC);
		anEvent.getParameterList().add(this.stationAddress);
		this.send(anEvent, theStatEval);
	}

	/**
	 * A newly generated packet is ready to be handed down to the MAC.
	 */
	private void handleNewPacketInd(final JETime now) {
		// A stop is permanent. A later buffer-ready event can only lift backpressure.
		if (stopped || (stopTime.getTime() > 0 && !now.isEarlierThan(stopTime))) {
			return;
		}
		if (tcp.isBufferFull(port)) {
			bufferBlocked = true;
		}
		switch (this.type) {
		case data:
			JETime aNextPacketArrivalTime = JETime.add(now, new JETime(this.var_interarr_ms.nextvalue()));
			this.send(new JEEvent("newpacket_ind", this.getHandlerId(), aNextPacketArrivalTime));
			if (!bufferBlocked) {
				this.tcpDelivery(now);
			}
			break;
		case saturation:
			if (!bufferBlocked) {
				// do not create event for next packet. Wait for indication
				// from lower layer instead.
				this.tcpDelivery(now);
			}
			break;
		case saturation_fixed:
			if (!bufferBlocked) {
				// do not create event for next packet. Wait for indication
				// from lower layer instead.
				this.tcpDelivery(now);
			}
			break;
		case cbr:
			JETime aNextPacketArrivalT = JETime.add(now, new JETime(this.var_interarr_ms.nextvalue()));
			this.send(new JEEvent("newpacket_ind", this.getHandlerId(), aNextPacketArrivalT));
			if (!bufferBlocked) {
				this.tcpDelivery(now);
			}
			break;
		default:
			this.error("unknown type of traffic: " + this.type);
			break;
		}
		if (this.EvalOffer && !bufferBlocked) {
			this.theOffer.sample(theUniqueEventScheduler.now().getTimeMs(), this.stationAddress,
					(Integer) this.parameterlist.get(1), Double.valueOf(((Integer) this.parameterlist.get(0)).doubleValue()));
		}
		if (!bufferBlocked) {
			this.send(new JEEvent("packet_inject_into_system_ind", this.theStatEval.getHandlerId(), theUniqueEventScheduler
					.now(), this.parameterlist));
		}
	}

}
