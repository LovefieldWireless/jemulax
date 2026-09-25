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

package emulator;

import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.commons.io.FileDeleteStrategy;
import org.w3c.dom.Document;

import static java.nio.file.StandardCopyOption.REPLACE_EXISTING;

/**
 * Command-line entry point: parses a scenario XML file, builds the model
 * from it, runs the simulation, and copies the results out.
 *
 * <p>The DTD validation installed here is load-bearing rather than
 * decorative. Validation had been switched on with no {@code ErrorHandler}
 * registered, which in SAX means a violation prints a warning to stderr and
 * parsing continues - so a malformed scenario produced a full set of
 * plausible-looking results computed from a half-understood file. The
 * handler below turns that into an abort naming the offending line and
 * column.
 */
public class JE802Starter {

	/**
	 * The scenario this JVM was started with, absolute, or null when the
	 * simulator is driven from a test rather than from main().
	 *
	 * <p>It exists so that code needing a file shipped with the module - the
	 * KML models, so far - can locate it without guessing at the working
	 * directory. The working directory is not a reliable anchor: the course
	 * notebooks run java from the folder holding the notebooks, with the
	 * checkout one level below it, so a path like {@code resources/models}
	 * resolves to nothing. The scenario file, by contrast, is always inside
	 * the module, so walking up from it always arrives.
	 *
	 * <p>One scenario per JVM, set once before anything reads it, which is
	 * what makes a static defensible here rather than merely convenient.
	 */
	private static volatile File theScenarioFile;

	/** Directory of the scenario this JVM was started with, or null. */
	public static File scenarioDirectory() {
		return theScenarioFile == null ? null : theScenarioFile.getParentFile();
	}

	/**
	 * @param args
	 */
	public static void main(String[] args) {
		if (args.length != 1) {
			System.err.println("This is Jemula802. Argument missing. Please provide the XML scenario file.");
			System.err.println("  usage: java -cp <classpath> emulator.JE802Starter <scenario.xml>");
			System.err.println("  e.g.:  java -cp build/install/engine/lib/* emulator.JE802Starter "
					+ "scenarios/examples/HelloWorld_FourStations.xml");
			// Exit non-zero, for the same reason parseDocument() does below on
			// a missing file: a usage error is a failure, and `return` from
			// main() exits 0. Anything driving the simulator by exit code - the
			// golden-master harness, a shell script, CI later - would read
			// "you forgot the argument" as a completely successful run.
			System.exit(1);
		}
		String aScenarioFile = args[0];
		theScenarioFile = new File(aScenarioFile).getAbsoluteFile();
		JE802Control control;
		try {
			control = new JE802Control(parseDocument(aScenarioFile));
			copyFile(aScenarioFile, control.getPath2Results());
			control.emulate(); // run the show (by starting the scheduler)
			control.visualize(); // create google earth animation, if required
		} catch (Throwable t) {
			// Left uncaught this ends only the main thread. An open window (the
			// timeline, an algorithm's plot) keeps the process alive, so a
			// notebook cell would wait with the error already printed, and
			// closing the window would exit with status 0 as if the run had
			// succeeded.
			System.err.print("Exception in thread \"main\" ");
			t.printStackTrace();
			System.exit(1);
			return;
		}
		System.out.println(" This is Jemula802. All done.\n"); // end, all done, shutting down.
		if (aWindowIsOpen()) {
			// An open window keeps the process running, so whatever started it
			// (a notebook cell, a script) keeps waiting until it is closed.
			System.out.println(" A window of this run is still open (the timeline or a plot)."
					+ " Close it to end the run.\n");
		}
	}

	/** Whether a window this run opened (the timeline, an algorithm's plot) is still open. */
	private static boolean aWindowIsOpen() {
		if (GraphicsEnvironment.isHeadless()) {
			return false;
		}
		for (Window window : Window.getWindows()) {
			if (window.isDisplayable()) {
				return true;
			}
		}
		return false;
	}

	private static Document parseDocument(String aScenarioFilename) {
		Document anXMLdoc = null;
		File scenarioFile = new File(aScenarioFilename); // The file to parse
		if (!scenarioFile.exists()) { // the XML scenario file does not exist or is not accessible
			System.err.println(
					"This is Jemula802. Error: could not open the XML scenario file " + scenarioFile);
			// Exit non-zero: this is a failure, and anything driving the
			// simulator by exit code - the golden-master harness, a shell
			// script, CI later - would otherwise read a missing scenario
			// file as a completely successful run.
			System.exit(1);
		}

		System.out.println(" This is Jemula802. Simulating scenario \""
				+ scenarioFile.getName() + "\"...");
		DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
		factory.setValidating(true);
		try {
			DocumentBuilder builder = factory.newDocumentBuilder();
			// Validation was switched on but no ErrorHandler was ever
			// installed. The JDK's default behavior in that case is to print
			// the violation to stderr and CARRY ON - so a typo'd or
			// undeclared attribute in a scenario produced a warning nobody
			// reads, followed by a full run and a complete set of result
			// files computed from a configuration the author did not intend.
			// Silently-wrong numbers are the worst failure mode a teaching
			// simulator can have, and this is the same class of problem as
			// the missing-algorithm bug that was deliberately made fatal
			// earlier in this project.
			//
			// A DTD violation now aborts the run with a pointed message.
			// (It also silences the JDK's own "an org.xml.sax.ErrorHandler
			// was not set" warning, which every run used to emit.)
			builder.setErrorHandler(new org.xml.sax.ErrorHandler() {
				@Override
				public void error(org.xml.sax.SAXParseException e) throws org.xml.sax.SAXException {
					throw new org.xml.sax.SAXException("scenario does not satisfy the DTD at line "
							+ e.getLineNumber() + ", column " + e.getColumnNumber() + ": " + e.getMessage(), e);
				}

				@Override
				public void fatalError(org.xml.sax.SAXParseException e) throws org.xml.sax.SAXException {
					throw new org.xml.sax.SAXException("scenario is not well-formed XML at line "
							+ e.getLineNumber() + ", column " + e.getColumnNumber() + ": " + e.getMessage(), e);
				}

				@Override
				public void warning(org.xml.sax.SAXParseException e) {
					System.err.println(" JE802Starter: XML warning at line " + e.getLineNumber() + ": "
							+ e.getMessage());
				}
			});
			anXMLdoc = builder.parse(scenarioFile);
		} catch (Exception e) {
			// toString() rather than getMessage(): several exception types
			// carry no message at all, and "Error: null" tells a student
			// nothing about a scenario file they now have to debug by eye.
			// toString() always names at least the exception class.
			String detail = (e.getMessage() != null) ? e.getMessage() : e.toString();
			System.err.println("This is Jemula802. Error: " + detail);
		}
		if (anXMLdoc == null) {
			// Exit here rather than returning null. Returning it meant the
			// caller went on to build a JE802Control from a null document and
			// died with a NullPointerException, so a scenario with one bad
			// attribute produced a clear message immediately followed by an
			// unrelated-looking stack trace - burying the actual explanation.
			// The missing-file branch above already exits this way.
			System.err.println("This is Jemula802. The scenario could not be parsed; aborting.");
			System.exit(1);
		}
		return anXMLdoc;
	}

	/**
	 * Recursively copies a directory tree, preserving its structure.
	 *
	 * <p>The target used to be built as
	 * {@code aDestDirectory + separator + source.getFileName()} - only the
	 * final name component - while {@link Files#walk} descends the whole
	 * tree. Any nested layout was therefore flattened into the destination
	 * root, and two files sharing a name in different subdirectories
	 * silently overwrote each other. Latent rather than live: every
	 * directory copied today ({@code resources/models} and friends) happens
	 * to be flat, so the two spellings agree. Relativizing against the
	 * source root makes it correct for a nested one too.
	 */
	public static void copyDir(Path aSrcDirectory, Path aDestDirectory) throws IOException {
		try (java.util.stream.Stream<Path> paths = Files.walk(aSrcDirectory)) {
			paths.forEach(source -> {
				if (source == aSrcDirectory) {
					// do nothing
				} else {
					try {
						Path target = aDestDirectory.resolve(aSrcDirectory.relativize(source));
						if (Files.isDirectory(source)) {
							Files.createDirectories(target);
							return;
						}
						Files.createDirectories(target.getParent());
						if (Files.exists(target)) {
							removeFile(target.toString());
						}
						Files.copy(source, target, REPLACE_EXISTING);
					} catch (IOException e) {
						// Inside a Files.walk lambda, so a checked exception
						// cannot be declared - hence the unchecked wrapper
						// rather than a print. Silently skipping the file
						// left the results directory quietly incomplete,
						// which is worse than not producing one.
						throw new kernel.JEmulaFatalException(
								"Could not copy " + source + " into " + aDestDirectory, e);
					}
				}
			});
		}
	}

	public static void copyFile(String aSourceFile, String aDestDirectory) {
		Path source = Paths.get(aSourceFile);
		Path target = Paths.get(aDestDirectory + File.separator + source.getFileName());

		try {
			if (!Files.exists(Paths.get(aDestDirectory))) {
				Files.createDirectories(Paths.get(aDestDirectory));
			}
			if (!Files.isDirectory(source)) {
				Files.copy(source, target, REPLACE_EXISTING);
			} else {
				if (!Files.exists(target)) {
					Files.createDirectories(target);
				}
				copyDir(source, target);
			}
		} catch (IOException e) {
			// Was catch (Exception), which also swallowed the unchecked
			// failure copyDir now throws and turned it straight back into a
			// print-and-continue.
			throw new kernel.JEmulaFatalException(
					"Cannot copy " + aSourceFile + " to " + aDestDirectory, e);
		}
	}

	public static void removeFile(String sourceFile) {
		File aFile = new File(sourceFile);
		try {
			FileDeleteStrategy.FORCE.delete(aFile);
		} catch (IOException e) {
			// Only reached for a file that exists and refuses to go - locked
			// by another process, or read-only. A missing file is a no-op in
			// FileDeleteStrategy and does not come through here.
			//
			// This aborts, and that is a real trade-off rather than an
			// obviously right answer: the two callers want different things.
			// In copyDir the delete precedes an overwrite that would fail
			// anyway, so naming the obstacle here is strictly better. In
			// JE802EarthVisualization it is post-run cleanup of intermediate
			// KML, where the results are already safely written and aborting
			// costs the user a finished run.
			//
			// Aborting both ways is the choice because a file in the results
			// directory that cannot be deleted means something else is
			// holding it open, which will corrupt the *next* run silently.
			// Better to say so once, loudly, at the end of a run whose output
			// is already on disk.
			throw new kernel.JEmulaFatalException("Could not delete " + sourceFile, e);
		}
	}
}