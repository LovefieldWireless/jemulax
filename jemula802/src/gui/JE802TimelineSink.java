package gui;

import kernel.JETime;

/**
 * Everything the simulation tells the timeline about, as an interface.
 *
 * <p>The simulation used to hold a {@link JE802Gui} directly - a
 * {@code JFrame} - which meant the only way to capture a timeline was to open
 * a window, and therefore to have a display. That ruled out headless runs,
 * containers, and any output other than pixels on this machine's screen.
 *
 * <p>The calls are unchanged; only the type they are made through is wider.
 * {@link JE802Gui} draws them, {@link JE802TimelineRecorder} writes them to a
 * file for the browser viewer, and {@link JE802TimelineFanout} does both.
 *
 * <p>Note {@code addLine} is absent on purpose: nothing outside this package
 * calls it, so it stays on the panel rather than widening this contract.
 */
public interface JE802TimelineSink {

	/**
	 * @return an index identifying the frame just added, for later width
	 *         corrections - see {@code JE802GuiTimePanel.changeFrameWidth}.
	 */
	int addFrame(JETime aStart, JETime aDur, int aChannel, int aSta, String aLabel, String a2ndLabel,
			String destLabel, int channel);

	void addBackoff(JETime aStart, JETime aDur, int aSta, int anAC, String aWindow, int aCW, JETime aCWTime,
			int channel);

	void addNav(JETime aStart, JETime aDur, Integer aSta, Integer anAC, int channel);

	void addText(JETime aTime, Integer aSta, String aText, int channel);

	/** Declares a station, in the order its row should appear. */
	void setupStation(int number);
}
