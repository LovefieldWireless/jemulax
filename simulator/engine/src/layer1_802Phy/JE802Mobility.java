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

package layer1_802Phy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import kernel.JETime;
import kernel.JEmula;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

import util.Vector3d;

/**
 * Where a station is, and how that changes over time.
 *
 * <p>A station is either stationary ({@code isMobile="false"}, the common
 * case - position comes straight from the {@code xLocation}/{@code yLocation}
 * /{@code zLocation} attributes) or follows a movement trace loaded from a
 * file. Traces are sampled at discrete points, so
 * {@code computeInterpolations} fills in intermediate positions at
 * {@code interpolationInterval_ms} granularity; the coarser that interval,
 * the more a mobile station "teleports" between path-loss updates.
 *
 * <p>Position feeds the medium: each update triggers a recomputation of the
 * attenuation between this station and every other one, which is why
 * mobility scenarios are markedly more expensive to simulate than static
 * ones. Coordinates are Cartesian metres via {@link util.Vector3d}, which
 * also handles the conversion to latitude/longitude used by the Google Earth
 * KML output.
 *
 * <p>{@code getLocation()} deliberately returns a fresh vector rather than
 * the internal one, so callers that adjust altitude for antenna height
 * (the medium does exactly this) cannot corrupt the station's real position.
 */
public class JE802Mobility extends JEmula {

	private final double earthRadius = 6367444.25;

	private double xLocation;

	private double yLocation;

	private double zLocation;

	private boolean mobile;

	private JETime interpolationInterval_ms;

	private List<JE802LocationInfo> locations;

    private JE802WaypointTrajectory waypointTrajectory;

	private JETime offsetTime_ms;

	public JE802Mobility(Node mobilityNode, double longitude, double latitude) {
		Element mobilityElem = (Element) mobilityNode;
		if (mobilityElem.getNodeName().equals("JE802Mobility")) {
			String xLocationStr = mobilityElem.getAttribute("xLocation");
			String yLocationStr = mobilityElem.getAttribute("yLocation");
			String zLocationStr = mobilityElem.getAttribute("zLocation");
			String isMobile = mobilityElem.getAttribute("isMobile");
			if (xLocationStr.isEmpty() || yLocationStr.isEmpty() || zLocationStr.isEmpty() || isMobile.isEmpty()) {
				this.message(
						"WARNING: Mobility does not contain all attributes. Usage <JE802Mobility xLocation=\"0\" yLocation=\"0\" zLocation=\"0\" isMobile=\"false\">");
			}
			this.xLocation = Double.valueOf(xLocationStr);
			this.yLocation = Double.valueOf(yLocationStr);
			this.zLocation = Double.valueOf(zLocationStr);
			double baseLong = longitude;
			double baseLat = latitude;
			double xDeg = meters2DegreesLongitude(xLocation, baseLat);
			double yDeg = meters2DegreesLatitude(yLocation);
			JE802LocationInfo info = new JE802LocationInfo(baseLat + yDeg, baseLong + xDeg, zLocation, new JETime(),
					0.0);
			polarToCartesian(info);
			locations = new ArrayList<>();
			this.locations.add(info);
			this.xLocation = info.getXLocation();
			this.yLocation = info.getYLocation();
			this.zLocation = info.getZLocation();
			this.mobile = Boolean.valueOf(isMobile);
            if (!mobile && mobilityElem.getElementsByTagName("Waypoint").getLength() > 0) {
                throw new IllegalArgumentException("Waypoints require isMobile=true");
            }

			String interpolationIntervalStr = mobilityElem.getAttribute("interpolationInterval_ms");
			if (!interpolationIntervalStr.isEmpty()) {
				this.interpolationInterval_ms = new JETime(Double.valueOf(interpolationIntervalStr));
			} else {
				warning("missing interpolationInterval_ms. Using default 3000ms.");
				this.interpolationInterval_ms = new JETime(3000.0);
			}

			if (this.mobile == true) {
				String traceFile = mobilityElem.getAttribute("traceFile");
                String traceFormat = mobilityElem.getAttribute("traceFormat");
                if (!traceFormat.isEmpty() && !traceFormat.equals("legacy") && !traceFormat.equals("geographic"))
                    throw new IllegalArgumentException("Unknown traceFormat: " + traceFormat);
                if (!traceFormat.isEmpty() && (traceFile.isEmpty() || mobilityElem.getElementsByTagName("Waypoint").getLength() > 0))
                    throw new IllegalArgumentException("traceFormat requires traceFile without inline Waypoints");
				if (mobilityElem.getElementsByTagName("Waypoint").getLength() > 0) {
                    if (!traceFile.isEmpty()) throw new IllegalArgumentException("Use Waypoints or traceFile, not both");
                    if (!Double.isFinite(interpolationInterval_ms.getTimeMs()) || interpolationInterval_ms.getTimeMs() <= 0) throw new IllegalArgumentException("interpolationInterval_ms must be positive");
                    waypointTrajectory = new JE802WaypointTrajectory(mobilityElem);
                    locations = waypointTrajectory.locations();
                    Vector3d initial = waypointTrajectory.at(0);
                    xLocation = initial.getX(); yLocation = initial.getY(); zLocation = initial.getZ();
                } else if (!traceFile.isEmpty()) {

					String traceStartOffset = mobilityElem.getAttribute("offsetTime_ms");
					if (!traceStartOffset.isEmpty()) {
						this.offsetTime_ms = new JETime(Double.valueOf(traceStartOffset));
					} else {
						this.offsetTime_ms = new JETime(0.0);
					}
                    if (traceFormat.equals("geographic")) {
                        if (!Double.isFinite(interpolationInterval_ms.getTimeMs()) || interpolationInterval_ms.getTimeMs() <= 0)
                            throw new IllegalArgumentException("interpolationInterval_ms must be positive");
                        waypointTrajectory = JE802WaypointTrajectory.fromTrace(traceFile, this.offsetTime_ms.getTimeMs());
                        locations = waypointTrajectory.locations();
                        Vector3d initial = waypointTrajectory.at(0);
                        xLocation = initial.getX(); yLocation = initial.getY(); zLocation = initial.getZ();
                    } else {
                    JE802TraceParser parser = new JE802MobilitySimTraceParser(traceFile, this.offsetTime_ms);
					// sorted by time

					locations = parser.parseFile();
					locations = computeInterpolations(locations);
                    }

				} else {
					this.interpolationInterval_ms = new JETime(1000.0);
				}
			}
		} else {
			this.error("Expected JE802Mobility node, found " + mobilityElem.getNodeName() + " instead");
		}
	}

    /** Regular update interval is a maximum; retain denser geographic source samples. */
    public JETime getNextUpdateTime(JETime now) {
        JETime next=now.plus(interpolationInterval_ms);
        if(waypointTrajectory!=null) {
            int low=0,high=locations.size();
            while(low<high) {
                int mid=(low+high)/2;
                if(locations.get(mid).getTime().getTime()<=now.getTime()) low=mid+1;
                else high=mid;
            }
            if(low<locations.size() && locations.get(low).getTime().getTime()<next.getTime()) next=locations.get(low).getTime();
        }
        return new JETime(next);
    }

	public JETime getTraceStartTime() {
		if (mobile && !locations.isEmpty()) {
			if (locations.get(0).getTime().getTimeMs() < 0) {
				return new JETime(0.0);
			} else {
				return locations.get(0).getTime();
			}

		} else {
			return new JETime();
		}
	}

	public JETime getTraceEndTime() {
		if (mobile && !locations.isEmpty()) {
			return locations.get(locations.size() - 1).getTime();
		} else {
			return new JETime(Double.MAX_VALUE);
		}
	}

	public double getXLocation(JETime atTime) {
        if (waypointTrajectory != null) return waypointTrajectory.at(atTime.getTimeMs()).getX();

		if (!mobile || locations.isEmpty()) {
			return xLocation;
		}
		int index = (int) (atTime.getTimeMs() / interpolationInterval_ms.getTimeMs());
		if (index < 0) {
			return locations.get(0).getXLocation();
		} else if (index >= locations.size()) {
			return locations.get(locations.size() - 1).getXLocation();
		} else {
			return locations.get(index).getXLocation();
		}
	}

	public double getYLocation(JETime atTime) {
        if (waypointTrajectory != null) return waypointTrajectory.at(atTime.getTimeMs()).getY();

		if (!mobile || locations.isEmpty()) {
			return yLocation;
		}
		int index = (int) (atTime.getTimeMs() / interpolationInterval_ms.getTimeMs());
		if (index < 0) {
			return locations.get(0).getYLocation();
		} else if (index >= locations.size()) {
			return locations.get(locations.size() - 1).getYLocation();
		} else {
			return locations.get(index).getYLocation();
		}
	}

	public double getZLocation(JETime atTime) {
        if (waypointTrajectory != null) return waypointTrajectory.at(atTime.getTimeMs()).getZ();
		if (!mobile || locations.isEmpty()) {
			return zLocation;
		}
		int index = (int) (atTime.getTimeMs() / interpolationInterval_ms.getTimeMs());
		if (index < 0) {
			return locations.get(0).getZLocation();
		} else if (index >= locations.size()) {
			return locations.get(locations.size() - 1).getZLocation();
		} else {
			return locations.get(index).getZLocation();
		}
	}

	public double getTraceHeading(JETime atTime) {
		if (!mobile) {
			return 0.0;
		}
		Vector3d currentPosition = new Vector3d(getXLocation(atTime), getYLocation(atTime), getZLocation(atTime));
		Vector3d nextPosition = new Vector3d(getXLocation(atTime.plus(interpolationInterval_ms)),
				getYLocation(atTime.plus(interpolationInterval_ms)),
				getZLocation(atTime.plus(interpolationInterval_ms)));
		double headingRotation = nextPosition.sub(currentPosition).normalize().getLon();
		if (headingRotation < 0) {
			headingRotation = 360 + headingRotation;
		}
		return headingRotation;
	}

	public double getTraceHeading() {
		return getTraceHeading(this.theUniqueEventScheduler.now());
	}

	public double getXLocation() {
		return xLocation;
	}

	public double getYLocation() {
		return yLocation;
	}

	public double getZLocation() {
		return zLocation;
	}

	public Vector3d getLocation() {
		return new Vector3d(this.xLocation, this.yLocation, this.zLocation);
	}

    /** Move to the position at this time on a geographic trace or inline Waypoints. Other stations stay where they are. */
    public void followTrackTo(JETime time) {
        if (waypointTrajectory == null) return;
        Vector3d position = waypointTrajectory.at(time.getTimeMs());
        xLocation = position.getX(); yLocation = position.getY(); zLocation = position.getZ();
    }

	public boolean isMobile() {
		return mobile;
	}

	public List<JE802LocationInfo> getLocations() {
		return this.locations;
	}

	public void setXLocation(double xLocation) {
		this.xLocation = xLocation;
	}

	public void setYLocation(double yLocation) {
		this.yLocation = yLocation;
	}

	public void setZLocation(double zLocation) {
		this.zLocation = zLocation;
	}

	public JETime getInterpolationInterval_ms() {
		return interpolationInterval_ms;
	}

	@Override
	public String toString() {
		return "X: " + xLocation + " Y: " + yLocation + " Z:" + zLocation;
	}

	private double meters2DegreesLongitude(final double meters, final double lat) {
		return 360.0 / (2 * this.earthRadius * Math.PI * Math.cos(Math.toRadians(lat))) * meters;
	}

	/**
	 * 
	 * @param meters distance in meters from origin
	 * @return degrees from origin
	 */
	private double meters2DegreesLatitude(final double meters) {
		return 360.0 / (2 * this.earthRadius * Math.PI) * meters;
	}

	protected List<JE802LocationInfo> computeInterpolations(List<JE802LocationInfo> infos) {
		convertToCartesian(infos);
		List<JE802LocationInfo> interpolations = new ArrayList<>();
		if (infos.size() > 1) {
			JE802LocationInfo firstInfo = infos.get(0);
			JE802LocationInfo lastInfo = infos.get(infos.size() - 1);
			double startTime = firstInfo.getTime().getTimeMs();
			double deltaTime = (lastInfo.getTime().getTimeMs() - startTime);
			double interPolationInterval = interpolationInterval_ms.getTimeMs();
			int interpolationPoints = (int) (deltaTime / interPolationInterval);

			for (int i = 0; i <= interpolationPoints; i++) {
				JE802LocationInfo infoAtPoint = computePointAtTime(startTime + i * interPolationInterval, infos);
				interpolations.add(infoAtPoint);
			}
		}
		return interpolations;
	}

	protected JE802LocationInfo computePointAtTime(double time, List<JE802LocationInfo> infos) {

		double currentTime = infos.get(0).getTime().getTimeMs();
		// if time is before trace time, return location of first point of trace
		if (time <= currentTime) {
			return infos.get(0);
		}
		// seek for the the element that has smaller time than time, for this
		// create dummy element as search key.
		JE802LocationInfo toSearch = new JE802LocationInfo(0, 0, 0, new JETime(time), 0);
		int index = Collections.binarySearch(infos, toSearch);
		if (index < 0) {
			index = Math.abs(index) - 2;
		}
		JE802LocationInfo locT1 = infos.get(index);
		// if time is later than the time of the last point in the trace, return
		// last position of the trace
		if (index + 1 >= infos.size()) {
			return infos.get(infos.size() - 1);
		} else {
			JE802LocationInfo locT2 = infos.get(index + 1);
			JE802LocationInfo pointAtTime = interpolate(locT1, time, locT2);
			return pointAtTime;
		}
	}

	protected JE802LocationInfo interpolate(JE802LocationInfo locT1, double time, JE802LocationInfo locT2) {

		double t1 = locT1.getTime().getTimeMs();
		double t2 = locT2.getTime().getTimeMs();
		if (t1 < time && time < t2) {
			double deltaLocTime = t2 - t1;
			double deltaTime = time - t1;
			double factor = deltaTime / deltaLocTime;
			double x1 = locT1.getXLocation();
			double y1 = locT1.getYLocation();
			double z1 = locT1.getZLocation();
			double x2 = locT2.getXLocation();
			double y2 = locT2.getYLocation();
			double z2 = locT2.getZLocation();
			double dx = x2 - x1;
			double dy = y2 - y1;
			double dz = z2 - z1;
			double xAtTime = x1 + factor * dx;
			double yAtTime = y1 + factor * dy;
			double zAtTime = z1 + factor * dz;
			return new JE802LocationInfo(xAtTime, yAtTime, zAtTime, new JETime(time),
					(locT1.getAccuracy() + locT2.getAccuracy()) / 2);
		} else if (time <= t1) {
			return locT1;
		} else {
			return locT2;
		}
	}

	protected void convertToCartesian(List<JE802LocationInfo> toConvert) {
		for (JE802LocationInfo info : toConvert) {
			polarToCartesian(info);
		}
	}

	protected void polarToCartesian(JE802LocationInfo info) {
		double radius = earthRadius + info.getZLocation();
		double theta = Math.toRadians(90 - info.getXLocation());
		double phi = Math.toRadians(info.getYLocation());
		double x = radius * Math.sin(theta) * Math.cos(phi);
		double y = radius * Math.sin(theta) * Math.sin(phi);
		double z = radius * Math.cos(theta);
		info.setxLocation(x); // TODO Stefan: thats terrible. Why is it set here. Should be explicit instead
								// of hidden in the method.
		info.setyLocation(y);
		info.setzLocation(z);
	}
}