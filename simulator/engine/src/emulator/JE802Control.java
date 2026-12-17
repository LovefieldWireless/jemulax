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

import gui.JE802TimelineRecorder;
import gui.JE802TimelineSink;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import org.w3c.dom.Node;

import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;

import kernel.JEEvent;
import kernel.JEEventScheduler;
import kernel.JETime;
import kernel.JEmula;
import layer0_medium.JEWirelessMedium;

import layer1_802Phy.JE802PhyMode;
import layer3_network.JE802RoutingConstants;

import station.JE802Station;
import util.Browser;
import visualization.JE802EarthVisualization;

/**
 * @author Stefan Mangold
 *
 */
public class JE802Control extends JEmula {

	private List<JE802Station> theListOfAllStations;

	private String thePath2Results;

	/** Collects the timeline for the browser viewer - see createGui(). */
	private JE802TimelineRecorder theTimelineRecorder;

	private JEEventScheduler theUniqueEventScheduler;

	private JEWirelessMedium theUniqueWirelessMedium;

	private Random theUniqueRandomBaseGenerator;

	private JE802TimelineSink theUniqueGui;

	private JE802StatEval theUniqueStatisticalEvaluation;

	private JE802EarthVisualization theUniqueEarthVisualizer;

	private Document theXmlScenario;

	private List<JE802PhyMode> theListOfPhyModes;

	private boolean visualize;

	public JE802Control(Document aDocument) {
		this.theXmlScenario = aDocument;
		this.theUniqueEventScheduler = new JEEventScheduler();
		this.theUniqueEarthVisualizer = null;
		this.theListOfPhyModes = new ArrayList<>();
		this.theListOfAllStations = new ArrayList<>(); // queue of theStations
		JE802ScenarioTime.validate(aDocument.getDocumentElement());
		this.parse_xml_and_create_entities();
		this.thePath2Results = theUniqueStatisticalEvaluation.getPath2Results();
		this.theUniqueEventScheduler.setPath2Results(this.thePath2Results);
	}

	public void emulate() {
		// Snapshot the timeline on every ten-percent boundary, so a browser
		// watching a long run sees it fill in rather than staring at a
		// placeholder until the end. writeTo is synchronized and rewrites the
		// whole file, so a snapshot is always internally consistent; the cost
		// is paid ten times per run instead of once, which is the trade.
		this.theUniqueEventScheduler.setProgressHook(this::snapshotTimeline);
		// One before the first event, so the page has a valid (empty) timeline to
		// load the moment it opens rather than a missing file and an error.
		this.snapshotTimeline();
		try {
			this.theUniqueEventScheduler.start();
		} finally {
			this.theUniqueEventScheduler.setProgressHook(null);
		}
	}

	/**
	 * Writes the timeline as it stands, without the closing summary line that
	 * {@link #exportTimeline()} prints. Failure here is deliberately quiet: an
	 * intermediate snapshot is a convenience, and the run must not end because
	 * one of them could not be written.
	 */
	/**
	 * Rows of each kind kept in a mid-run snapshot: the start of the run, where
	 * the viewer opens. Small enough that the browser finishes loading one
	 * before the next arrives - the whole point of a snapshot being partial.
	 */
	private static final int LIVE_SNAPSHOT_ROWS = 25000;

	private void snapshotTimeline() {
		if (this.theTimelineRecorder == null) {
			return;
		}
		try {
			this.theTimelineRecorder.writeTo(new java.io.File(this.thePath2Results), LIVE_SNAPSHOT_ROWS);
		} catch (java.io.IOException e) {
			this.warning("Timeline snapshot failed: " + e.getMessage());
		}
	}

	public void visualize() {
		if (this.visualize) {
			theUniqueEarthVisualizer.createDOM();
		}
		this.theXmlScenario = null;
	}

	public String getPath2Results() {
		return this.thePath2Results;
	}

	private void parse_xml_and_create_entities() {
		XPath xpath = XPathFactory.newInstance().newXPath();
		try {

			Element aRootElement = theXmlScenario.getDocumentElement();
			this.theUniqueGui = createGui(aRootElement);
			this.theUniqueStatisticalEvaluation = createControlElement(aRootElement, xpath);
			this.theUniqueWirelessMedium = createWirelessChannels(aRootElement, xpath);
			this.theUniqueEarthVisualizer = createEarthVisualizer(aRootElement, xpath);
			this.theListOfPhyModes = createPhyModes(aRootElement, xpath);
			this.theUniqueStatisticalEvaluation.setPhyModes(this.theListOfPhyModes);
			setRoutingConstants(aRootElement, xpath);
			this.createStations(aRootElement, xpath);
            if (theUniqueWirelessMedium.isSpectrumRecording()) {
                var nodes = aRootElement.getElementsByTagName("JE802Station");
                for (int i = 0; i < nodes.getLength(); i++) {
                    Element station = (Element) nodes.item(i);
                    Element mib = (Element) station.getElementsByTagName("MIB802.11-1999").item(0);
                    theTimelineRecorder.setupStation(Integer.parseInt(mib.getAttribute("dot11MACAddress")),
                            station.getAttribute("earthName"));
                }
            }
		} catch (XPathExpressionException e) {
			// This try block wraps the construction of the ENTIRE model - GUI,
			// statistics, medium, visualizer, PHY modes, routing constants and
			// every station. Printing and returning normally left whichever
			// half had been built behind and let the run continue against a
			// partly-null model, so the first symptom was an unrelated NPE
			// somewhere in the simulation rather than the malformed scenario
			// that actually caused it.
			this.error("Scenario XML could not be read.", e);
		}
	}

	/** Whether the scenario asks to see its timeline: showGui="true". */
	private boolean showGui;

	/**
	 * Builds the run's results page, {@code index.html}, with the run's
	 * Throughput and Delay, the plots its algorithms draw, and - when the
	 * scenario sets {@code showGui="true"} - the packet timeline. There is no
	 * Java window any more; the page opens in the browser when the run is done
	 * (see {@link #exportTimeline()}), and it is the page the web console shows.
	 *
	 * <p>So showGui decides whether the packets are recorded: the recorder is
	 * handed to the stations only then. Without it a run records no frames,
	 * backoffs or NAVs, which also keeps it faster and its page small.
	 */
	protected JE802TimelineSink createGui(Element aRootElement) throws XPathExpressionException {
		Element je802ControlElement = (Element) aRootElement.getElementsByTagName("JE802Control").item(0);
		this.showGui = Boolean.valueOf(je802ControlElement.getAttribute("showGui"));
		this.theTimelineRecorder = new JE802TimelineRecorder(this.theXmlScenario.getBaseURI());
		this.theTimelineRecorder.setPackets(this.showGui);
		return this.showGui ? this.theTimelineRecorder : null;
	}

	/**
	 * Writes the browser viewer next to the run's other results, and opens
	 * it in the browser when the scenario sets {@code showGui="true"} and
	 * there is a desktop to open it on.
	 *
	 * <p>Failure here is reported but never fatal: the simulation has already
	 * finished and every number it produced is already on disk. Throwing away
	 * a completed run because a viewer file could not be written would be a
	 * poor trade.
	 */
	public void exportTimeline() {
		if (this.theTimelineRecorder == null) {
			return;
		}
		try {
			if (theUniqueEarthVisualizer != null) {
				theTimelineRecorder.setAnimationFile(theUniqueEarthVisualizer.animationFile());
                theTimelineRecorder.setKmzFile(theUniqueEarthVisualizer.kmzFile());
			}
			java.io.File viewer = this.theTimelineRecorder.writeTo(new java.io.File(this.thePath2Results));
			long skipped = this.theTimelineRecorder.skipped();
			System.out.println(" JE802TimelineRecorder: " + (!this.showGui
					? (plot.JEPlots.algorithms().isEmpty() ? "Throughput and Delay" : "Throughput, Delay and the algorithms' plots")
							+ " written, no packet timeline (showGui=\"false\")."
					: this.theTimelineRecorder.size()
							+ (skipped == 0 ? " timeline events written."
									: " of " + (this.theTimelineRecorder.size() + skipped) + " timeline events written:"
											+ " the timeline stops at " + Math.round(this.theTimelineRecorder.cutMs())
											+ " ms, the rest is not displayed for performance reasons."))
					+ " Open " + viewer.getPath() + " in a browser.");
			// The algorithms' plots (ShowPlot="true") are on the same page. The
			// statistics plots every run has there do not open it by themselves.
			boolean plots = !plot.JEPlots.algorithms().isEmpty();
			if ((this.showGui || plots) && !Boolean.getBoolean("jemula.console")) {
				System.out.println(" " + (this.showGui ? "showGui" : "ShowPlot") + "=\"true\": "
						+ (Browser.open(viewer.toURI().toString())
								? "opening the run's page in your browser."
								: Browser.switchedOff() ? "not opened (JEMULA_OPEN_BROWSER); open the file above."
										: "no desktop here to open it on; open the file above."));
			}
		} catch (java.io.IOException e) {
			this.warning("Results page export failed: " + e.getMessage());
		}
	}

	protected void setRoutingConstants(Element aRootElement, XPath xpath) throws XPathExpressionException {
		Element routingParameters = (Element) xpath.evaluate("JE802RoutingParameters", aRootElement,
				XPathConstants.NODE);

		if (routingParameters == null) {
			this.warning("No <JE802RoutingParameters> in XML, using default values");
			return;
		}

		String enabledStr = routingParameters.getAttribute("routingEnabled");
		if (!enabledStr.isEmpty()) {
			JE802RoutingConstants.routingEnabled = Boolean.valueOf(enabledStr);
		}

		// dynamicChannelSwitching enabled
		String switchingStr = routingParameters.getAttribute("channelSwitchingEnabled");
		if (!switchingStr.isEmpty()) {
			JE802RoutingConstants.channelSwitchingEnabled = Boolean.valueOf(switchingStr);
		}

		String mcrMetricStr = routingParameters.getAttribute("multiChannelPathMetricEnabled");
		if (!mcrMetricStr.isEmpty()) {
			JE802RoutingConstants.MCRMetricEnabled = Boolean.valueOf(mcrMetricStr);
		}

		String routeTimeout = routingParameters.getAttribute("activeRouteTimeout_ms");
		if (!routeTimeout.isEmpty()) {
			double timeOut = Double.valueOf(routeTimeout);
			JE802RoutingConstants.ACTIVE_ROUTE_TIMEOUT = new JETime(timeOut);
		}

		String ipHeaderLengthStr = routingParameters.getAttribute("ipHeaderByte");
		if (!ipHeaderLengthStr.isEmpty()) {
			int headerLength = Integer.valueOf(ipHeaderLengthStr);
			JE802RoutingConstants.IP_HEADER_BYTE = headerLength;
		}

		String brokenStr = routingParameters.getAttribute("brokenLinkAfterLoss");
		if (!brokenStr.isEmpty()) {
			int brokenAfter = Integer.valueOf(brokenStr);
			JE802RoutingConstants.LINK_BREAK_AFTER_LOSS = brokenAfter;
		} else {
			JE802RoutingConstants.LINK_BREAK_AFTER_LOSS = 3;
		}

		String ttlStr = routingParameters.getAttribute("maxTTL");
		if (!ttlStr.isEmpty()) {
			int maxTTL = Integer.valueOf(ttlStr);
			JE802RoutingConstants.maxTTL = maxTTL;
		}

		String helloIntervalStr = routingParameters.getAttribute("helloInterval_ms");
		if (!helloIntervalStr.isEmpty()) {
			double interval = Integer.valueOf(helloIntervalStr);
			JE802RoutingConstants.HELLO_INTERVAL_MS = new JETime(interval);
		}

		String channelDelayStr = routingParameters.getAttribute("channelSwitchingDelay_ms");
		if (!channelDelayStr.isEmpty()) {
			double delay = Double.valueOf(channelDelayStr);
			JE802RoutingConstants.CHANNEL_SWITCHING_DELAY = new JETime(delay);
		}
	}

	protected void createStations(Element aRootElement, XPath xpath) throws XPathExpressionException {
		NodeList stationNodeList = (NodeList) xpath.evaluate("JE802Station", aRootElement, XPathConstants.NODESET);

		for (int i = 0; i < stationNodeList.getLength(); i++) {
			Node stationNode = stationNodeList.item(i);
			// A detached subtree prevents JAXP rebuilding a view of the entire large XML
			// document for each station-local query in geometry-only constellations.
			if (!theUniqueWirelessMedium.isRadioEnabled()) stationNode = stationNode.cloneNode(true);
			JE802Station station = new JE802Station(theUniqueEventScheduler, theUniqueWirelessMedium,
					theUniqueRandomBaseGenerator, theUniqueGui, theUniqueEarthVisualizer,
					theUniqueStatisticalEvaluation, stationNode, theListOfPhyModes);
			this.theListOfAllStations.add(station);
		}
		return;
	}

	protected List<JE802PhyMode> createPhyModes(Node theTopLevelNode, XPath xpath) throws XPathExpressionException {
		String expression = "JE802PhyModes";
		Node phyModesNode = (Node) xpath.evaluate(expression, theTopLevelNode, XPathConstants.NODE);

		List<JE802PhyMode> phyModes = new ArrayList<>();
		if (phyModesNode != null) {
			NodeList phyModeList = (NodeList) xpath.evaluate("aPhyMode", phyModesNode, XPathConstants.NODESET);
			for (int i = 0; i < phyModeList.getLength(); i++) {
				Node phyNode = phyModeList.item(i);
				phyModes.add(new JE802PhyMode(phyNode));
			}
		} else {
			this.error("No JE802PhyModes node specified in xml");
		}
		return phyModes;
	}

	protected JE802EarthVisualization createEarthVisualizer(Node theTopLevelNode, XPath xpath)
			throws XPathExpressionException {
		String expression = "//JE802Animation";
		String resultPath = theUniqueStatisticalEvaluation.getPath2Results();
		Element animationNode = (Element) xpath.evaluate(expression, theTopLevelNode, XPathConstants.NODE);
		this.visualize = Boolean.valueOf(animationNode.getAttribute("generateGoogleEarth"));
		// always instantiate, even if this.visualize=false. Some parameters are needed
		// for simulation in any case.
		JE802EarthVisualization earthVisualizer = new JE802EarthVisualization(animationNode, resultPath,
				this.theXmlScenario.getDocumentURI(), this.theListOfAllStations, this.theUniqueWirelessMedium);
		return earthVisualizer;
	}

	protected JE802StatEval createControlElement(Element aRootElement, XPath xpath) throws XPathExpressionException {
		Element je802ControlElement = (Element) aRootElement.getElementsByTagName("JE802Control").item(0);
		JE802StatEval statEval = null;
		if (je802ControlElement != null) {
			String anEmulationDuration = je802ControlElement.getAttribute("EmulationDuration_ms");
			JETime anEmulationEnd = new JETime(Double.parseDouble(anEmulationDuration));
			this.theUniqueEventScheduler.setEmulationEnd(anEmulationEnd);
			Node statEvalNode = (Node) xpath.evaluate("JE802StatEval", je802ControlElement, XPathConstants.NODE);
			if (statEvalNode != null) {
				long aSeed = Long.valueOf(((Element) statEvalNode).getAttribute("seed"));
				theUniqueRandomBaseGenerator = new Random(aSeed);
				statEval = new JE802StatEval(theUniqueEventScheduler, theUniqueRandomBaseGenerator, statEvalNode);
				statEval.send(new JEEvent("start_req", statEval, theUniqueEventScheduler.now()));
			} else {
				this.warning("No JE802StatEval node specified in xml");
			}
		} else {
			this.error("No JE802Control node specified in xml");
		}
		return statEval;
	}

	protected JEWirelessMedium createWirelessChannels(Element aRootElement, XPath xpath)
			throws XPathExpressionException {

		Node channelNode = (Node) xpath.evaluate("JEWirelessChannels", aRootElement, XPathConstants.NODE);

		JEWirelessMedium wirelessMedium = null;
		if (channelNode != null) {
			wirelessMedium = new JEWirelessMedium(theUniqueEventScheduler, theUniqueRandomBaseGenerator, channelNode);
            if (wirelessMedium.isSpectrumRecording()) {
                double endMs = theUniqueEventScheduler.getEmulationEnd().getTimeMs();
                Element channels = (Element) channelNode;
                if (channels.hasAttribute("spectrumEnd_ms")) {
                    double limit = Double.parseDouble(channels.getAttribute("spectrumEnd_ms"));
                    if (!Double.isFinite(limit) || limit < 0.001) {
                        throw new IllegalArgumentException("spectrumEnd_ms must be at least 0.001 ms");
                    }
                    endMs = Math.min(endMs, limit);
                }
                theTimelineRecorder.setSpectrumEnabled(endMs);
                wirelessMedium.setSpectrumSink(theTimelineRecorder);
            }
		} else {
			this.error("No JEWirelessChannels specified in xml");
		}
		return wirelessMedium;
	}
}
