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

package visualization;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;

import kernel.JETime;

import layer2_80211Mac.JE802HopInfo;
import layer5_application.JE802TrafficGen;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import station.JE802Station;

/**
 * The traffic-link layer: ribbons between communicating stations, sized by
 * how much traffic each carried.
 *
 * <p>What it shows that a throughput plot cannot is *where* the traffic
 * went. A run can meet its aggregate target while one link does all the work
 * and another sits idle, and that is immediately obvious here and invisible
 * in a single number.
 *
 * <p>Ribbon thickness is normalised against the busiest link in the run, so
 * the picture is relative - a thin ribbon means "less than the others here",
 * not "slow in absolute terms".
 */
public class JE802LinksKml extends JE802KmlGeneratorTrafficLinks {

  private final double theMaxThrp;

  public JE802LinksKml(Document doc, List<JE802Station> stations, double maxTP) {
    super(doc, stations);
    this.theMaxThrp = maxTP;
    // split up the throughput of a route in separate links
    for (JE802Station station : stations) {
      List<JE802TrafficGen> gens = station.getTrafficGenList();
      for (JE802TrafficGen gen : gens) {
        if (gen != null && gen.isEvaluatingThrp() && gen.is_active()
            && gen.getThrpResults() != null && !gen.getThrpResults().isEmpty()) {
          int source = station.getMac().getMacAddress();
          ArrayList<JE802HopInfo> hops = gen.getHopAddresses();
          // start and stop index of evaluation of this traffic gen
          int start = gen.getEvaluationStartTimeStep();
          int stop = gen.getEvaluationStopTimeStep();
          for (int i = 0; i < hops.size(); i++) {
            int destination = hops.get(i).getAddress();
            ArrayList<Double> data = new ArrayList<>();
            for (int j = start; j < stop; j++) {
              int numPackets = (Integer) gen.getThrpResults()
                  .get(i).getEvalList3().get(j - start);
              double avgPacketSize = (Double) gen
                  .getThrpResults().get(i).getEvalList5()
                  .get(j - start);
              double factor = 1000.0 / gen.getStatEval()
                  .getEvaluationInterval().getTimeMs(); // samples
              // per
              // second
              double rateMb = (numPackets * avgPacketSize * factor) / 125000.0; // bytes
              // to
              // Mb/s
              data.add(rateMb);
            }

            JE802LinkRecord link = new JE802LinkRecord(source,
                destination, start, stop, data);
            links.add(link);
            source = destination;
          }
        }
      }
    }
  }

  /**
   * Creates all links of theStations colored according to their throughput
   * 
   * @return List of KML elements representing the links between all theStations
   */
  private List<Element> createThrpLinks() {
    ArrayList<Element> linkFolders = new ArrayList<>();
    for (JE802Station station1 : theStations) {
      for (JE802Station station2 : theStations) {
        if (!station1.equals(station2)) {
          // aggregate traffic of several routes over same link
          double aggregatedThrp[] = new double[station1.getStatEval().getSampleCount()];
          boolean hasLink = false;
          for (JE802LinkRecord link : links) {
            if (link.getSourceAddress() == station1.getMac().getMacAddress()
                && link.getDestinationAddress() == station2.getMac().getMacAddress()
                || link.getDestinationAddress() == station1.getMac().getMacAddress()
                && link.getSourceAddress() == station2.getMac().getMacAddress()) {
              hasLink = true;
              ArrayList<Double> linkData = link.getData();
              for (int i = link.getStartIndex(); i < link.getStopIndex(); i++) {
                aggregatedThrp[i] += linkData.get(i - link.getStartIndex());
              }
            }
          }
          ArrayList<Element> linkFolder = new ArrayList<>();
          if (hasLink) {
            JETime interval = station1.getStatEval().getEvaluationInterval();
            JETime currentTime = station1.getStatEval().getEvaluationStarttime();
            for (int i = 0; i < aggregatedThrp.length; i++) {
              double thrp = aggregatedThrp[i];
              double gradient = thrp / theMaxThrp;
              Color color = computeColorBlueRed(gradient);
              if (thrp > 0.1 * theMaxThrp) {
                Element link = createLink(color, currentTime, currentTime.plus(interval), 0, 1,
                    station1, station2);
                linkFolder.add(link);
              }
              currentTime = currentTime.plus(interval);
            }
            Element folder = createFolder(linkFolder, station1.getMac().getMacAddress() + " to " + station2.getMac().getMacAddress(), true, true);
            linkFolders.add(folder);
          }
        }
      }
    }
    return linkFolders;
  }

  @Override
  public Element createDOM() {
    String folderName = "Links";
    List<Element> linkElements = createThrpLinks();
    Element linkFolder = createFolder(linkElements, folderName, true,true);
    return linkFolder;
  }
}
