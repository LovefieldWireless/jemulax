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

import kernel.JETime;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import station.JE802Station;
import util.Vector3d;

/**
 * Draws the stations themselves: a marker per station per interval, following
 * its mobility trace.
 *
 * <p>The layer everything else is positioned against. Access points and
 * mobile stations are drawn at different sizes, which is also what the
 * antenna and traffic-block layers offset their own models from, so the
 * three stay stacked correctly as a station moves.
 */
public class JE802StationKml extends JE802KmlGenerator {

  private final String antennaModelName = "Antenna.dae";

  private final String userModelName = "user.dae";

  public JE802StationKml(final Document doc, final List<JE802Station> stations) {
    super(doc, stations);
  }

  /**
   * creates KML model element for a station. Type of model depends on the
   * fact whether a station is mobile or not
   * 
   * @return KML model element of a station
   */
  private List<Element> createStationModels() {
    ArrayList<Element> models = new ArrayList<>();
    for (JE802Station station : this.theStations) {
      int positionCount;
      JETime currentTime = station.getStatEval().getEvaluationStarttime();
      JETime interval = station.getStatEval().getEvaluationInterval();
      if (station.isMobile()) {
        double end = station.getStatEval().getEvaluationEnd().getTimeMs();
        positionCount = (int) ((end - currentTime.getTimeMs()) / interval.getTimeMs());
      } else {
        positionCount = 1;
      }
      Double headingRotation = 0.0;
      for (int i = 0; i < positionCount; i++) {
        Vector3d currentPosition = new Vector3d(station.getXLocation(currentTime), station.getYLocation(currentTime), station.getZLocation(currentTime));

        headingRotation = -station.getMobility().getTraceHeading(currentTime);

        boolean isMobile = station.isMobile();
        String scaleFactor = isMobile ? "1" : ".4";

        // A literal "/" and deliberately not File.separator: this string ends
        // up inside the KML as a <href>, which is a URI reference rather than
        // a filesystem path. File.separator emitted "kml\\name" on Windows -
        // not a valid URI, and it made the output differ between platforms.
        // The golden-master baseline was silently Windows-only until the
        // harness was first run inside the Linux container.
        String path = KML_HREF_FOLDER;
        path = path + (isMobile ? this.userModelName : this.antennaModelName);

        Element model = createModel(
            createAltitudeMode(),
            createLocation(currentPosition.getLon(), currentPosition.getLat(), currentPosition.getAlt()),
            createScale(scaleFactor, scaleFactor, scaleFactor),
            createOrientation(headingRotation.toString(), "0", "0"),
            createModelLink(path));

        // placemark wrapping the model tag
        Element placemark = this.theKmlFile.createElement("Placemark");
        Element name = this.theKmlFile.createElement("name");
        Element timeSpan;
        if (station.isMobile()) {
          timeSpan = createTimeSpan(currentTime, currentTime.plus(interval));
        } else {
          timeSpan = createTimeSpan(station.getStatEval().getEvaluationStarttime(), station.getStatEval()
              .getEvaluationEnd());
        }
        currentTime = currentTime.plus(interval);
        name.appendChild(this.theKmlFile.createTextNode(Integer.valueOf(station.getMac().getMacAddress()).toString()));
        placemark.appendChild(name);
        placemark.appendChild(model);
        placemark.appendChild(timeSpan);
        models.add(placemark);
      }
    }
    return models;
  }

  @Override
  public Element createDOM() {
    List<Element> models = createStationModels();
    String folderName = "Stations";
    Element modelFolder = createFolder(models, folderName, true,true);
    return modelFolder;
  }
}
