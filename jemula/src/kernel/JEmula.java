/*
 * 
 * This is Jemula.
 *
 *    Copyright (c) Stefan Mangold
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

package kernel;

import java.util.Random;

/** @author Stefan Mangold */
public abstract class JEmula {

	// Messages are shown (see isLoggable/message below) when their own level
	// is >= this threshold, or when verbose=true regardless of level - so
	// HIGHER numbers mean MORE important/always-shown, not more verbose.
	// Call sites across the codebase use roughly: 100 = milestone (sim
	// start/end), 70 = default-visible status, 30/10 = detailed per-event
	// tracing (only shown with verbose=true at the default threshold of 70).
	// There's no single authoritative registry of level meanings - this is
	// the de facto convention inferred from existing call sites.
	private int debuglevel = 70;

	// private static boolean verbose = true; // Pietro
	private static boolean verbose = false;

	private static String messageSelector = "";

	protected JEEventScheduler theUniqueEventScheduler;

	protected Random theUniqueRandomGenerator;

	/**
	 * 
	 */
	public void display_status() {
		this.message("debuglevel: (" + debuglevel + ") verbose: (" + verbose + ")");
	}

	public boolean isVerbose() {
		return verbose;
	}

	public int getDebuglevel() {
		return debuglevel;
	}

	protected void setDebuglevel(int aLevel) {
		this.debuglevel = aLevel;
	}

	/**
	 * Whether a call to {@link #message(String, int)} at this level would
	 * actually print anything, without building the message string first.
	 *
	 * <p>Every hot-path call site (e.g. the MAC layer's per-event logging)
	 * used to build its log line via string concatenation unconditionally,
	 * then hand it to {@code message()} only to have it thrown away >99% of
	 * the time (the default {@code debuglevel} is 70 and {@code verbose} is
	 * off). Guarding a hot call site with
	 * {@code if (isLoggable(level)) message(expensiveString(), level);}
	 * skips that wasted work entirely while producing byte-identical output
	 * when logging *is* enabled - this mirrors the exact condition
	 * {@link #message(String, int)} itself uses below.
	 *
	 * @param aLevel the level the caller intends to log at
	 */
	protected boolean isLoggable(int aLevel) {
		return (aLevel >= debuglevel) || verbose;
	}

	/**
	 * Logs {@code aLine} if {@code aLevel} passes {@link #isLoggable(int)}.
	 *
	 * <p><b>On when to add an {@code isLoggable} guard at the call site.</b>
	 * This method already checks the level itself, so a guard changes nothing
	 * about the output - it only avoids building a string that is about to be
	 * discarded. Whether that is worth the extra two lines depends entirely
	 * on how often the call runs, so the codebase applies a deliberate rule
	 * rather than guarding everything:
	 *
	 * <ul>
	 *   <li><b>Guard it</b> when the call sits on a per-event, per-frame or
	 *       per-receiver path - the MAC's event dispatch, the backoff state
	 *       machine's normal transitions, the medium's inner loops. These run
	 *       millions of times per simulation.</li>
	 *   <li><b>Don't bother</b> for one-time setup messages (XML parsing at
	 *       construction, {@code "definition ... found"}) or for rare error
	 *       and edge-case branches. Guarding those adds noise for no
	 *       measurable gain.</li>
	 * </ul>
	 *
	 * <p>So a file containing both guarded and unguarded calls is normal and
	 * intentional, not an oversight - profiling (JFR, full-scenario run)
	 * shows no string-building method among the hot spots once the per-event
	 * sites are guarded.
	 *
	 * @param aLine  the message; built by the caller, so see the note above
	 * @param aLevel the level to log at, compared against {@code debuglevel}
	 */
	protected void message(String aLine, int aLevel) {
		if (isLoggable(aLevel)) {
			if (aLine.contains(messageSelector)) {
				StringBuilder line = new StringBuilder();
				if (theUniqueEventScheduler != null) {
					line.append(theUniqueEventScheduler.now().toString());
				}
				line.append(" " + this.getClass().getSimpleName());
				line.append(": " + aLine);
				System.out.println(line);
			}
		}
	}

	protected void message(String aMessage) {
		StringBuilder line = new StringBuilder();
		if (theUniqueEventScheduler != null) {
			line.append(theUniqueEventScheduler.now().toString());
		}
		line.append(" " + this.getClass().getSimpleName());
		if (aMessage != null) {
			if (aMessage.contains(messageSelector)) {
				line.append(": " + aMessage);
				System.out.println(line);
			}
		} else {
			line.append(": error - JEmula.message cannot print null pointer.");
			System.err.println(line);
		}
	}

	/** @param aLine */
	protected void warning(String aLine) {
		StringBuilder line = new StringBuilder();
		if (theUniqueEventScheduler != null) {
			line.append(theUniqueEventScheduler.now().toString());
		}
		line.append(" WARNING: ");
		line.append(this.getClass().getSimpleName());
		line.append(": " + aLine);
		System.err.println(line);
	}

	/**
	 * Reports a fatal, unrecoverable simulator error and aborts the run.
	 *
	 * @param aLine description of what went wrong
	 * @throws JEmulaFatalException always — this method never returns normally
	 */
	protected void error(String aLine) {
		// No `new Exception().printStackTrace()` here any more: it printed a
		// throwaway stack trace captured at this line, on top of the
		// JEmulaFatalException thrown below which already carries the real
		// one from the same point. Two traces for one failure, the first of
		// them meaningless, made genuine errors harder to read rather than
		// easier - leftover debugging from before this method threw at all.
		StringBuilder line = new StringBuilder();
		if (theUniqueEventScheduler != null) {
			line.append(theUniqueEventScheduler.now().toString());
		}
		line.append(" error in ");
		line.append(this.getClass().getSimpleName());
		line.append(".java: " + aLine);
		System.err.println(line);
		throw new JEmulaFatalException(line.toString());
	}

	/**
	 * As {@link #error(String)}, but chaining the exception that caused the
	 * failure so its stack trace is not lost.
	 *
	 * <p>Use this instead of {@code printStackTrace()} in a catch block. The
	 * two are not interchangeable: {@code printStackTrace} prints and then
	 * lets execution continue, so the simulator runs on in whatever broken
	 * state the exception left it in and produces output that looks complete.
	 *
	 * @param aLine what the simulator was trying to do
	 * @param cause the exception that stopped it
	 * @throws JEmulaFatalException always — this method never returns normally
	 */
	protected void error(String aLine, Throwable cause) {
		StringBuilder line = new StringBuilder();
		if (theUniqueEventScheduler != null) {
			line.append(theUniqueEventScheduler.now().toString());
		}
		line.append(" error in ");
		line.append(this.getClass().getSimpleName());
		line.append(".java: " + aLine);
		System.err.println(line);
		throw new JEmulaFatalException(line.toString(), cause);
	}

}
