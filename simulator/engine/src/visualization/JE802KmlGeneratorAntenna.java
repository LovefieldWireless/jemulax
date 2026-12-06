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
import layer1_802Phy.JEAntenna;

import org.w3c.dom.Document;
import org.w3c.dom.Element;

import station.JE802Station;
import util.Vector3d;

/**
 * KML layer drawing each station's antenna as an oriented cone.
 *
 * <p>Only meaningful for directional antennas ({@code isDirectional()}); an
 * omnidirectional one has no beam to draw. The cone's orientation is derived
 * from the same rotation chain the gain calculation uses, so if the picture
 * looks wrong the gain almost certainly is too - which makes this layer a
 * useful visual check on a scenario's antenna configuration.
 */
public class JE802KmlGeneratorAntenna extends JE802KmlGenerator {

	private final String antennaConeName = "antennaCone.dae";
	private final String antennaSphereName = "sphere.dae";

	public JE802KmlGeneratorAntenna(final Document doc, final List<JE802Station> stations) {
		super(doc, stations);
	}

	private List<Element> createAntennaModels() {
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


			for (int i = 0; i < positionCount; i++) {
				models.add(createAntennaPlacemark(station, currentTime, interval));
				currentTime = currentTime.plus(interval);
			}
		}

		return models;
	}

	/**
	 * Builds the Placemark for one antenna at one point on its trace: the
	 * cone or sphere model, oriented and scaled, positioned, and wrapped in
	 * the time span it is visible for.
	 *
	 * <p>A directional antenna is drawn as a cone whose aperture is scaled
	 * to the configured beamwidth and whose heading follows the station's
	 * own heading along the trace; an omnidirectional one is a plain
	 * sphere at unit scale.
	 */
	/**
	 * How an antenna's 3D model should be scaled, oriented and which mesh to
	 * use - the five values that differ between a directional cone and an
	 * omnidirectional sphere.
	 *
	 * <p>A holder rather than five out-parameters or a five-element array,
	 * because the values are only meaningful together and each needs its
	 * name to be readable at the call site.
	 */
	private static final class ModelGeometry {
		private final String scaleFactorX;
		private final String scaleFactorYZ;
		private final String heading;
		private final String tilt;
		private final String roll;
		private final String path;

		ModelGeometry(String scaleFactorX, String scaleFactorYZ, String heading, String tilt,
				String roll, String path) {
			this.scaleFactorX = scaleFactorX;
			this.scaleFactorYZ = scaleFactorYZ;
			this.heading = heading;
			this.tilt = tilt;
			this.roll = roll;
			this.path = path;
		}
	}

	/**
	 * Works out the model geometry for this station's antenna at this instant.
	 *
	 * <p>A directional antenna is drawn as a cone whose aperture matches the
	 * configured beamwidth. The scaling is not a single factor: the source
	 * mesh has a fixed shape, so the cone is first widened to the required
	 * beamwidth ({@code yzScaleFactor}) and then the whole thing is rescaled
	 * so its slant radius still matches the mesh's ({@code overallScaleFactor})
	 * - otherwise widening the beam would also make the cone longer.
	 *
	 * <p>Its heading is the station's own heading along the trace, less the
	 * antenna's mounting azimuth, wrapped into range. An omnidirectional
	 * antenna is a sphere at unit scale with no orientation to speak of.
	 */
	private ModelGeometry modelGeometryFor(final JE802Station station, final JETime currentTime) {
        JEAntenna antenna = station.getPhy().getAntenna().at(currentTime.getTimeMs(),
            new Vector3d(station.getXLocation(currentTime),station.getYLocation(currentTime),station.getZLocation(currentTime)));
		double headingRotation = -station.getMobility().getTraceHeading(currentTime);
		if (!antenna.isDirectional()) {
			return new ModelGeometry("1", "1", "0", "0", "0",
					KML_HREF_FOLDER + antennaSphereName);
		}

		Vector3d antennaDir = antenna.getDirection();
		double angleDeg = antenna.getApertureAngle();
		double angle = Math.toRadians(angleDeg);
		double newWidth = Math.tan(angle) * JE802KmlGenerator.theAntennaConeSize_m * 2;
		double yzScaleFactor = newWidth / JE802KmlGenerator.theAntennaConeSize_m;
		double oldConeRadius = Math.sqrt(5) * JE802KmlGenerator.theAntennaConeSize_m / 2;
		double newConeRadius = (newWidth / 2) / Math.sin(angle);
		double overallScaleFactor = oldConeRadius / newConeRadius;

		headingRotation -= antennaDir.getLon();
		if (headingRotation < -360) {
			headingRotation += 360;
		}
		if (headingRotation > 360) {
			headingRotation -= 360;
		}
		return new ModelGeometry(
				String.valueOf(overallScaleFactor * 1000),
				String.valueOf(yzScaleFactor * overallScaleFactor * 1000),
				Double.valueOf(headingRotation).toString(),
				"0",
				Double.valueOf(antennaDir.getLat()).toString(),
				KML_HREF_FOLDER + antennaConeName);
	}

	private Element createAntennaPlacemark(final JE802Station station, final JETime currentTime,
			final JETime interval) {
		ModelGeometry geometry = modelGeometryFor(station, currentTime);
		String scaleFactorYZ = geometry.scaleFactorYZ;
		String scaleFactorX = geometry.scaleFactorX;
		String heading = geometry.heading;
		String tilt = geometry.tilt;
		String roll = geometry.roll;
		String path = geometry.path;

		Vector3d pos = new Vector3d(station.getXLocation(currentTime), station.getYLocation(currentTime),
				station.getZLocation(currentTime));

		if (station.isMobile()) {
			pos.setAlt(pos.getAlt() + JE802KmlGenerator.theStationSize_m);
		} else {
			pos.setAlt(pos.getAlt() + JE802KmlGenerator.theAccessPointAntennaSize_m);
		}

		Element model = createModel(
				createAltitudeMode(),
				createLocation(pos.getLon(), pos.getLat(), pos.getAlt()),
				createScale(scaleFactorX, scaleFactorYZ, scaleFactorYZ),
				createOrientation(heading, tilt, roll),
				createModelLink(path));

		// placemark wrapping the model tag
		Element placemark = this.theKmlFile.createElement("Placemark");
		Element name = this.theKmlFile.createElement("name");
		Element timeSpan;
		if (station.isMobile()) {
			timeSpan = createTimeSpan(currentTime, currentTime.plus(interval));
		} else {
			timeSpan = createTimeSpan(station.getStatEval().getEvaluationStarttime(),
					station.getStatEval().getEvaluationEnd());
		}
		name.appendChild(this.theKmlFile.createTextNode("Station " + station.getMac().getMacAddress()));
		placemark.appendChild(name);
		placemark.appendChild(model);
		placemark.appendChild(timeSpan);
		return placemark;
	}


	@Override
	public Element createDOM() {
		List<Element> aListOfAngles = createAntennaModels();
		Element antennaFolder = createFolder(aListOfAngles, "Antenna Patterns", true, false);
		return antennaFolder;
	}
}
