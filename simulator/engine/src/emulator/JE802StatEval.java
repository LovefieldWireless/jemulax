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

package emulator;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import kernel.JEEvent;
import kernel.JEEventHandler;
import kernel.JEEventScheduler;
import kernel.JETime;
import layer1_802Phy.JE802PhyMode;
import layer2_80211Mac.JE802HopInfo;
import layer2_80211Mac.JE802_11Mpdu;
import layer4_transport.JE802TCPPacket;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

import statistics.JEStatEvalDelay;
import statistics.JEStatEvalThrp;

/**
 * Collects per-run statistics and writes the result files students actually
 * read.
 *
 * <p>This is the end of the pipeline: every station reports offered traffic,
 * delivered throughput and end-to-end delay here, and at
 * {@code end_of_emulation} the accumulated series are written out under the
 * scenario's {@code Path2Results} directory as {@code .csv}, plus per-flow
 * breakdowns named after the source/destination/access-category tuple.
 *
 * <p>Those files are also what the golden-master harness diffs, which makes
 * this class the de facto definition of "observable behavior" for the whole
 * simulator: a change that does not alter what is written here is, by the
 * project's own rules, behavior-preserving. The one exception is a
 * wall-clock timestamp stamped into each {@code .m} header, which the
 * harness strips before comparing.
 */
public class JE802StatEval extends JEEventHandler {

	private boolean flag_EvalThrpPerAC;
	private boolean flag_EvalOfferPerAC;
	private boolean flag_EvalDelayPerAC;
	private boolean flag_EvalTotalThrp;
	private boolean flag_EvalTotalOffer;
	private boolean flag_EvalTotalDelay;
	private boolean flag_EvalPower;
	private List<JEStatEvalThrp> theThrpResultsPerACList;
	private List<JEStatEvalDelay> theDelayResultsPerACList;
	private List<JEStatEvalThrp> theOfferResultsPerACList;
	private JEStatEvalThrp theTotalThrpResults;
	private JEStatEvalThrp theTotalOfferResults;
	private JEStatEvalDelay theTotalDelayResults;
	private String path2Results;
	private JETime theEvaluationInterval;
	private JETime theEvaluationStarttime;
	private int theHistogramNumOfBins;
	private double theHistogramMax_ms;

	private JE802PowerEval powerEval;

	private JE802RouteEval routeEval;

	private JE802PhyModeEval phyModeEval;

	private JE802PacketCountEval countEval;

	private JE802TCPRetransmissionEval tcpRetransmissionEval;

	// per-AC result lists are grown lazily as higher AC indices are first seen;
	// ArrayList has no Vector-style setSize(), so this pads with null the same
	// way Vector.setSize() used to.
	private static void growTo(List<?> list, int size) {
		while (list.size() < size) {
			list.add(null);
		}
	}

	public JE802StatEval(JEEventScheduler aScheduler, Random aGenerator, Node aTopLevelNode) {
		super(aScheduler, aGenerator);

		Element statEvalElem = (Element) aTopLevelNode;
		if (statEvalElem.getNodeName().equals("JE802StatEval")) {
			this.theState = state.idle;
			this.theThrpResultsPerACList = new ArrayList<>();
			this.theDelayResultsPerACList = new ArrayList<>();
			this.theOfferResultsPerACList = new ArrayList<>();

			this.path2Results = statEvalElem.getAttribute("Path2Results");
			this.flag_EvalThrpPerAC = Boolean.valueOf(statEvalElem.getAttribute("EvalThrpPerAC"));
			this.flag_EvalDelayPerAC = Boolean.valueOf(statEvalElem.getAttribute("EvalDelayPerAC"));
			this.flag_EvalOfferPerAC = Boolean.valueOf(statEvalElem.getAttribute("EvalOfferPerAC"));
			this.flag_EvalTotalDelay = Boolean.valueOf(statEvalElem.getAttribute("EvalTotalDelay"));
			this.flag_EvalTotalThrp = Boolean.valueOf(statEvalElem.getAttribute("EvalTotalThrp"));
			this.flag_EvalTotalOffer = Boolean.valueOf(statEvalElem.getAttribute("EvalTotalOffer"));
			this.flag_EvalPower = Boolean.valueOf(statEvalElem.getAttribute("EvalPower"));
			this.theEvaluationInterval = new JETime(Double.parseDouble(statEvalElem.getAttribute("EvaluationInterval_ms")));
			this.theEvaluationStarttime = new JETime(Double.parseDouble(statEvalElem.getAttribute("EvaluationStarttime_ms")));
			this.powerEval = new JE802PowerEval(path2Results, this.theEvaluationStarttime,
					theUniqueEventScheduler.getEmulationEnd());
			this.routeEval = new JE802RouteEval(theUniqueEventScheduler.getEmulationEnd());
			this.phyModeEval = new JE802PhyModeEval(this.path2Results, this.theEvaluationStarttime, this.theEvaluationInterval);
			this.countEval = new JE802PacketCountEval();
			this.tcpRetransmissionEval = new JE802TCPRetransmissionEval(path2Results, theUniqueEventScheduler);
			// The Throughput and Delay plots on the timeline page run over the whole run.
			plot.JEStatPlots.setRunLength_ms(theUniqueEventScheduler.getEmulationEnd().getTimeMs());
			// A non-positive interval is fatal rather than merely odd. It
			// divides by zero in getSampleCount(), and worse, evaluation
			// reschedules itself with `now.plus(theEvaluationInterval)` - so
			// an interval of 0 queues the next evaluation at the current
			// instant, for ever, and the run hangs at one timestamp with no
			// message explaining why.
			//
			// Unlike most guards added in this project this one is checked
			// against a parsed attribute rather than a computed branch, so
			// grepping the scenarios settles reachability completely: every
			// EvaluationInterval_ms in the repository is 200, 500 or 1000.
			if (this.theEvaluationInterval.getTimeMs() <= 0.0) {
				this.error("EvaluationInterval_ms must be greater than zero, got "
						+ this.theEvaluationInterval.getTimeMs()
						+ " - evaluation would reschedule itself at the same instant for ever");
			}
			if (this.theEvaluationStarttime.isLaterThan(theUniqueEventScheduler.getEmulationEnd())) {
				this.warning("Evaluation start time later than simulation end. There will be no evaluation result!");
			}
			this.theHistogramNumOfBins = Integer.valueOf(statEvalElem.getAttribute("HistogramNumOfBins"));
			this.theHistogramMax_ms = Double.valueOf(statEvalElem.getAttribute("HistogramMax_ms"));

			if (this.flag_EvalTotalThrp) {
				this.theTotalThrpResults = new JEStatEvalThrp(this.path2Results, "total_thrp");
				this.theTotalThrpResults.setEvaluationStartTime_ms(this.theEvaluationStarttime.getTimeMs());
			}

			if (this.flag_EvalTotalOffer) {
				this.theTotalOfferResults = new JEStatEvalThrp(this.path2Results, "total_offer");
				this.theTotalOfferResults.setEvaluationStartTime_ms(this.theEvaluationStarttime.getTimeMs());
			}

			if (this.flag_EvalTotalDelay) {
				this.theTotalDelayResults = new JEStatEvalDelay(this.path2Results,"total_delay",
						this.theHistogramNumOfBins, this.theHistogramMax_ms);
			}

		} else {
			this.error("XML definition " + statEvalElem.getNodeName() + " found, but JE802Station expected!");
		}
	}

	@Override
	public void event_handler(JEEvent anEvent) {
		JETime now = anEvent.getScheduledTime();
		String anEventName = anEvent.getName();

		if (this.theState == state.idle) {

			if (anEventName.equals("stop_req")) {
				// ignore;

			} else if (anEventName.equals("start_req")) {
				handleStartReqWhileIdle(now);
			}
		} else if (this.theState == state.active) {
			if (anEventName.equals("start_req")) {
				// ignore
			} else if (anEventName.equals("stop_req")) {
				this.theState = state.idle;

			} else if (anEventName.equals("eval_start_req")) {
				handleEvalStartReq(now);
			} else if (anEventName.equals("eval_req")) {
				handleEvalReq(now);
			} else if (anEventName.equals("packet_exiting_system_ind")) {
				handlePacketExitingSystem(anEvent, now);
			} else if (anEventName.equals("packet_inject_into_system_ind")) {
				handlePacketInjectIntoSystem(anEvent, now);
			} else if (anEventName.equals("hop_evaluation")) {
				//				no hop evaluation
			} else {
				this.error("undefined event '" + anEventName + "' in state " + this.theState);
			}
		} else {
			this.error("undefined event handler state '" + this.theState + "'.");
		}
	}


	/**
	 * Arms the first evaluation, either immediately or at the configured
	 * start time, and moves to the active state.
	 */
	private void handleStartReqWhileIdle(final JETime now) {
	if (now.getTimeMs() >= this.theEvaluationStarttime.getTimeMs()) {
		this.send("eval_start_req", this);
	} else {
		this.send(new JEEvent("eval_start_req", this, this.theEvaluationStarttime));
	}
	this.theState = state.active;
	}

	/**
	 * Start of the evaluation window: clears every accumulator so the
	 * warm-up period does not contribute to the results.
	 */
	private void handleEvalStartReq(final JETime now) {
	if (this.flag_EvalTotalThrp)
		this.theTotalThrpResults.reset();
	if (this.flag_EvalTotalOffer)
		this.theTotalOfferResults.reset();
	if (this.flag_EvalTotalDelay)
		this.theTotalDelayResults.reset();
	if (this.flag_EvalThrpPerAC) {
		// loop through list
		for (int cnt = 0; cnt < this.theThrpResultsPerACList.size(); cnt++)
			if (this.theThrpResultsPerACList.get(cnt) != null) {
				this.theThrpResultsPerACList.get(cnt).reset();
			}
	}
	if (this.flag_EvalDelayPerAC) {
		// loop through list
		for (int cnt = 0; cnt < this.theDelayResultsPerACList.size(); cnt++)
			if (this.theDelayResultsPerACList.get(cnt) != null) {
				this.theDelayResultsPerACList.get(cnt).reset();
			}
	}
	if (this.flag_EvalOfferPerAC) {
		// loop through list
		for (int cnt = 0; cnt < this.theOfferResultsPerACList.size(); cnt++)
			if (this.theOfferResultsPerACList.get(cnt) != null) {
				this.theOfferResultsPerACList.get(cnt).reset();
			}
	}
	this.send(new JEEvent("eval_req", this, now));

	}

	/**
	 * One evaluation interval elapsed: write a row to every enabled
	 * statistic, then re-arm for the next interval.
	 *
	 * <p>This is what produces the time series in the .csv and .m outputs -
	 * one row per interval per enabled metric.
	 */
	private void handleEvalReq(final JETime now) {
	this.send(new JEEvent("eval_req", this, now.plus(this.theEvaluationInterval)));
	if (this.flag_EvalThrpPerAC) {
		// loop through list
		for (int cnt = 0; cnt < this.theThrpResultsPerACList.size(); cnt++)
			if (this.theThrpResultsPerACList.get(cnt) != null) {
				this.theThrpResultsPerACList.get(cnt).evaluation(now.getTimeMs());
			}
	}
	if (this.flag_EvalDelayPerAC) {
		// loop through list
		for (int cnt = 0; cnt < this.theDelayResultsPerACList.size(); cnt++)
			if (this.theDelayResultsPerACList.get(cnt) != null) {
				this.theDelayResultsPerACList.get(cnt).evaluation(now.getTimeMs());
			}
	}
	if (this.flag_EvalOfferPerAC) {
		// loop through list
		for (int cnt = 0; cnt < this.theOfferResultsPerACList.size(); cnt++)
			if (this.theOfferResultsPerACList.get(cnt) != null) {
				this.theOfferResultsPerACList.get(cnt).evaluation(now.getTimeMs());
			}
	}
	if (this.flag_EvalTotalThrp) {
		this.theTotalThrpResults.evaluation(now.getTimeMs());
	}
	if (this.flag_EvalTotalOffer) {
		this.theTotalOfferResults.evaluation(now.getTimeMs());
	}
	if (this.flag_EvalTotalDelay) {
		this.theTotalDelayResults.evaluation(now.getTimeMs());
	}
	phyModeEval.evaluate();
	routeEval.evaluate();
	tcpRetransmissionEval.evaluate();

	}

	/**
	 * Records a packet that made it out of the system: its delay and its
	 * contribution to throughput, both overall and per access category.
	 *
	 * <p>Samples are only taken once the evaluation start time has passed, so
	 * a scenario can exclude its own warm-up from the results.
	 */
	private void handlePacketExitingSystem(final JEEvent anEvent, final JETime now) {
	this.parameterlist = anEvent.getParameterList();
	JE802TCPPacket tcpPacket = (JE802TCPPacket) this.parameterlist.get(0);
	int anAC = (Integer) this.parameterlist.get(1);
	int SA = (Integer) this.parameterlist.get(2);
	double aDelay = theUniqueEventScheduler.now().getTimeMs() - tcpPacket.getCreationTime().getTimeMs();
	long seqNo = tcpPacket.getSeqNo();
	int length = tcpPacket.getPayloadLength();

	if (anEvent.getScheduledTime().isLaterThan(theEvaluationStarttime)) {
		if (this.flag_EvalTotalThrp) {
			this.theTotalThrpResults.sample(now.getTimeMs(), SA, seqNo, length);
		}
		if (this.flag_EvalTotalDelay) {
			this.theTotalDelayResults.sample(now.getTimeMs(), SA, seqNo, aDelay);
		}
		if (this.flag_EvalThrpPerAC) {
			growTo(this.theThrpResultsPerACList, anAC + 1);
			if (this.theThrpResultsPerACList.get(anAC) == null) {
				this.theThrpResultsPerACList.set(anAC,
								newThrpEval("thrp_AC" + anAC));
			}
			this.theThrpResultsPerACList.get(anAC).sample(now.getTimeMs(), SA, seqNo, length);
		}
		if (this.flag_EvalDelayPerAC) {
			growTo(this.theDelayResultsPerACList, anAC + 1);
			if (this.theDelayResultsPerACList.get(anAC) == null) {
				this.theDelayResultsPerACList.set(anAC,
								new JEStatEvalDelay(this.path2Results, "delay_AC" + anAC,
										this.theHistogramNumOfBins, this.theHistogramMax_ms));
			}
			this.theDelayResultsPerACList.get(anAC).sample(now.getTimeMs(), SA, seqNo, aDelay);
		}
	}

	}

	/**
	 * Records a packet entering the system, for the *offered* load figures -
	 * what the traffic generator asked for, as opposed to what actually got
	 * through.
	 */
	private void handlePacketInjectIntoSystem(final JEEvent anEvent, final JETime now) {
	this.parameterlist = anEvent.getParameterList();
	int sourceID = (Integer) this.parameterlist.get(3);
	int seqNo = (Integer) this.parameterlist.get(1);
	if (this.flag_EvalTotalOffer) {
		this.theTotalOfferResults.sample(theUniqueEventScheduler.now().getTimeMs(), sourceID, seqNo,
				Double.valueOf((Integer) this.parameterlist.get(0))); // framebody
	}
	if (this.flag_EvalOfferPerAC) {
		Integer anAC = ((Integer) this.parameterlist.get(4));
		growTo(this.theOfferResultsPerACList, anAC + 1);
		if (this.theOfferResultsPerACList.get(anAC) == null) {
			this.theOfferResultsPerACList.set(anAC,
							newThrpEval("offer_AC" + anAC));
		}
		this.theOfferResultsPerACList.get(anAC).sample(theUniqueEventScheduler.now().getTimeMs(),
				sourceID, seqNo, Double.valueOf((Integer) this.parameterlist.get(0)));
	}
	}

	@Override
	public void end_of_emulation() {
		if (this.flag_EvalThrpPerAC) {
			// loop through list
			for (int cnt = 0; cnt < this.theThrpResultsPerACList.size(); cnt++)
				if (this.theThrpResultsPerACList.get(cnt) != null) {
					this.theThrpResultsPerACList.get(cnt).end_of_emulation();
				}
		}
		if (this.flag_EvalDelayPerAC) {
			// loop through list
			for (int cnt = 0; cnt < this.theDelayResultsPerACList.size(); cnt++)
				if (this.theDelayResultsPerACList.get(cnt) != null) {
					this.theDelayResultsPerACList.get(cnt).end_of_emulation();
				}
		}
		if (this.flag_EvalOfferPerAC) {
			// loop through list
			for (int cnt = 0; cnt < this.theOfferResultsPerACList.size(); cnt++)
				if (this.theOfferResultsPerACList.get(cnt) != null) {
					this.theOfferResultsPerACList.get(cnt).end_of_emulation();
				}
		}
		if (this.flag_EvalTotalThrp) {
			this.theTotalThrpResults.end_of_emulation();
		}
		if (this.flag_EvalTotalDelay) {
			this.theTotalDelayResults.end_of_emulation();
		}
		if (this.flag_EvalTotalOffer) {
			this.theTotalOfferResults.end_of_emulation();
		}
		if (this.flag_EvalPower) {
			powerEval.evaluatePowerConsumption();
		}
		phyModeEval.endOfEmulation();
		countEval.endOfEmulation();
		tcpRetransmissionEval.endOfEmulation();
	}

	@Override
	public void display_status() {
		System.out.println("=========== JEmula object (" + this.getClass() + ") ==========");
		System.out.println("  - evalThrpPerAC:           " + this.flag_EvalThrpPerAC);
		System.out.println("  - evalDelayPerAC:          " + this.flag_EvalDelayPerAC);
		System.out.println("  - evalOfferPerAC:          " + this.flag_EvalOfferPerAC);
		System.out.println("  - evalTotalThrp:           " + this.flag_EvalTotalThrp);
		System.out.println("  - evalTotalDelay:          " + this.flag_EvalTotalDelay);
		System.out.println("  - evalTotalDelay80215Disc: " + this.flag_EvalTotalDelay);
		System.out.println("  - evalTotalOffer:          " + this.flag_EvalTotalOffer);
		System.out.println("  - thePath2Results:         " + this.path2Results);
		System.out.println("  - evaluation interval:     " + this.theEvaluationInterval);
		System.out.println("  - evaluation starttime:    " + this.theEvaluationStarttime);
	}

	public String getPath2Results() {
		return path2Results;
	}

	public int getSampleCount() {
		return Double.valueOf((this.getEvaluationEnd().getTimeMs() - theEvaluationStarttime.getTimeMs())
				/ theEvaluationInterval.getTimeMs()).intValue();
	}

	public JETime getEvaluationInterval() {
		return theEvaluationInterval;
	}

	/**
	 * A throughput evaluator that knows when sampling starts.
	 *
	 * <p>Its overall-throughput denominator is elapsed time since the first
	 * sample could have been taken, so every one of these has to be told the
	 * scenario's evaluation start time or it divides by the wrong interval.
	 */
	private JEStatEvalThrp newThrpEval(final String aFileName) {
		JEStatEvalThrp eval = new JEStatEvalThrp(this.path2Results, aFileName);
		eval.setEvaluationStartTime_ms(this.theEvaluationStarttime.getTimeMs());
		return eval;
	}

	public JETime getEvaluationStarttime() {
		return theEvaluationStarttime;
	}

	public JETime getEvaluationEnd() {
		return this.theUniqueEventScheduler.getEmulationEnd();
	}

	public JE802RouteEval getRouteEval() {
		return routeEval;
	}

	public JE802PhyModeEval getPhyModeEval() {
		return phyModeEval;
	}

	public void setPhyModes(List<JE802PhyMode> availablePhymodes) {
		phyModeEval.setPhyModes(availablePhymodes);
	}

	public JE802TCPRetransmissionEval getTcpRetransmissionEval() {
		return tcpRetransmissionEval;
	}

	public void recordPhyMode(int fromAddr, int toAddr, JETime when, JE802PhyMode phyMode) {
		phyModeEval.recordTransmission(fromAddr, toAddr, when, phyMode);
	}

	public void recordPowerTx(int station, int phyId, JETime when, JETime duration) {
		if (this.flag_EvalPower) {
			powerEval.recordPowerTx(station, phyId, when, duration);
		}
	}

	public void recordPowerRx(int station, int phyId, JETime when, JETime duration) {
		if (this.flag_EvalPower) {
			powerEval.recordPowerRx(station, phyId, when, duration);
		}
	}

	public void linkBroken(JE802HopInfo linkSource, JE802HopInfo linkDestination, JETime when) {
		routeEval.linkBroken(linkSource.getAddress(), linkDestination.getAddress(), when);
	}

	public void addPacketForCounts(JE802_11Mpdu aMpdu) {
		countEval.addTransmittedPacket(aMpdu);
	}

	public void addRoute(JE802HopInfo source, JE802HopInfo da, JETime when, List<JE802HopInfo> hops) {
		routeEval.addRoute(source.getAddress(), da.getAddress(), when, hops);
	}

	public void tcpPacketSent(int station, int port) {
		tcpRetransmissionEval.sentPacket(station, port);
	}

	public void tcpPacketAcked(int station, int port) {
		tcpRetransmissionEval.ackedPacket(station, port);
	}

	public void setTcpTrafficType(int station, int port, String type) {
		tcpRetransmissionEval.setTrafficType(station, port, type);
	}
}