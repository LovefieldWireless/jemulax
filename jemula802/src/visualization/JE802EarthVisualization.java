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

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import kernel.JEmula;
import layer0_medium.JEWirelessMedium;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import org.w3c.dom.bootstrap.DOMImplementationRegistry;
import org.w3c.dom.ls.DOMImplementationLS;
import org.w3c.dom.ls.LSOutput;
import org.w3c.dom.ls.LSSerializer;

import station.JE802Station;

import emulator.JE802Starter;

/**
 * Assembles the Google Earth (KML) animation of a completed run.
 *
 * <p>Owns the collection of {@link JE802KmlGenerator} layers, asks each for
 * its DOM fragment, and writes the combined document into the scenario's
 * results directory. Only active when the scenario enables it; otherwise the
 * whole visualization package is inert.
 *
 * <p>Deliberately produces a file rather than driving anything interactive:
 * Google Earth Pro is proprietary and does not containerize, so the output is
 * meant to be opened afterwards in Google Earth Web, which needs no install.
 * That is also why this is one of the few places in the engine doing real
 * file I/O, and why its streams are managed with try-with-resources.
 */
public class JE802EarthVisualization extends JEmula {

	// name of the result file
	private final String thePath2Results;

	private final String theFilename;

	private Document theKmlFile;

	// size of a pixel in the power/channel/address map in meters
	private final double thePixelSize_m;

	private final List<JE802Station> theListOfStations;

	private final double theMaxThrp;

	private final double theMinTx_dBm;

	private final double theMaxTx_dBm;

	private final JEWirelessMedium theUniqueWirelessMedium;

	private final double theMbpsPerBlock;

	private final double theBaseLongitude;

	private final double theBaseLatitude;

	public JE802EarthVisualization(final Node anAnimationNode, final String aPath, final String aFilename,
			final List<JE802Station> aListOfStations, final JEWirelessMedium aMedium) {

		Element animationElem = (Element) anAnimationNode;

		if (animationElem.hasAttribute("baseLongitude")) {
			this.theBaseLongitude = Double.valueOf(animationElem.getAttribute("baseLongitude"));
		} else {
			this.theBaseLongitude = Double.NaN;
			this.error("missing attribute baseLongitude in " + animationElem.getNodeName());
		}

		if (animationElem.hasAttribute("baseLatitude")) {
			this.theBaseLatitude = Double.valueOf(animationElem.getAttribute("baseLatitude"));
		} else {
			this.theBaseLatitude = Double.NaN;
			this.error("missing attribute baseLatitude in " + animationElem.getNodeName());
		}

		if (animationElem.hasAttribute("maxThrp")) {
			this.theMaxThrp = Double.valueOf(animationElem.getAttribute("maxThrp"));
		} else {
			this.theMaxThrp = Double.NaN;
			this.error("missing attribute maxThrp in " + animationElem.getNodeName());
		}

		if (animationElem.hasAttribute("maxDelay")) {
			Double.valueOf(animationElem.getAttribute("maxDelay"));
		} else {
			this.error("missing attribute maxDelay in " + animationElem.getNodeName());
		}

		if (animationElem.hasAttribute("overlayAccuracy")) {
			this.warning("Deprecated attribute: Please remove overlayAccuracy, and use PixelSize_m instead!");
		}

		if (animationElem.hasAttribute("PixelSize_m")) {
			this.thePixelSize_m = Double.valueOf(animationElem.getAttribute("PixelSize_m"));
		} else {
			this.thePixelSize_m = Double.NaN;
			this.error("missing attribute PixelSize_m in " + animationElem.getNodeName());
		}

		if (animationElem.hasAttribute("minTxdBm")) {
			this.theMinTx_dBm = Double.valueOf(animationElem.getAttribute("minTxdBm"));
		} else {
			this.theMinTx_dBm = Double.NaN;
			this.error("missing attribute minTxdBm in " + animationElem.getNodeName());
		}

		if (animationElem.hasAttribute("maxTxdBm")) {
			this.theMaxTx_dBm = Double.valueOf(animationElem.getAttribute("maxTxdBm"));
		} else {
			this.theMaxTx_dBm = Double.NaN;
			this.error("missing attribute maxTxdBm in " + animationElem.getNodeName());
		}

		if (animationElem.hasAttribute("attenuationCoeff")) {
			this.warning(
					"Deprecated attribute: Please remove attenuationCoeff. This is now defined by the wireless channel.");
		}

		String mbPBStr = new String();
		if (animationElem.hasAttribute("mbPerBlock")) {
			mbPBStr = animationElem.getAttribute("mbPerBlock");
		} else {
			this.error("missing attribute mbPerBlock in " + animationElem.getNodeName());
		}
		if (!mbPBStr.isEmpty()) {
			this.theMbpsPerBlock = Double.valueOf(mbPBStr);
		} else {
			this.theMbpsPerBlock = 0.2;
			warning("WARNING: no mbPerBlock attribute in JE802Animation tag specified, using default "
					+ this.theMbpsPerBlock);
		}

		this.theUniqueWirelessMedium = aMedium;
		this.thePath2Results = aPath;
		String[] fileParts = aFilename.split("/");
		String name = fileParts[fileParts.length - 1];
		this.theFilename = name.substring(0, name.length() - 4);
		this.theListOfStations = aListOfStations;
		DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
		DocumentBuilder db;

		try {
			db = dbf.newDocumentBuilder();
			this.theKmlFile = db.newDocument();
		} catch (ParserConfigurationException e) {
			// theKmlFile stays null on this path and every later
			// appendChild() call dereferences it, so printing here bought
			// nothing except an NPE further away from the real cause.
			this.error("Could not create the KML document builder.", e);
		}
	}

	private Element createHiddenListStyle() {
		// hidden element style of folders, just needed once in a document
		Element style = this.theKmlFile.createElement("Style");
		style.setAttribute("id", "hideChildren");
		Element listStyle = this.theKmlFile.createElement("ListStyle");
		Element listItemType = this.theKmlFile.createElement("listItemType");
		listItemType.appendChild(this.theKmlFile.createTextNode("checkHideChildren"));
		listStyle.appendChild(listItemType);
		style.appendChild(listStyle);
		return style;
	}

	private Element createFolder(final List<JE802KmlGenerator> generators, final String name,
			final boolean hideElements, final boolean isVisible) {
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
		for (JE802KmlGenerator gen : generators) {
			folder.appendChild(gen.createDOM());
		}
		if (hideElements) {
			Element styleUrl = this.theKmlFile.createElement("styleUrl");
			styleUrl.appendChild(this.theKmlFile.createTextNode("hideChildren"));
			folder.appendChild(styleUrl);
		}
		return folder;
	}

	/**
	 * creates the Document Object Model (DOM) of the animation XML file
	 */
	public void createDOM() {

		this.message("Generating Google Earth file (kml) ...");

		Element root = this.theKmlFile.createElement("kml");
		root.setAttribute("xmlns", "http://www.opengis.net/kml/2.2");
		root.setAttribute("xmlns:gx", "http://www.google.com/kml/ext/2.2");
		Element document = this.theKmlFile.createElement("Document");
		document.appendChild(createHiddenListStyle());
		Element open = this.theKmlFile.createElement("open");
		open.appendChild(this.theKmlFile.createTextNode("1"));
		document.appendChild(open);

		List<JE802KmlGenerator> generators = new ArrayList<>();

		// station models
		generators.add(new JE802StationKml(this.theKmlFile, this.theListOfStations));

		// ground heatmaps (indicating radio power, or frequency channels, or MAC
		// addresses)
		generators.add(new JE802KmlGeneratorHeatMap(this.theKmlFile, this.theListOfStations, this.theFilename,
				this.thePixelSize_m, this.theMaxTx_dBm, this.theMinTx_dBm, this.theUniqueWirelessMedium,
				this.thePath2Results));

		// antennas
		generators.add(new JE802KmlGeneratorAntenna(theKmlFile, theListOfStations));

		// offer blocks
		generators.add(new JE802KmlGeneratorTrafficBlocks(this.theKmlFile, this.theListOfStations,
				this.theMbpsPerBlock));

		// throughput links
		generators.add(new JE802LinksKml(this.theKmlFile, this.theListOfStations, this.theMaxThrp));

		for (JE802KmlGenerator gen : generators) {
			document.appendChild(gen.createDOM());
		}

		// backgrounds
		List<JE802KmlGenerator> aListOfBackgrounds = new ArrayList<>();
		aListOfBackgrounds.add(new JE802KmlGeneratorBackground(this.theKmlFile, this.theListOfStations,
				JE802KmlGenerator.KML_HREF_FOLDER + "white.png", "White", 3000, this.theUniqueWirelessMedium, false));
		aListOfBackgrounds.add(new JE802KmlGeneratorBackground(this.theKmlFile, this.theListOfStations,
				JE802KmlGenerator.KML_HREF_FOLDER + "black.png", "Black", 3000, this.theUniqueWirelessMedium, false));
		aListOfBackgrounds.add(new JE802KmlGeneratorBackground(this.theKmlFile, this.theListOfStations,
				JE802KmlGenerator.KML_HREF_FOLDER + "cobbles.png", "Cobbles", 400, this.theUniqueWirelessMedium, false));
		Element backgroundFolder = this.createFolder(aListOfBackgrounds, "Backgrounds", false, true);
		document.appendChild(backgroundFolder);

		this.theKmlFile.appendChild(root);
		root.appendChild(document);

		this.writeDOMtoFile();
		withUtcDefaultTimeZone(this::createKMZArchive);

		JE802Starter.copyFile(
				System.getProperty("user.dir") + File.separator + this.thePath2Results + File.separator + "kml"
						+ File.separator + this.theFilename + ".kml",
						System.getProperty("user.dir") + File.separator + this.thePath2Results);
		JE802Starter.removeFile(System.getProperty("user.dir") + File.separator + this.thePath2Results + File.separator
				+ "kml" + File.separator + this.theFilename + ".kml");
		// The .kmz stays. It used to be deleted on the line that was here,
		// three statements after createKMZArchive() built it - so every
		// animated run zipped the KML, 70 model files and 140 textures and
		// then threw the result away. Nothing in the results directory, and
		// nothing in any golden-master baseline, has ever contained one.
		//
		// That also meant the "Google Earth cannot open the .kmz" defect was
		// understated: there was no .kmz to fail to open. With the entry
		// names corrected to relative paths and the entries sorted and
		// timestamped, the archive is now both valid and reproducible, which
		// is the state that makes keeping it worthwhile.
		this.message("Done.");
	}

	/**
	 * writes the Document Object Model (DOM) to a file
	 */
	private void writeDOMtoFile() {
		String destDirectory = new String(this.thePath2Results + File.separator + "kml" + File.separator);
		File directory = new File(destDirectory);
		if (!directory.exists()) { // directory does not exist
			try {
				this.message("Creating new folder " + destDirectory);
				directory.mkdirs();
			} catch (Exception e) {
				this.error("Could not create " + destDirectory);
			}
		}

		DOMImplementationRegistry registry = null;
		try {
			registry = DOMImplementationRegistry.newInstance();
		} catch (ClassNotFoundException | InstantiationException | IllegalAccessException | ClassCastException e) {
			// Same shape: `registry` stays null and is dereferenced two
			// statements later.
			this.error("Could not obtain a DOM implementation to serialize KML with.", e);
		}
		DOMImplementationLS impl = (DOMImplementationLS) registry.getDOMImplementation("XML 3.0 LS 3.0");
		if (impl == null) {
			this.error("No DOMImplementation found !");
		}

		LSSerializer serializer = impl.createLSSerializer();
		LSOutput output = impl.createLSOutput();
		output.setEncoding("UTF-8");
		try (FileOutputStream aFileOutputStream = new FileOutputStream(
				destDirectory + File.separator + this.theFilename + ".kml")) {
			output.setByteStream(aFileOutputStream);
			serializer.write(this.theKmlFile, output);
		} catch (IOException e) {
			this.error("Could not write " + this.theFilename + ".kml to " + destDirectory, e);
		}
	}

	/**
	 * Timestamp stamped on every ZIP entry, so archives are reproducible.
	 *
	 * <p>The value is arbitrary and only has to be constant - this is the ZIP
	 * epoch, 1980-01-01, the earliest an MS-DOS timestamp can represent.
	 */
	private static final java.time.LocalDateTime FIXED_ZIP_ENTRY_TIME =
			java.time.LocalDateTime.of(1980, 1, 1, 0, 0, 0);

	/**
	 * The same instant as {@link #FIXED_ZIP_ENTRY_TIME}, fixed to UTC, for the
	 * extended timestamp ZIP writes alongside the MS-DOS one. Two fields carry
	 * the modification time in a ZIP entry and both have to be pinned, or the
	 * archive still varies by time zone.
	 */
	/**
	 * Writes {@code body} with the JVM's default time zone forced to UTC,
	 * restoring it afterwards.
	 *
	 * <p>A blunt instrument for a genuinely awkward problem. A ZIP entry
	 * carries its modification time twice - the MS-DOS field, and the
	 * Info-ZIP {@code UT} extended timestamp - and {@link ZipEntry} keeps one
	 * value that it renders into both. Whichever setter is called last decides
	 * the rendering, so there is no combination of {@code setTimeLocal} and
	 * {@code setLastModifiedTime} that pins both: measured, in both orders.
	 * {@code setTimeLocal} last gives a fixed DOS field and a {@code UT} that
	 * follows the zone; {@code setLastModifiedTime} last gives the reverse.
	 *
	 * <p>Since both renderings go through the default zone, the only way to
	 * make the archive byte-identical everywhere is to fix that zone while it
	 * is written. Scoped and restored in a {@code finally}, and safe here
	 * because visualisation runs once at the end of a simulation, on the
	 * thread that is finishing it.
	 *
	 * <p>Why it matters: without this the same scenario produced .kmz files of
	 * identical length whose entry headers differed by exactly 3600 between
	 * Berlin and UTC, which made the golden-master baseline unusable on any
	 * machine in another zone. Found by running the harness in the Linux
	 * container, then reproduced on one machine in seconds with
	 * {@code -Duser.timezone}.
	 */
	private static void withUtcDefaultTimeZone(Runnable body) {
		java.util.TimeZone previous = java.util.TimeZone.getDefault();
		java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("UTC"));
		try {
			body.run();
		} finally {
			java.util.TimeZone.setDefault(previous);
		}
	}

	/**
	 * Find the directory holding the KML model files (the .dae meshes and the
	 * .png textures a Google Earth document references).
	 *
	 * <p>This used to be two guesses relative to the working directory, which
	 * held for the two ways the simulator was then started: from the module
	 * directory, and from the repository root. The course notebooks are a
	 * third way and neither guess survives it, because java is started from
	 * the folder containing the notebooks and the checkout sits one level
	 * below that, under a name the simulator cannot know.
	 *
	 * <p>So ask the scenario instead. It is a real file inside the module, so
	 * walking up from it reaches the module directory whatever the working
	 * directory happens to be. The two old guesses stay as a fallback for
	 * callers that never went through {@link JE802Starter#main}, such as
	 * tests.
	 */
	private static File findModelFolder() {
		File scenarioDir = emulator.JE802Starter.scenarioDirectory();
		for (File dir = scenarioDir; dir != null; dir = dir.getParentFile()) {
			File candidate = new File(dir, "resources" + File.separator + "models");
			if (candidate.isDirectory()) {
				return candidate;
			}
		}
		File local = new File("resources" + File.separator + "models");
		if (local.isDirectory()) {
			return local;
		}
		return new File("jemula802" + File.separator + "resources" + File.separator + "models");
	}

	private void createKMZArchive() {
		File modelFolder = findModelFolder();
		File filesFolder = new File(this.thePath2Results + File.separator + "kml");
		// listFiles() returns null (not an empty array) when the directory is
		// missing or unreadable, so an unguarded for-each over it is an NPE
		// rather than a diagnosable error. Reachable by running from an
		// unexpected working directory, which is exactly when a clear
		// message matters most.
		File[] modelFiles = modelFolder.listFiles();
		if (modelFiles == null) {
			this.warning("no KML model directory at " + modelFolder.getPath()
					+ " - skipping model files. Google Earth output will be missing its 3D models.");
			modelFiles = new File[0];
		}
		for (File file : modelFiles) {
			JE802Starter.copyFile(modelFolder.getPath() + File.separator + file.getName(),
					filesFolder.getAbsolutePath());
		}

		File animationFile = new File(this.thePath2Results + File.separator + this.theFilename + ".kmz");
		try (FileOutputStream fileStream = new FileOutputStream(animationFile);
				ZipOutputStream zipStream = new ZipOutputStream(fileStream)) {
			File[] kmlFiles = filesFolder.listFiles();
			if (kmlFiles == null) {
				this.warning("no KML output directory at " + filesFolder.getPath()
						+ " - cannot build the .kmz archive.");
				kmlFiles = new File[0];
			}
			// listFiles() returns entries in an unspecified order, so sorting
			// is what makes the archive byte-reproducible between runs on the
			// same inputs - without it the same simulation can emit two
			// different .kmz files.
			Arrays.sort(kmlFiles, Comparator.comparing(File::getName));
			for (File file : kmlFiles) {
				if (!file.isDirectory()) {
					// A ZIP entry name must be a relative, '/'-separated path.
					// This used to write filesFolder.getAbsolutePath() + the
					// file name, i.e. an ABSOLUTE Windows path complete with a
					// drive letter and backslashes: Google Earth could not
					// open the resulting .kmz at all, and the archive embedded
					// the build machine's directory layout.
					//
					// The layout inside the archive is not free either. Every
					// <href> this class emits is prefixed with KML_HREF_FOLDER,
					// and a KMZ resolves a relative href against the position
					// of the KML document inside the archive - so a document at
					// the root referring to "kml/Antenna.dae" needs an entry of
					// exactly that name. Writing everything flat, as this did,
					// left all eleven model references dangling: Google Earth
					// opened the file and drew the placemarks with no models.
					//
					// That is the same layout the results directory ends up
					// with, and there it is correct, because writeDOMtoFile
					// puts the document in <results>/kml/ and it is moved up to
					// <results>/ afterwards, leaving the models below it. The
					// archive is built before that move, from the folder the
					// document is still sitting in, which is how the two came
					// to disagree. Reproduce the old behavior by naming every
					// entry file.getName(): the .kmz then holds 22 files and
					// shows no antennas.
					String entryName = file.getName().equals(this.theFilename + ".kml")
							? file.getName()
							: JE802KmlGenerator.KML_HREF_FOLDER + file.getName();
					ZipEntry entry = new ZipEntry(entryName);
					// A fixed timestamp, so two runs of the same scenario
					// produce byte-identical archives. Left unset, ZIP records
					// each entry's modification time, which makes the .kmz
					// differ on every run and unusable as golden-master output.
					// Sorting the file list above was the other half of this.
					//
					// setTimeLocal rather than setTime: ZIP stores MS-DOS
					// timestamps, and setTime(long) converts through the
					// default time zone - so the same run on two machines in
					// different zones would produce different bytes. The local
					// variant writes the value as given.
					// Both halves are needed, and the order is load-bearing.
					//
					// setLastModifiedTime pins the Info-ZIP "UT" extended
					// timestamp, which ZipOutputStream writes into every
					// entry header as epoch seconds. setTimeLocal alone left
					// that field derived from the DOS time through the default
					// zone, so the same run in Berlin and in UTC produced .kmz
					// files of identical length differing by exactly 3600 in
					// those four bytes. Found by running the golden master
					// inside the Linux container; reproduced on one machine in
					// seconds with -Duser.timezone.
					//
					// setTimeLocal comes second because it is the one that must
					// win for the MS-DOS field: setLastModifiedTime derives
					// that field from the instant through the default zone,
					// which is the very conversion being avoided.
					entry.setTimeLocal(FIXED_ZIP_ENTRY_TIME);
					zipStream.putNextEntry(entry);
					try (FileInputStream in = new FileInputStream(file)) {
						int len;
						byte[] buf = new byte[1024];
						while ((len = in.read(buf)) > 0) {
							zipStream.write(buf, 0, len);
						}
					}
					zipStream.closeEntry();
				}
			}
		} catch (IOException e) {
			// A half-written .kmz is not openable in Google Earth and gives
			// no clue why, which is the same failure mode as no file at all
			// but harder to diagnose.
			this.error("Could not assemble the KMZ archive.", e);
		}
	}

	public double getTheBaseLatitude() {
		return theBaseLatitude;
	}

	public double getTheBaseLongitude() {
		return theBaseLongitude;
	}
}
