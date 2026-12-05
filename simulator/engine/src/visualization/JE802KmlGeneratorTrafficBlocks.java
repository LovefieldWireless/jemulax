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

import java.util.ArrayList;
import java.util.List;

import kernel.JETime;
import layer2_80211Mac.JE802HopInfo;
import layer5_application.JE802TrafficGen;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import station.JE802Station;
import statistics.JEStatEvalThrp;

/**
 * KML layer drawing a vertical bar above each station whose height tracks
 * the traffic it has carried.
 *
 * <p>Extends the station layer because the bar is anchored to the station
 * model's position and has to move with it in mobile scenarios. Time-sliced
 * via {@code <TimeSpan>} so the bars grow as the Google Earth timeline is
 * scrubbed, which is what turns a static topology picture into a view of how
 * load built up over the run.
 */
public class JE802KmlGeneratorTrafficBlocks extends JE802KmlGeneratorStation {

	private final double blockHeight = 0.51;

	private final String redBlock = "redBlock.dae";

	private final String greyBlock = "greyBlock.dae";

	private final double factor;

	private final List<JE802StationRecord> throughputs = new ArrayList<>();

	public JE802KmlGeneratorTrafficBlocks(final Document doc,
			final List<JE802Station> stations,
			final double blocksize) {
		super(doc, stations, false);
		// split up the throughput of a route in separate links
		this.factor = 1 / blocksize;
		for (JE802Station station : stations) {
			List<JE802TrafficGen> gens = station.getTrafficGenList();
			int source = station.getMac().getMacAddress();
			for (JE802TrafficGen gen : gens) {
				if (gen != null && gen.isEvaluatingThrp()
						&& gen.isEvaluatingOffer() && gen.is_active()
                        && gen.getThrpResults() != null && gen.getOffer() != null) {
					ArrayList<JE802HopInfo> hops = gen.getHopAddresses();
					// start and stop index of evaluation of this traffic gen
					int start = gen.getEvaluationStartTimeStep();
					int stop = gen.getEvaluationStopTimeStep();
					int lastHopIndex = hops.size() - 1;
					int destination = hops.get(lastHopIndex).getAddress();
					ArrayList<Double> offerData = new ArrayList<>();
					ArrayList<Double> thrpData = new ArrayList<>();
					for (int j = start; j < stop; j++) {
						List<JEStatEvalThrp> thrps = gen.getThrpResults();
						if (thrps != null && !thrps.isEmpty()) {
							int numPackets = (Integer) gen.getThrpResults()
									.get(lastHopIndex).getEvalList3()
									.get(j - start);
							double avgPacketSize = (Double) gen
									.getThrpResults().get(lastHopIndex)
									.getEvalList5().get(j - start);
							double aFactor = 1000.0 / gen.getStatEval()
									.getEvaluationInterval().getTimeMs(); // samples
																			// per
																			// second
							double thrp = numPackets * avgPacketSize * aFactor
									/ 125000.0; // bytes
												// to
												// Mb/s
							thrpData.add(thrp);
							numPackets = (Integer) gen.getOffer()
									.getEvalList3().get(j - start);
							avgPacketSize = (Double) gen.getOffer()
									.getEvalList5().get(j - start);
							aFactor = 1000.0 / gen.getStatEval()
									.getEvaluationInterval().getTimeMs(); // samples
																			// per
																			// second
							double offer = numPackets * avgPacketSize * aFactor
									/ 125000.0; // bytes
												// to
												// Mb/s
							offerData.add(offer);
						}
					}
					JE802StationRecord offer = new JE802StationRecord(source,
							start, stop, offerData);
					JE802StationRecord thrp = new JE802StationRecord(source,
							start, stop, thrpData);
					this.stationData.add(offer);
					this.throughputs.add(thrp);
					source = destination;
				}
			}
		}
	}

	/**
	 * One block in a station's offered-load stack: a small cube floating above
	 * the station, coloured by whether that share of the offered traffic
	 * actually got through.
	 *
	 * <p>The stack is read bottom-up. The lowest {@code blockCount -
	 * deliveredBlocks} cubes are red (offered but not delivered) and the rest
	 * grey, so the height of the red section is the loss at a glance.
	 *
	 * <p>Blocks are drawn smaller for mobile stations than for access points,
	 * and the stack starts above whichever of the two model sizes this station
	 * uses, so the cubes sit on top of the station rather than inside it.
	 *
	 * @param blockIndex       position in the stack, from 0 at the bottom
	 * @param blockCount       total blocks offered in this interval
	 * @param deliveredBlocks  how many of them arrived
	 */
	private Element createOfferBlock(final JE802Station station, final double[] position,
			final JETime currentTime, final JETime interval, final int blockIndex,
			final int blockCount, final int deliveredBlocks) {
		boolean isMobile = station.isMobile();
		Double scaleFactor = isMobile ? 0.4 : 1.1;

		Double height = Double.valueOf(position[2]) + 0.2 + blockIndex
				* (this.blockHeight * scaleFactor + 0.5 * this.blockHeight * scaleFactor);
		if (isMobile) {
			height += JE802KmlGenerator.theStationSize_m;
		} else {
			height += JE802KmlGenerator.theAccessPointAntennaSize_m;
		}

		Double headingRotation = 0.0;
		String path = "kml/" + (blockIndex + 1 <= blockCount - deliveredBlocks
				? this.redBlock : this.greyBlock);

		Element model = createModel(
				createAltitudeMode(),
				createLocation(position[1], position[0], height),
				createScale(scaleFactor.toString(), scaleFactor.toString(), scaleFactor.toString()),
				createOrientation(headingRotation.toString(), "0", "0"),
				createModelLink(path));

		// placemark wrapping the model tag
		Element placemark = this.theKmlFile.createElement("Placemark");
		Element name = this.theKmlFile.createElement("name");
		name.appendChild(this.theKmlFile.createTextNode("Station "
				+ station.getMac().getMacAddress()));
		Element timeSpan = createTimeSpan(currentTime, currentTime.plus(interval));

		placemark.appendChild(name);
		placemark.appendChild(timeSpan);
		placemark.appendChild(model);
		return placemark;
	}

	private List<Element> createOfferBlocks() {
		ArrayList<Element> allBlocks = new ArrayList<>();
		for (JE802Station station : this.theStations) {
			ArrayList<Element> stationBlocks = new ArrayList<>();
			if (!station.getTrafficGenList().isEmpty()
					&& station.getTrafficGenList().get(0).getDA() != 0) {
				for (int k = 0; k < this.stationData.size(); k++) {
					JE802StationRecord offerRecord = this.stationData.get(k);
					JE802StationRecord thrpRecord = this.throughputs.get(k);
					if (station.getMac().getMacAddress() == offerRecord
							.getSourceAddress()) {
						int start = offerRecord.getStartIndex();
						JETime interval = station.getStatEval()
								.getEvaluationInterval();
						JETime currentTime = station.getStatEval()
								.getEvaluationStarttime();

						for (int j = start; j < offerRecord.getStopIndex(); j++) {
							int blockCount = Double.valueOf(offerRecord.getData()
									.get(j - start) * this.factor).intValue();
							double[] position = convertXYZtoLatLonAlt(
									station.getXLocation(currentTime),
									station.getYLocation(currentTime),
									station.getZLocation(currentTime));
							int deliveredBlocks = Double.valueOf(thrpRecord.getData().get(j - start)
									* this.factor).intValue();
							for (int i = 0; i < blockCount; i++) {
								stationBlocks.add(createOfferBlock(station, position, currentTime,
										interval, i, blockCount, deliveredBlocks));
							}
							currentTime = currentTime.plus(interval);
						}
					}
				}
			}
			if (!stationBlocks.isEmpty()) {
				Element stationFolder = createFolder(stationBlocks, "Station " + station.getMac().getMacAddress(), true,true);
				allBlocks.add(stationFolder);
			}
		}
		return allBlocks;
	}

	@Override
	public Element createDOM() {
		List<Element> models = createOfferBlocks();
		return createFolder(models, "Traffic (" + 1 / this.factor + " Mbps per block)", true,true);
	}

}
