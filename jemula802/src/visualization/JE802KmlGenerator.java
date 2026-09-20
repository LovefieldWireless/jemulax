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
import kernel.JEmula;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import station.JE802Station;

/**
 * Base class for the KML layers that make up the Google Earth animation of a
 * run.
 *
 * <p>Each concrete subclass is one independent visual layer - station models,
 * antenna cones, traffic links, traffic volume blocks, a heat map, a
 * background overlay - and each contributes a {@code <Folder>} to the final
 * document via {@link #createDOM()}. They are deliberately <em>not</em> a
 * duplication cluster despite the shared name prefix: an earlier inventory
 * assumed they were and the assumption was checked and withdrawn.
 *
 * <p>What genuinely was duplicated is the low-level KML DOM boilerplate -
 * building {@code <Model>}, {@code <Location>}, {@code <Scale>},
 * {@code <Orientation>}, {@code <TimeSpan>} and friends - which is why those
 * live here as shared {@code protected} helpers rather than being rewritten
 * per layer.
 *
 * <p>Time is expressed as {@code <TimeSpan>} elements so Google Earth's
 * timeline slider can scrub through the simulation; positions come from
 * {@link util.Vector3d}'s geographic conversion. Viewing the output needs
 * Google Earth (the web version suffices and requires no install).
 */
public abstract class JE802KmlGenerator extends JEmula {

	/**
	 * Folder prefix for every model, icon and texture referenced from a KML
	 * document - always with a forward slash.
	 *
	 * <p>These sites used {@code "kml" + File.separator}, which is correct
	 * for a path handed to {@code new File(...)} and wrong for KML: an
	 * {@code <href>} is a URI reference, and URIs use {@code /} on every
	 * platform. On Windows that emitted {@code kml\\Antenna.dae}, which is
	 * not a valid URI reference.
	 *
	 * <p>It also made the simulator's output platform-dependent, which went
	 * unnoticed until the golden master was first run inside the Linux
	 * Docker image: every scenario that emits KML mismatched, and the first
	 * differing character in the file was this separator. The CSV and .m
	 * results were byte-identical across the two platforms - only the KML
	 * carried the host OS into its contents.
	 */
	public static final String KML_HREF_FOLDER = "kml/";

  protected final double earthRadius = 6367444.25;

  private final double circumEarth = 2 * this.earthRadius * Math.PI; 	// earths circumference

  public final static double theAccessPointAntennaSize_m = 4.0; 	// height of the antenna model in meters

  public final static double theStationSize_m = 1.7;

  public final static double theAntennaConeSize_m = 1.5; // antenna cone size

  protected Document theKmlFile; // document, needed for creating elements

  protected List<JE802Station> theStations;

  public JE802KmlGenerator(final Document aFile, final List<JE802Station> stations) {
    this.theKmlFile = aFile;
    this.theStations = new ArrayList<>(stations);
  }

  public abstract Element createDOM();

  /**
   * @param timeStep1 start of the span
   * @param timeStep2 end of the span
   * @return KML TimeSpan element with {@code <begin>} and {@code <end>} tags
   */
  protected Element createTimeSpan(final JETime timeStep1, final JETime timeStep2) {
    Element begin = this.theKmlFile.createElement("begin");
    Integer start = Integer.valueOf((int) timeStep1.getTimeMs());
    begin.appendChild(this.theKmlFile.createTextNode(start.toString()));
    Element end = this.theKmlFile.createElement("end");
    Integer endTime = Integer.valueOf((int) timeStep2.getTimeMs());
    end.appendChild(this.theKmlFile.createTextNode(endTime.toString()));
    Element timeSpan = this.theKmlFile.createElement("TimeSpan");
    timeSpan.appendChild(begin);
    timeSpan.appendChild(end);
    return timeSpan;
  }

  /**
   * 
   * @param elements
   *            list of elements which should be put into the folder
   * @param name
   *            of the folder
   * @param hideElements
   *            indicates whether folder is expandable or not
   * @return
   */
  protected Element createFolder(final List<Element> elements, final String name, final boolean hideElements, final boolean isVisible) {
    Element folder = this.theKmlFile.createElement("Folder");
    Element folderName = this.theKmlFile.createElement("name");
    folderName.appendChild(this.theKmlFile.createTextNode(name));
    folder.appendChild(folderName);

    Element open = this.theKmlFile.createElement("open");
    open.appendChild(this.theKmlFile.createTextNode("1"));

    Element visibility = this.theKmlFile.createElement("visibility");
    if (isVisible) {
      visibility.appendChild(this.theKmlFile.createTextNode("1"));
    } else {
      visibility.appendChild(this.theKmlFile.createTextNode("0"));      
    }
    folder.appendChild(visibility);
    folder.appendChild(open);
    for (Element elem : elements) {
      folder.appendChild(elem);
    }
    if (hideElements) {
      Element styleUrl = this.theKmlFile.createElement("styleUrl");
      styleUrl.appendChild(this.theKmlFile.createTextNode("hideChildren"));
      folder.appendChild(styleUrl);
    }
    return folder;
  }

  /**
   * 
   * @param meters
   *            distance in meters from origin
   * @return degrees from origin
   */
  protected double meters2DegreesLongitude(final double meters, final double lat) {
    return 360.0 / (this.circumEarth * Math.cos(Math.toRadians(lat))) * meters;
  }

  /**
   * 
   * @param meters
   *            distance in meters from origin
   * @return degrees from origin
   */
  protected double meters2DegreesLatitude(final double meters) {
    return 360.0 / this.circumEarth * meters;
  }

  protected Element redToBlueGradient(final double gradient) {
    StringBuilder colorBGR = new StringBuilder();
    colorBGR.append("ff");
    Double b = 0.0;
    Double r = 0.0;
    Double g = 0.0;

    if (gradient < 1) {
      if (gradient < 0.5) {
        r = 255.0;
      } else {
        g = 128.0;
        b = 255.0;
      }
      if (b < 16) {
        colorBGR.append("0");
      }
      colorBGR.append(Integer.toHexString(b.intValue()));
      if (g < 16) {
        colorBGR.append("0");
      }
      colorBGR.append(Integer.toHexString(g.intValue()));
      if (r < 16) {
        colorBGR.append("0");
      }
      colorBGR.append(Integer.toHexString(r.intValue()));
    } else if (Double.isNaN(gradient)) {
      colorBGR.append("0000ff"); // red if Nan
    } else {
      colorBGR.append("ff8000"); // blue if above
    }
    Element color = this.theKmlFile.createElement("color");
    color.appendChild(this.theKmlFile.createTextNode(colorBGR.toString()));
    return color;
  }

  /**
   * gradient from green over yellow to red
   * 
   * @param gradient
   *            percentage gradient value from 0.0 to 1.0, 0.0 is green, 1.0
   *            is red
   * @param alpha
   *            value of transparency, 0 to 255.
   * @return KML color element
   */
  protected Element greenToRedGradient(final double gradient, final int alpha) {
    StringBuilder colorBGR = new StringBuilder();
    if (alpha >= 0 && alpha <= 255) {
      // alpha and blue
      colorBGR.append(Integer.toHexString(alpha) + "00");
    } else {
      colorBGR.append("ff00");
    }

    Double r = 0.0;
    Double g = 0.0;

    if (gradient < 1) {
      if (gradient < 0.5) {
        g = 255.0;
        r = gradient * 255.0 * 2.0;
      } else {
        r = 255.0;
        g = 255.0 - (gradient - 0.5) * 2.0 * 255.0;
      }
      if (g < 16) {
        colorBGR.append("0");
      }
      colorBGR.append(Integer.toHexString(g.intValue()));
      if (r < 16) {
        colorBGR.append("0");
      }
      colorBGR.append(Integer.toHexString(r.intValue()));
    } else if (Double.isNaN(gradient)) {
      colorBGR.append("ff00");
    } else {
      colorBGR.append("00ff");
    }
    Element color = this.theKmlFile.createElement("color");
    color.appendChild(this.theKmlFile.createTextNode(colorBGR.toString()));
    return color;
  }

  protected double[] convertXYZtoLatLonAlt(final double x, final double y, final double z) {
    double[] latLonAlt = new double[3];
    latLonAlt[0] = -Math.toDegrees(Math.acos(z / Math.sqrt(x * x + y * y + z * z))) + 90;
    latLonAlt[1] = Math.toDegrees(Math.atan2(y, x));
    latLonAlt[2] = Math.sqrt(x * x + y * y + z * z) - this.earthRadius;
    return latLonAlt;
  }

  /**
   * calculates distance in meters of two points given in longitude and
   * latitude
   *
   * @param centerLat
   * @param centerLong
   * @param stationLat
   * @param stationLong
   * @return distance of the two points in meters
   */
  protected double calculateDistance(final double centerLat, final double centerLong, final double stationLat, final double stationLong) {
    double factor = Math.PI / 180;
    double centerLatRad = centerLat * factor;
    double centerLongRad = centerLong * factor;
    double stationLatRad = stationLat * factor;
    double stationLongRad = stationLong * factor;
    double t1 = Math.sin(centerLatRad) * Math.sin(stationLatRad);
    double t2 = Math.cos(centerLatRad) * Math.cos(stationLatRad);
    double distance = Math.acos(t1 + t2 * Math.cos(stationLongRad - centerLongRad)) * this.earthRadius;
    return distance;
  }

  // The following createXxx helpers factor out the KML <Model> element's
  // sub-tree boilerplate (<altitudeMode>, <Location>, <Scale>, <Orientation>,
  // <Link>) that used to be copy-pasted, near-identically, across
  // JE802KmlGeneratorAntenna, JE802StationKml, and JE802KmlGeneratorTrafficBlocks.
  // Each caller still assembles its own <Placemark> (name/timeSpan/model order
  // differs slightly between callers and is preserved exactly) - only the
  // <Model> sub-tree construction itself is shared.

  /** @return a KML {@code <altitudeMode>relativeToGround</altitudeMode>} element. */
  protected Element createAltitudeMode() {
    Element altitudeMode = this.theKmlFile.createElement("altitudeMode");
    altitudeMode.appendChild(this.theKmlFile.createTextNode("relativeToGround"));
    return altitudeMode;
  }

  /** @return a KML {@code <Location>} element with the given longitude/latitude/altitude. */
  protected Element createLocation(final double lon, final double lat, final double alt) {
    Element location = this.theKmlFile.createElement("Location");
    Element longitude = this.theKmlFile.createElement("longitude");
    longitude.appendChild(this.theKmlFile.createTextNode(Double.toString(lon)));
    Element latitude = this.theKmlFile.createElement("latitude");
    latitude.appendChild(this.theKmlFile.createTextNode(Double.toString(lat)));
    Element altitude = this.theKmlFile.createElement("altitude");
    altitude.appendChild(this.theKmlFile.createTextNode(Double.toString(alt)));
    location.appendChild(longitude);
    location.appendChild(latitude);
    location.appendChild(altitude);
    return location;
  }

  /** @return a KML {@code <Scale>} element with the given x/y/z factors (as literal text). */
  protected Element createScale(final String xFactor, final String yFactor, final String zFactor) {
    Element scale = this.theKmlFile.createElement("Scale");
    Element x = this.theKmlFile.createElement("x");
    x.appendChild(this.theKmlFile.createTextNode(xFactor));
    Element y = this.theKmlFile.createElement("y");
    y.appendChild(this.theKmlFile.createTextNode(yFactor));
    Element z = this.theKmlFile.createElement("z");
    z.appendChild(this.theKmlFile.createTextNode(zFactor));
    scale.appendChild(x);
    scale.appendChild(y);
    scale.appendChild(z);
    return scale;
  }

  /** @return a KML {@code <Orientation>} element with the given heading/tilt/roll (as literal text). */
  protected Element createOrientation(final String heading, final String tilt, final String roll) {
    Element orientation = this.theKmlFile.createElement("Orientation");
    Element headingEl = this.theKmlFile.createElement("heading");
    headingEl.appendChild(this.theKmlFile.createTextNode(heading));
    Element tiltEl = this.theKmlFile.createElement("tilt");
    tiltEl.appendChild(this.theKmlFile.createTextNode(tilt));
    Element rollEl = this.theKmlFile.createElement("roll");
    rollEl.appendChild(this.theKmlFile.createTextNode(roll));
    orientation.appendChild(headingEl);
    orientation.appendChild(tiltEl);
    orientation.appendChild(rollEl);
    return orientation;
  }

  /** @return a KML {@code <Link><href>path</href></Link>} element pointing at the given model file path. */
  protected Element createModelLink(final String path) {
    Element link = this.theKmlFile.createElement("Link");
    Element href = this.theKmlFile.createElement("href");
    href.appendChild(this.theKmlFile.createTextNode(path));
    link.appendChild(href);
    return link;
  }

  /**
   * Assembles a KML {@code <Model>} element from its sub-elements, in the
   * fixed order every caller already used: altitudeMode, location, scale,
   * orientation, link.
   */
  protected Element createModel(final Element altitudeMode, final Element location, final Element scale,
      final Element orientation, final Element link) {
    Element model = this.theKmlFile.createElement("Model");
    model.appendChild(altitudeMode);
    model.appendChild(location);
    model.appendChild(scale);
    model.appendChild(orientation);
    model.appendChild(link);
    return model;
  }

}
