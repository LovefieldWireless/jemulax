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
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import kernel.JETime;
import layer1_802Phy.JE802Mobility;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import station.JE802Station;
import util.Vector3d;

/**
 * Base for the KML layers that draw a line between every pair of stations
 * which actually exchanged traffic, styled by how much.
 *
 * <p>This is what turns a scatter of station icons into a visible topology:
 * who talked to whom, over which hops, and how heavily. In multi-hop routing
 * scenarios it is the quickest way to see the path AODV settled on, and to
 * spot a route flapping between two next hops as conditions change.
 *
 * <p>Abstract because the same link geometry is rendered for more than one
 * quantity; subclasses supply what the line's styling should represent.
 */
public abstract class JE802KmlGeneratorTrafficLinks extends JE802KmlGenerator {

	protected List<JE802LinkRecord> links = new ArrayList<>();

	protected final double linkDistance_m = 0.1;

	public JE802KmlGeneratorTrafficLinks(Document doc, List<JE802Station> stations) {
		super(doc, stations);
	}

	/**
	 * Builds one traffic link between two stations, visible for a time span.
	 *
	 * @param color     line colour for this link
	 * @param startTime when the link becomes visible
	 * @param endTime   when it stops being visible
	 * @param index     this link's position among the links drawn together,
	 *                  used to fan parallel links apart so they stay distinct
	 * @param numLinks  how many links are fanned apart alongside it
	 * @param station1  origin
	 * @param station2  destination
	 * @return KML element of the link with its colouring and timeSpan
	 */
	protected Element createLink(Color color, JETime startTime, JETime endTime, int index, int numLinks, JE802Station station1,
			JE802Station station2) {
		Element style = createLineStyle(color);
		JE802Mobility mob1 = station1.getMobility();
		JE802Mobility mob2 = station2.getMobility();
		Vector3d src = new Vector3d(mob1.getXLocation(startTime), mob1.getYLocation(startTime), mob1.getZLocation(startTime));
		Vector3d dst = new Vector3d(mob2.getXLocation(startTime), mob2.getYLocation(startTime), mob2.getZLocation(startTime));

		if (station1.isMobile()) {
			src.setAlt(src.getAlt() + theStationSize_m);
		} else {
			src.setAlt(src.getAlt() + theAccessPointAntennaSize_m);
		}

		if (station2.isMobile()) {
			dst.setAlt(dst.getAlt() + theStationSize_m);
		} else {
			dst.setAlt(dst.getAlt() + theAccessPointAntennaSize_m);
		}

		Element line = createLine(src, dst);
		Element timeSpan = createTimeSpan(startTime, endTime);
		Element placemark = theKmlFile.createElement("Placemark");
		placemark.appendChild(line);
		placemark.appendChild(timeSpan);
		placemark.appendChild(style);
		return placemark;
	}

	/**
	 * creates a line between station 1 and station2
	 * 
	 * @param src origin position
	 * @param dst destination position
	 * @return KML element which represents a line (Placemark) between the two
	 *         positions
	 */
	protected Element createLine(Vector3d src, Vector3d dst) {

		// End points of line
		Element coordinates = theKmlFile.createElement("coordinates");

		double[] srcVec = { src.getLat(), src.getLon(), src.getAlt() };
		double[] dstVec = { dst.getLat(), dst.getLon(), dst.getAlt() };

		StringBuilder coordinateStr = new StringBuilder();

		// fix for jumping line in animation, theStations should not have same
		// latitude
		if (srcVec[0] == dstVec[0]) {
			srcVec[0] += 10E-14;
		}

		// fix for jumping line in animation, theStations should not have same
		// longitude
		if (srcVec[1] == dstVec[1]) {
			srcVec[1] += 10E-14;
		}

		coordinateStr.append(srcVec[1] + "," + srcVec[0] + "," + srcVec[2] + " ");
		coordinateStr.append(dstVec[1] + "," + dstVec[0] + "," + dstVec[2] + " ");

		coordinates.appendChild(theKmlFile.createTextNode(coordinateStr.toString()));
		Element altitudeMode = theKmlFile.createElement("altitudeMode");
		altitudeMode.appendChild(theKmlFile.createTextNode("relativeToGround"));
		Element line = theKmlFile.createElement("LineString");
		line.appendChild(coordinates);
		line.appendChild(altitudeMode);
		return line;
	}

	/**
	 * creates a Style element for a lineString.
	 * 
	 * @param gradient
	 *            specifies color value. 0.0 is green 1.0 is red, 0.5 is yellow
	 * @return KML Style element for a line
	 */
	protected Element createLineStyle(Color gradient) {
		// Color of line
		Element style = theKmlFile.createElement("Style");
		Element lineStyle = theKmlFile.createElement("LineStyle");
		style.appendChild(lineStyle);
		Element color = createColorElement(gradient);
		lineStyle.appendChild(color);
		Element with = theKmlFile.createElement("width");
		with.appendChild(theKmlFile.createTextNode("3"));
		lineStyle.appendChild(with);
		return style;
	}

	protected Element createColorElement(Color color) {
		StringBuilder colorABGR = new StringBuilder();
		int alpha = color.getAlpha();
		if (alpha < 10) {
			colorABGR.append("0");
		}
		colorABGR.append(Integer.toHexString(alpha));
		int blue = color.getBlue();
		if (blue < 10) {
			colorABGR.append("0");
		}
		colorABGR.append(Integer.toHexString(blue));
		int green = color.getGreen();
		if (green < 10) {
			colorABGR.append("0");
		}
		colorABGR.append(Integer.toHexString(green));
		int red = color.getRed();
		if (red < 10) {
			colorABGR.append("0");
		}
		colorABGR.append(Integer.toHexString(red));
		Element colorElem = theKmlFile.createElement("color");
		colorElem.appendChild(theKmlFile.createTextNode(colorABGR.toString()));
		return colorElem;
	}

	protected Color computeColorBlueRed(double gradient) {
		double b = 0.0;
		double r = 0.0;
		double g = 0.0;

		if (gradient < 1) {
			if (gradient < 0.1) {
				r = 255.0;
			} else {
				g = 128.0;
				b = 255.0;
			}
		} else if (Double.isNaN(gradient)) {
			r = 255;
		} else {
			b = 255;
			g = 128;
		}
		return new Color((int) r, (int) g, (int) b, 255);
	}

	protected Color computeColorGreenRed(double gradient) {
		double r = 0.0;
		double g = 0.0;
		double b = 0.0;
		if (gradient < 1) {
			if (gradient < 0.5) {
				g = 255.0;
				r = gradient * 255.0 * 2.0;
			} else {
				r = 255.0;
				g = 255.0 - (gradient - 0.5) * 2.0 * 255.0;
			}

		} else if (Double.isNaN(gradient)) {
			b = 255;
		} else {
			g = 255;
		}
		return new Color((int) r, (int) g, (int) b, 255);
	}

	// returns a map which is keyed by hopSource /hop destination and
	/** True if both records describe the same hop, in the same direction. */
	private static boolean sameHop(final JE802RouteHopRecord a, final JE802RouteHopRecord b) {
		return a.getHopSource() == b.getHopSource() && a.getHopDestination() == b.getHopDestination();
	}

	/**
	 * True if both records describe the same physical hop, in either
	 * direction - traffic from A to B shares the wire with traffic from B
	 * to A, so both have to be counted when working out how many ribbons a
	 * link needs room for.
	 */
	private static boolean sameHopEitherDirection(final JE802RouteHopRecord a,
			final JE802RouteHopRecord b) {
		return sameHop(a, b)
				|| (a.getHopDestination() == b.getHopSource()
						&& a.getHopSource() == b.getHopDestination());
	}

	/**
	 * Whether two link records are active at the same time.
	 *
	 * <p>Two closed intervals overlap exactly when each starts no later than
	 * the other ends. That single condition covers all four arrangements -
	 * {@code b} starting inside {@code a}, ending inside {@code a}, contained
	 * by {@code a}, and containing {@code a}.
	 *
	 * <p>This used to be written as three explicit cases, and the fourth -
	 * {@code b} entirely CONTAINING {@code a} - fell through all of them and
	 * answered <em>false</em>, so two links that plainly overlapped were
	 * counted as not overlapping. By enumeration, {@code a = [10,20]} against
	 * {@code b = [5,30]} returned false.
	 *
	 * <p>The effect was on the picture rather than the simulation:
	 * {@code computeDuplicateLinks} uses this to count how many concurrent
	 * ribbons share a hop and to index them so they can be drawn side by
	 * side. Whenever a longer link spanned a shorter one the count came up
	 * short, so ribbons were drawn at the wrong thickness and could be laid
	 * on top of each other rather than beside each other in Google Earth -
	 * which misrepresents how much traffic is sharing a link, the one thing
	 * the visualisation exists to show.
	 *
	 * <p>The {@code assert (index == counter - 1)} below would have caught
	 * this, but Java assertions are disabled unless the JVM is started with
	 * {@code -ea}, so it never fired.
	 */
	static boolean overlapInTime(final JE802RouteHopRecord a, final JE802RouteHopRecord b) {
		double aStart = a.getStartTime().getTimeMs();
		double aStop = a.getStopTime().getTimeMs();
		double bStart = b.getStartTime().getTimeMs();
		double bStop = b.getStopTime().getTimeMs();
		return aStart <= bStop && bStart <= aStop;
	}

	protected Map<Integer, Map<Integer, List<JE802RouteHopRecord>>> computeDuplicateLinks(List<JE802RouteHopRecord> linkRecords) {
		// comparator to sort links according to start time
		Comparator<JE802RouteHopRecord> comp = new Comparator<JE802RouteHopRecord>() {

			@Override
			public int compare(JE802RouteHopRecord o1, JE802RouteHopRecord o2) {
				return o1.getStartTime().compareTo(o2.getStartTime());
			}
		};
		Collections.sort(linkRecords, comp);
		Map<Integer, Map<Integer, List<JE802RouteHopRecord>>> hopLinkMap = new HashMap<>();
		for (JE802RouteHopRecord r1 : linkRecords) {
			// init to 1, because 1 link is certainly going over that hop, this
			// is our own link
			int counter = 1;
			for (JE802RouteHopRecord r2 : linkRecords) {
				if (r2 != r1 && sameHopEitherDirection(r1, r2) && overlapInTime(r1, r2)) {
					counter++;
				}
			}

			// set number of neighbors and index of the neighbors
			int index = 0;
			for (JE802RouteHopRecord r2 : linkRecords) {
				if (r2 != r1 && sameHop(r1, r2) && overlapInTime(r1, r2)) {
					index++;
					r2.setNeighborCount(counter);
					r2.setIndexInNeighbors(index);
				}
			}
			assert (index == counter - 1);
			Map<Integer, List<JE802RouteHopRecord>> destinationMap = hopLinkMap.get(r1.getHopSource());
			if (destinationMap == null) {
				destinationMap = new HashMap<>();
				hopLinkMap.put(r1.getHopSource(), destinationMap);
			}
			List<JE802RouteHopRecord> linksOverTime = destinationMap.get(r1.getHopDestination());
			if (linksOverTime == null) {
				linksOverTime = new ArrayList<>();
				destinationMap.put(r1.getHopDestination(), linksOverTime);
			}
			linksOverTime.add(r1);
		}
		return hopLinkMap;
	}

	/**
	 * One traffic link over one hop for one span of time.
	 *
	 * <p>{@code static} because it holds no reference to the generator that
	 * creates it - which also lets {@link #overlapInTime} be exercised
	 * directly by a test instead of only through a whole KML generation.
	 */
	protected static class JE802RouteHopRecord {

		private int hopSource;

		private int hopDestination;

		private JETime startTime;

		private JETime stopTime;

		private Color color;

		private int routeSource;

		private int routeDestination;

		// number of links going over same edge at same time
		private int neighborCount;

		// all links going over the same link are ordered by an increasing
		// number
		private int indexInNeighbors;

		public JE802RouteHopRecord(int hopSource, int hopDestination, JETime startTime, JETime stopTime, Color color,
				int routeSource, int routeDestination) {
			this.hopSource = hopSource;
			this.hopDestination = hopDestination;
			this.startTime = startTime;
			this.stopTime = stopTime;
			this.color = color;
			this.routeSource = routeSource;
			this.routeDestination = routeDestination;
		}

		public Color getColor() {
			return color;
		}

		public void setIndexInNeighbors(int indexInNeighbors) {
			this.indexInNeighbors = indexInNeighbors;
		}

		public void setNeighborCount(int neighborCount) {
			this.neighborCount = neighborCount;
		}

		public int getIndexInNeighbors() {
			return indexInNeighbors;
		}

		public int getNeighborCount() {
			return neighborCount;
		}

		public int getHopDestination() {
			return hopDestination;
		}

		public int getHopSource() {
			return hopSource;
		}

		public JETime getStartTime() {
			return startTime;
		}

		public JETime getStopTime() {
			return stopTime;
		}

		public int getRouteSource() {
			return routeSource;
		}

		public int getRouteDestination() {
			return routeDestination;
		}
	}

	protected class JE802LinkRecord {

		private int sourceAddress;
		private int destinationAddress;
		private ArrayList<Double> data;
		private int startIndex;
		private int stopIndex;

		public JE802LinkRecord(int SA, int DA, int startIndex, int stopIndex, ArrayList<Double> data) {
			this.sourceAddress = SA;
			this.destinationAddress = DA;
			this.data = data;
			this.startIndex = startIndex;
			this.stopIndex = stopIndex;
		}

		public ArrayList<Double> getData() {
			return data;
		}

		public int getDestinationAddress() {
			return destinationAddress;
		}

		public int getSourceAddress() {
			return sourceAddress;
		}

		public int getStartIndex() {
			return startIndex;
		}

		public int getStopIndex() {
			return stopIndex;
		}
	}
}
