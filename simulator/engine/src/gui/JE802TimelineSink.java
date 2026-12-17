package gui;

import kernel.JETime;

/**
 * Everything the simulation tells the timeline about, as an interface.
 *
 * <p>{@link JE802TimelineRecorder} records the calls for the browser
 * timeline in the results page (index.html). The simulation used to hold a Swing window
 * directly, which needed a display; the window is gone.
 */
public interface JE802TimelineSink {

	/** @return an index identifying the frame just added, or -1 when it is not recorded. */
	int addFrame(JETime aStart, JETime aDur, int aChannel, int aSta, String aLabel, String a2ndLabel,
			String destLabel, int channel);

	void addBackoff(JETime aStart, JETime aDur, int aSta, int anAC, String aWindow, int aCW, JETime aCWTime,
			int channel);

	void addNav(JETime aStart, JETime aDur, Integer aSta, Integer anAC, int channel);

	/** Record a TXOP confirmed by an ACK; retain holder and peer as station metadata. */
	default int addTxop(JETime start, JETime duration, int station, int peer, int ac, int channel) {
		return -1;
	}

	/** Update the observed occupied duration, rather than displaying the configured maximum. */
	default void updateTxop(int index, JETime duration) {}

	void addText(JETime aTime, Integer aSta, String aText, int channel);

	/** Declares a station, in the order its row should appear. */
	void setupStation(int number);

	default void setupStation(int number, String name) {
		setupStation(number);
	}
}
