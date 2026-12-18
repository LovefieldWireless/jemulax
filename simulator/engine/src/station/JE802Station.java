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

package station;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;

import kernel.JEEvent;
import kernel.JEEventScheduler;
import kernel.JETime;
import kernel.JEmula;
import layer0_medium.JEWirelessMedium;
import layer1_80211Phy.JE802_11Phy;
import layer1_802Phy.JE802Mobility;
import layer1_802Phy.JE802Phy;
import layer1_802Phy.JE802PhyMode;
import layer2_802Mac.JE802_Mac;
import layer2_80211Mac.JE802_11Mac;
import layer3_network.JE802RouteManager;
import layer4_transport.JE802TCPManager;
import layer5_application.JE802TrafficGen;
import visualization.JE802EarthVisualization;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import emulator.JE802StatEval;
import gui.JE802TimelineSink;

/**
 * One simulated wireless station, assembled from a {@code <JE802Station>}
 * element in the scenario XML.
 *
 * <p>This is the composition root for a station's protocol stack rather than
 * a behavioral class - it parses the XML and wires up the collaborators that
 * do the actual work, one per layer:
 *
 * <ul>
 *   <li>{@link layer5_application.JE802TrafficGen} - generates offered
 *       traffic (a station may have several, e.g. one per access category)</li>
 *   <li>{@link layer4_transport.JE802TCPManager} - optional TCP endpoints</li>
 *   <li>{@link layer3_network.JE802RouteManager} - IP/AODV routing</li>
 *   <li>{@link layer2_80211Mac.JE802_11Mac} - the 802.11 MAC, including the
 *       per-access-category backoff entities</li>
 *   <li>{@link layer1_802Phy.JE802Phy} - the PHY, which registers itself
 *       with the shared {@link layer0_medium.JEWirelessMedium}</li>
 *   <li>{@link JE802Sme} - the Station Management Entity, the cross-layer
 *       coordinator</li>
 *   <li>{@link layer1_802Phy.JE802Mobility} - position over time</li>
 * </ul>
 *
 * <p>Everything is created in constructor order because later layers need
 * references to earlier ones; the ordering in the constructor is therefore
 * load-bearing, not stylistic. The station itself owns no per-frame logic
 * and appears nowhere in the simulation's hot path.
 */
public class JE802Station extends JEmula {

  private List<JE802TrafficGen> trafficGenerators;

  private JE802_11Mac theMac;

  private final JE802StatEval statEval;

  private JE802Mobility mobility;

  private JE802Sme theSme;

  private JE802RouteManager ipLayer;

  private JE802TCPManager tcp;

  private JE802Phy thePhy;

  private final XPath xpath = XPathFactory.newInstance().newXPath();

  /**
   * Builds a whole station from its {@code <JE802Station>} element: SME,
   * mobility, PHY, MAC, router, TCP manager and traffic generators, in that
   * order, because each layer needs the one below it.
   *
   * <p><b>Deliberately left as one method</b>, despite running past the
   * 60-line guidance in {@code _project/GUIDE.md} §4. It is a linear
   * construction sequence with no branching to speak of - six labelled
   * phases, each a handful of statements, each communicating with the next
   * only through fields. Splitting it would mean six private methods taking
   * three to six constructor parameters apiece, and a reader following how a
   * station comes together would have to jump between them to see an order
   * that is currently just top to bottom.
   *
   * <p>The repetition that WAS worth removing - five hand-written
   * lookup-and-null-check blocks for required child elements - is now
   * {@link #requiredChild}.
   */
  public JE802Station(JEEventScheduler aScheduler, JEWirelessMedium aChannel, Random aGenerator, JE802TimelineSink aGui, JE802EarthVisualization aViz, JE802StatEval aStatEval, Node topLevelNode, List<JE802PhyMode> phyModes) throws XPathExpressionException {
    Element aTopLevelNode = (Element) topLevelNode;
    this.theUniqueEventScheduler = aScheduler;
    this.statEval = aStatEval;
    if (aTopLevelNode.getNodeName().equals("JE802Station")) {
      this.message("XML definition " + aTopLevelNode.getNodeName() + " found.", 1);

      this.trafficGenerators = new ArrayList<>();

      if (aTopLevelNode.hasChildNodes()) {
        // ------------------------------------------------------------------------------------------------
        // -- create SME (Station Management Entity):
        Node smeNode = requiredChild(aTopLevelNode, "JE802SME");
        this.message("allocating " + smeNode.getNodeName(),10);
        this.theSme = new JE802Sme(aScheduler, aGenerator);

        // ----------------------------------------------------------------------------------------
        // -- create mobility:
        Node mobNode = requiredChild(aTopLevelNode, "JE802Mobility");
        this.message("allocating " + mobNode.getNodeName(), 10);
        this.mobility = new JE802Mobility(mobNode, aViz.getTheBaseLongitude(), aViz.getTheBaseLatitude());

        // ----------------------------------------------------------------------------------------
        // create PHY layer:
        Node phyNode = requiredChild(aTopLevelNode, "JE80211PHY");
        this.thePhy = new JE802_11Phy(aScheduler, statEval, aGenerator,
            aChannel, aGui, phyNode);
        this.thePhy.setThePhyModeList(phyModes);
        this.thePhy.setMobility(this.mobility);
        this.thePhy.send(new JEEvent("start_req", this.thePhy,
            theUniqueEventScheduler.now()));

        // ----------------------------------------------------------------------------------------
        // -- create MAC layer:
        Node macNode = requiredChild(aTopLevelNode, "JE80211MAC");
        this.message("allocating " + macNode.getNodeName(), 10);
        JE802_11Mac aMac = new JE802_11Mac(aScheduler, aStatEval,
            aGenerator, aGui, aChannel, macNode,
            this.theSme.getHandlerId(),this.thePhy);
        this.theMac = aMac;
        this.theMac.getMlme().getTheAlgorithm().compute();

        this.theSme.setMac(this.theMac);
        this.thePhy.setMac(this.theMac);
        this.theMac.setPhy(this.thePhy);
        if (!aChannel.isRadioEnabled() && "true".equals(((Element) smeNode).getAttribute("beaconEnabled"))) {
          throw new IllegalArgumentException("radioEnabled=false: disable AP beacons for a geometry-only run");
        }
        this.theSme.configureBeacons((Element) smeNode);

        this.ipLayer = new JE802RouteManager(aScheduler,aGenerator, this.theSme, statEval);
        this.theSme.setIpHandlerId(this.ipLayer.getHandlerId());

        // ------------------------------------------------------------------------------------------------
        // -- create TCP Manager:
        Node tcpNode = (Node) xpath.evaluate("JE802TCP", aTopLevelNode,
            XPathConstants.NODE);
        this.tcp = new JE802TCPManager(aScheduler, aGenerator, tcpNode,
            this.ipLayer, this.statEval);
        this.ipLayer.setTcpHandlerId(tcp.getHandlerId());

        // ----------------------------------------------------------------------------------------
        // -- create traffic generators:
        NodeList tgList = (NodeList) xpath.evaluate("JE802TrafficGen",
            aTopLevelNode, XPathConstants.NODESET);
        for (int i = 0; i < tgList.getLength(); i++) {
          Node tgNode = tgList.item(i);
          this.message("allocating " + tgNode.getNodeName(), 10);
          JE802TrafficGen aNewTrafficGen = new JE802TrafficGen(
              aScheduler, aGenerator, tgNode,
              this.theMac.getMacAddress(), aStatEval, tcp);
          this.trafficGenerators.add(aNewTrafficGen);
          // stop generating traffic, usually not used:
          aNewTrafficGen.send(new JEEvent("stop_req", aNewTrafficGen,
              aNewTrafficGen.getStopTime()));
          // start generating traffic:
          aNewTrafficGen.send(new JEEvent("start_req",
              aNewTrafficGen, aNewTrafficGen.getStartTime()));
        }
      } else {
        this.message("XML definition " + aTopLevelNode.getNodeName()
        + " has no child nodes!", 10);
      }
    } else {
      this.message("XML definition " + aTopLevelNode.getNodeName()
      + " found, but JE802Station expected!", 10);
    }

    if (aGui != null) {
      aGui.setupStation(this.theMac.getMacAddress(), aTopLevelNode.getAttribute("earthName"));
    }

  }

  public JE802_Mac getMac() {
    return theMac;
  }

  public double getXLocation(JETime time) {
    return this.mobility.getXLocation(time);
  }

  public double getYLocation(JETime time) {
    return this.mobility.getYLocation(time);
  }

  public double getZLocation(JETime time) {
    return this.mobility.getZLocation(time);
  }

  public double getXLocation() {
    return this.mobility.getXLocation(this.theUniqueEventScheduler.now());
  }

  public double getYLocation() {
    return this.mobility.getYLocation(this.theUniqueEventScheduler.now());
  }

  public double getZLocation() {
    return this.mobility.getZLocation(this.theUniqueEventScheduler.now());
  }

  public boolean isMobile() {
    return this.mobility.isMobile();
  }

  public List<JE802TrafficGen> getTrafficGenList() {
    return this.trafficGenerators;
  }

  public JE802StatEval getStatEval() {
    return statEval;
  }

  public JE802Sme getSme() {
    return this.theSme;
  }

  public JE802Phy getPhy() {
    return this.thePhy;
  }

  public JE802Mobility getMobility() {
    return mobility;
  }

  public long getLostPackets() {
    return tcp.getLostPackets();
  }

  public long getTransmittedPackets() {
    return tcp.getTransmittedPackets();
  }

  public void displayLossrate() {
    tcp.retransmissionRate();
  }

  @Override
  public String toString() {
    return Integer.toString(theMac.getMacAddress());
  }

  /**
   * Looks up a child element the scenario is required to have, failing with a
   * message that names both the station and the missing element.
   *
   * <p>Replaces five hand-written lookup-and-null-check blocks whose error
   * messages had drifted to wildly different quality - one explained what was
   * missing and why it was needed, another said only "No JE80211Mac found.",
   * and a fourth had no check at all until a bare NullPointerException
   * prompted one. A student with a malformed scenario is exactly the person
   * least able to work out which of those means what.
   *
   * <p>Never returns null: {@link kernel.JEmula#error} throws.
   */
  private Node requiredChild(final Element parent, final String elementName) throws XPathExpressionException {
    Node child = (Node) xpath.evaluate(elementName, parent, XPathConstants.NODE);
    if (child == null) {
      this.error("scenario XML is missing a required <" + elementName + "> element inside <"
          + parent.getNodeName() + ">. Every station needs one; check your scenario file.");
    }
    return child;
  }
}
