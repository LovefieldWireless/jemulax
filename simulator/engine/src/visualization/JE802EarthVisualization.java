/*
 * 
 * This is Jemula802.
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

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import kernel.JEmula;
import layer0_medium.JEWirelessMedium;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import station.JE802Station;

/** Writes self-contained polygon KML for Google Earth Web, plus the same KML in a KMZ. */
public class JE802EarthVisualization extends JEmula {
    private final Element animation;
    private final Path results;
    private final String filename;
    private final List<JE802Station> stations;
    private final JEWirelessMedium medium;
    private final double latitude;
    private final double longitude;

    public JE802EarthVisualization(Node animationNode, String output, String scenario,
            List<JE802Station> stations, JEWirelessMedium medium) {
        this.animation = (Element) animationNode;
        this.results = Path.of(output);
        Path source = scenario.startsWith("file:") ? Path.of(java.net.URI.create(scenario))
                : Path.of(scenario.replace('\\', '/'));
        this.filename = source.getFileName().toString().replaceFirst("\\.xml$", "");
        this.stations = stations;
        this.medium = medium;
        latitude = JE802EarthWebKml.number(animation, "baseLatitude", Double.NaN);
        longitude = JE802EarthWebKml.number(animation, "baseLongitude", Double.NaN);
        if (Math.abs(latitude) > 90 || Math.abs(longitude) > 180) {
            throw new IllegalArgumentException("Animation baseLatitude/baseLongitude are out of range");
        }
    }

    private String animationFile;
    private String kmzFile;
    public String kmzFile() { return kmzFile; }

    /** Relative player path, available only after a successful trajectory export. */
    public String animationFile() { return animationFile; }

    public void createDOM() {
        message("Generating self-contained Google Earth Web KML ...");
        try {
            Files.createDirectories(results);
            if ("points".equals(animation.getAttribute("satelliteDisplay"))) {
                JE802ConstellationExport.write(animation, stations, results, filename);
                kmzFile = filename + ".kmz";
                animationFile = "animation/" + filename + JE802EarthPlayer.SUFFIX;
                message("Lightweight constellation snapshot and JemulaX Earth animation written.");
                return;
            }
            var document = new JE802EarthWebKml(animation, stations, medium, results, filename).build();
            var transformer = TransformerFactory.newInstance().newTransformer();
            transformer.setOutputProperty(OutputKeys.ENCODING, "UTF-8");
            transformer.setOutputProperty(OutputKeys.INDENT, "yes");
            var bytes = new java.io.ByteArrayOutputStream();
            transformer.transform(new DOMSource(document), new StreamResult(bytes));
            byte[] kml = bytes.toByteArray();
            Files.write(results.resolve(filename + ".kml"), kml);
            // No models, images, external URLs or stale files from earlier runs:
            // the complete scene is native KML geometry in a single document.
            try (var zip = new ZipOutputStream(Files.newOutputStream(results.resolve(filename + ".kmz")))) {
                var entry = new ZipEntry("doc.kml");
                entry.setTimeLocal(LocalDateTime.of(2000, 1, 1, 12, 0));
                zip.putNextEntry(entry);
                zip.write(kml);
                zip.closeEntry();
            }
            kmzFile = filename + ".kmz";
            if ("true".equals(animation.getAttribute("exportTrajectory"))) {
                JE802TrajectoryExport.write(animation, stations, document, results, filename);
                animationFile = "animation/" + filename + JE802EarthPlayer.SUFFIX;
                message("JemulaX Earth viewer and time-stamped trajectory KML written.");
            }
            message("Google Earth Web files written: " + results.resolve(filename + ".kml"));
        } catch (Exception e) {
            error("Could not export Google Earth Web scene", e);
        }
    }

    public double getTheBaseLatitude() { return latitude; }
    public double getTheBaseLongitude() { return longitude; }
}
