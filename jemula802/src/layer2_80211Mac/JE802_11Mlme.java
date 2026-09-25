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

package layer2_80211Mac;

import java.awt.GraphicsEnvironment;
import java.lang.reflect.InvocationTargetException;
import java.util.Random;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import kernel.JEEvent;
import kernel.JEEventHandler;
import kernel.JEEventScheduler;
import kernel.JETime;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * The MAC's algorithm plugin loader and driver - the extension point for the
 * course's resource-sharing/algorithm-competition assignments. On
 * construction it reads the scenario XML's {@code NameOfAlgorithm} attribute
 * and reflectively instantiates {@code layer2_802Algorithms.<name>} (which
 * must extend {@link JE802_11MacAlgorithm} and expose a
 * {@code (String, JE802_11Mac)} constructor). Once loaded, this class calls
 * the algorithm's {@code compute()} once per {@link #theIterationPeriod} (if
 * {@link #computing_enabled}), and its {@code plot()} if the XML's
 * {@code ShowPlot} attribute is set and there is a display to plot on. An
 * unresolvable {@code NameOfAlgorithm} fails loudly (see the constructor's
 * catch blocks) rather than silently falling back to a no-op algorithm -
 * important for a course where grading depends on which algorithm actually
 * ran.
 *
 * <p><b>How an algorithm changes the PHY rate.</b> Directly, through the MAC:
 * {@code mac.getPhy().setCurrentPhyMode("64QAM34")}, as
 * {@code layer2_802Algorithms.Phymode} does. Not by sending this class an
 * event.
 *
 * <p>That is worth stating because this class used to answer two events,
 * {@code increase_phy_mode_request} and {@code decrease_phy_mode_request},
 * which looked exactly like the intended API and were removed on 2026-09-15.
 * Three things were wrong with them at once, and none was visible from any
 * scenario:
 *
 * <ul>
 *   <li>Nothing in either source tree ever sent them, so both branches were
 *       unreachable.</li>
 *   <li>Had they been reached, they forwarded {@code increase_phy_mode} /
 *       {@code decrease_phy_mode} to a backoff entity - and no handler
 *       anywhere accepted those names, so
 *       {@link JE802_11BackoffEntity#event_handler} would have dropped
 *       straight into its {@code error()} and aborted the run. An API wired
 *       to crash, one hop away from the class that advertised it.</li>
 *   <li>The destination was wrong in the model anyway. A backoff entity is
 *       per access category; the PHY mode is one value per station
 *       ({@code JE802_11Phy.theCurrentPhyMode}). Per-AC rate control is not
 *       something this simulator represents, so the events were heading
 *       somewhere that does not exist. Implementing them would have meant
 *       changing the model, not filling in a gap.</li>
 * </ul>
 *
 * <p>Found by cross-checking every {@code new JEEvent("...")} in the tree
 * against every {@code eventName.equals("...")}: the bus is string-keyed and
 * nothing makes the two sides agree.
 *
 * @author Stefan Mangold
 */
public class JE802_11Mlme extends JEEventHandler {

	/**
	 * Package every scenario-selectable MAC algorithm must live in. The
	 * reflective lookup, the error message and the "where to put your file"
	 * hint all have to agree on it, and they used to say it separately.
	 */
	private static final String ALGORITHM_PACKAGE = "layer2_802Algorithms";

	private List<JE802_11BackoffEntity> theBackoffEntityList;

	private JETime theIterationPeriod;

	private JE802_11MacAlgorithm theAlgorithm;

	private boolean showPlot = false;

	/** The no-display warning for plots is printed once per run, not once per station. */
	private static final AtomicBoolean HEADLESS_PLOT_WARNING_SHOWN = new AtomicBoolean(false);

	public boolean isComputing_enabled() {
		return computing_enabled;
	}

	public void setComputing_enabled(boolean computing_enabled) {
		this.computing_enabled = computing_enabled;
	}

	public void enabledComputing() {
		this.computing_enabled = true;
	}

	public void disableComputing() {
		this.computing_enabled = false;
	}

	private boolean computing_enabled = false;

	/**
	 * What to print when a scenario names a MAC algorithm class that is not
	 * on the classpath.
	 *
	 * <p>Worth its own method for one reason: the previous wording ended
	 * "Check NameOfAlgorithm in the scenario XML", which tells the reader to
	 * edit the scenario. For the most common way to reach this message that
	 * is precisely the wrong move. {@code WNMC_Resource_Sharing.xml} ships
	 * pointing at {@code MYALG}/{@code YOURALG} on purpose - the assignment
	 * is to write that class - so a student hits this on their first run,
	 * before they have written anything, and the old message invited them to
	 * change the one file they were not supposed to touch.
	 *
	 * <p>So both remedies are spelled out, in the order that is right more
	 * often: write the class, or fix the name. The message carries the fully
	 * qualified class the loader looked for, the path to create, and the base
	 * class to extend, because at the moment this fires none of those are on
	 * screen anywhere.
	 *
	 * @param algorithmName the NameOfAlgorithm value that could not be resolved
	 */
	static String missingAlgorithmMessage(final String algorithmName) {
		return "No MAC algorithm class '" + ALGORITHM_PACKAGE + "." + algorithmName
				+ "' on the classpath (NameOfAlgorithm=\"" + algorithmName
				+ "\" in the scenario XML)."
				+ " Either write it - jemula802/src/" + ALGORITHM_PACKAGE + "/"
				+ algorithmName + ".java, extending "
				+ JE802_11MacAlgorithm.class.getName()
				+ " with a public (String, JE802_11Mac) constructor - or point"
				+ " NameOfAlgorithm at an algorithm that already exists.";
	}

	public JE802_11Mlme(JEEventScheduler aScheduler, Random aGenerator, List<JE802_11BackoffEntity> aListofBackoffEntities,
			JE802_11Mac aMac, Node aTopLevelNode) {
		super(aScheduler, aGenerator);

		Element mlmeElem = (Element) aTopLevelNode;
		if (mlmeElem.getNodeName().equals("JE802Mlme")) {
			this.message("XML definition " + mlmeElem.getNodeName() + " found.", 1);
			this.theBackoffEntityList = aListofBackoffEntities;
			this.showPlot = Boolean.valueOf(mlmeElem.getAttribute("ShowPlot"));
			if (this.showPlot && GraphicsEnvironment.isHeadless()) {
				// No display, e.g. in the Docker container: the algorithm's plot
				// window would throw HeadlessException and end the run. The plot
				// only shows the run, so the results are the same without it.
				if (HEADLESS_PLOT_WARNING_SHOWN.compareAndSet(false, true)) {
					this.warning("no display available, so ShowPlot=\"true\" opens no plot windows; the simulation runs as usual");
				}
				this.showPlot = false;
			}
			String algorithmName = mlmeElem.getAttribute("NameOfAlgorithm");
			Class<?> algorithmClass;
			try {
				// Any name starting with "phymode" (e.g. a station-specific
				// variant name in the XML) always resolves to the one shared
				// Phymode class rather than needing an exact class-name match -
				// a deliberate alias, not a typo/fallback.
				if (algorithmName.startsWith("phymode")) {
					algorithmClass = Class.forName(ALGORITHM_PACKAGE + ".Phymode");
				} else {
					algorithmClass = Class.forName(ALGORITHM_PACKAGE + "." + algorithmName);
				}
				this.theAlgorithm = (JE802_11MacAlgorithm) algorithmClass.getConstructor(String.class, JE802_11Mac.class).newInstance(algorithmName,aMac);
			} catch (ClassNotFoundException e) {
				// Used to log a warning and silently substitute a no-op
				// "None" algorithm here - the simulation would then run to
				// completion and produce full, plausible-looking results
				// for an algorithm that was never actually used. For a
				// course whose grading depends on comparing specific
				// algorithms (e.g. the resource-sharing competition), a
				// typo'd or missing NameOfAlgorithm should fail loudly, not
				// quietly change what was being tested.
				this.error(missingAlgorithmMessage(algorithmName));
			} catch (NoClassDefFoundError e) {
				this.error(missingAlgorithmMessage(algorithmName));
			} catch (ReflectiveOperationException | IllegalArgumentException | SecurityException e) {
				// The class was found but could not be constructed: no
				// (String, JE802_11Mac) constructor, a non-public one, or a
				// constructor that threw.
				//
				// These six used to be six separate catch blocks that each
				// called printStackTrace() and fell through, leaving
				// theAlgorithm null. The simulation then ran to completion
				// with no algorithm at all and wrote full, plausible-looking
				// results - the same silent-wrong-answer failure the
				// ClassNotFoundException branch above was already fixed for,
				// just reached by a different route (typically a student's
				// own algorithm class whose constructor signature does not
				// match, or throws).
				//
				// The cause is chained rather than printed: for an
				// InvocationTargetException the wrapper's own trace names
				// only the reflection machinery, while the cause names the
				// line that actually failed.
				this.error("Algorithm class '" + algorithmName + "' could not be instantiated. It needs a"
						+ " public constructor taking (String, JE802_11Mac).",
						e instanceof InvocationTargetException ? e.getCause() : e);
			}

			this.theIterationPeriod = new JETime(Double.valueOf(mlmeElem.getAttribute("ComputingInterval_ms")));

			this.theState = state.idle;
			this.enabledComputing(); // enable computing by default
		} else {
			this.error("MLME undefined in XML scenario file.");
		}
	}

	@Override
	public void event_handler(JEEvent anEvent) {
		JETime now = anEvent.getScheduledTime();
		String anEventName = anEvent.getName();
		// an event arrived
		if (isLoggable(10)) {
			this.message("MLME id " + this.getHandlerId() + " received event " + anEventName, 10);
		}
		if (this.theState == state.idle) {
			if (anEventName.equals("stop_req")) {
				// ignore;
			} else if (anEventName.equals("start_req")) {
				this.theState = state.active;
				this.send(new JEEvent("mobilecomputing_req", this, now.plus(this.theIterationPeriod)));
			} else {
				this.error("undefined event '" + anEventName + "' in state " + this.theState.toString());
			}

		} else if (this.theState == state.active) {

			if (anEventName.equals("start_req")) {
				// ignore
			} else if (anEventName.equals("mobilecomputing_req")) {
				// algorithm is called periodically
				if (computing_enabled) {
					this.theAlgorithm.compute();
					if (this.showPlot) {
						this.theAlgorithm.plot();
					}
					this.send(new JEEvent("mobilecomputing_req", this, now.plus(this.theIterationPeriod)));
				}
			} else if (anEventName.equals("stop_req")) {
				this.theState = state.idle;

			} else {

				this.error("undefined event '" + anEventName + "' in state " + this.theState.toString());
			}
		} else {
			this.error("undefined event handler state.");
		}
	}

	public JE802_11MacAlgorithm getTheAlgorithm() {
		return theAlgorithm;
	}

	public JETime getTheIterationPeriod() {
		return theIterationPeriod;
	}

	public void setTheIterationPeriod(double aPeriod_sec) {
		this.theIterationPeriod = new JETime(aPeriod_sec * 1000);
	}

}
