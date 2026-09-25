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

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import station.JE802Station;

/**
 * Base for the generators that draw something per station, handling the
 * shared work of walking each station's trace and emitting one time-stamped
 * placemark per interval.
 *
 * <p>Subclasses supply what to draw at each point; this decides where and
 * when. That split is why a mobile station's markers follow it correctly in
 * every layer without each layer re-deriving the interpolation.
 */
public abstract class JE802KmlGeneratorStation extends JE802KmlGenerator {

  protected final String mobileIconPath;

  protected final String antennaIconPath;

  protected List<JE802StationRecord> stationData = new ArrayList<>();

  protected final boolean useGreenRed;

  public JE802KmlGeneratorStation(Document doc, List<JE802Station> stations, boolean useGreenRed) {
    super(doc, stations);
    this.useGreenRed = useGreenRed;
    this.mobileIconPath =  "kml" + File.separator + "user.jpg";
    this.antennaIconPath = "kml" + File.separator + "Antenna.png";
  }

  /**
   * Builds the KML {@code <Style>} element for one station marker.
   *
   * @param gradient position on the colour ramp, 0.0 (low) to 1.0 (high) -
   *                 the caller decides whether that represents throughput,
   *                 delay or anything else
   * @param iconPath KML-relative path to the marker image
   * @return a styleElement carrying the resulting colour
   */
  protected Element createStationStyle(double gradient, String iconPath) {
    Element href = theKmlFile.createElement("href");
    href.appendChild(theKmlFile.createTextNode(iconPath));
    Element icon = theKmlFile.createElement("Icon");
    icon.appendChild(href);
    Element color;
    if (useGreenRed) {
      color = greenToRedGradient(gradient, 255);
    } else {
      color = redToBlueGradient(gradient);
    }
    Element iconStyle = theKmlFile.createElement("IconStyle");
    iconStyle.appendChild(color);
    iconStyle.appendChild(icon);
    Element scale = theKmlFile.createElement("scale");
    scale.appendChild(theKmlFile.createTextNode("0.5"));
    iconStyle.appendChild(scale);
    Element style = theKmlFile.createElement("Style");
    style.appendChild(iconStyle);
    return style;
  }

  /**
   * Creates KML element of a point
   * 
   * @param lat degrees latitude
   * @param lon degrees longitude
   * @param alt metres above ground
   * @return KML Point element
   */
  protected Element createPoint(double lat, double lon, double alt) {

    // calculate position of station relative to baseCoordinates
    Element coordinates = theKmlFile.createElement("coordinates");
    coordinates.appendChild(theKmlFile.createTextNode(lon + "," + lat + "," + alt));
    Element altitudeMode = theKmlFile.createElement("altitudeMode");
    altitudeMode.appendChild(theKmlFile.createTextNode("relativeToGround"));
    Element point = theKmlFile.createElement("Point");
    point.appendChild(altitudeMode);
    point.appendChild(coordinates);
    return point;
  }

  protected class JE802StationRecord {
    private int sourceAddress;
    private ArrayList<Double> data;
    private int startIndex;
    private int stopIndex;

    public JE802StationRecord(int SA, int startIndex, int stopIndex, ArrayList<Double> data) {
      this.sourceAddress = SA;
      this.data = data;
      this.startIndex = startIndex;
      this.stopIndex = stopIndex;
    }

    public ArrayList<Double> getData() {
      return data;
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
