package gui;

import kernel.JETime;

/**
 * Feeds one run's timeline to several sinks.
 *
 * <p>Exists so that {@code showGui="true"} does not have to mean "window
 * instead of export": with this in front, a run can open the Swing window and
 * write the browser timeline from the same events, and the two cannot
 * disagree about what happened.
 */
public final class JE802TimelineFanout implements JE802TimelineSink {

	private final JE802TimelineSink[] sinks;

	public JE802TimelineFanout(JE802TimelineSink... sinks) {
		this.sinks = sinks.clone();
	}

	@Override
	public int addFrame(JETime aStart, JETime aDur, int aChannel, int aSta, String aLabel, String a2ndLabel,
			String destLabel, int channel) {
		int index = 0;
		for (JE802TimelineSink sink : this.sinks) {
			// The first sink's index is the one returned: callers use it to
			// correct a frame's width later, and that correction is the Swing
			// panel's, so it has to be the Swing panel's index.
			int returned = sink.addFrame(aStart, aDur, aChannel, aSta, aLabel, a2ndLabel, destLabel, channel);
			if (sink == this.sinks[0]) {
				index = returned;
			}
		}
		return index;
	}

	@Override
	public void addBackoff(JETime aStart, JETime aDur, int aSta, int anAC, String aWindow, int aCW,
			JETime aCWTime, int channel) {
		for (JE802TimelineSink sink : this.sinks) {
			sink.addBackoff(aStart, aDur, aSta, anAC, aWindow, aCW, aCWTime, channel);
		}
	}

	@Override
	public void addNav(JETime aStart, JETime aDur, Integer aSta, Integer anAC, int channel) {
		for (JE802TimelineSink sink : this.sinks) {
			sink.addNav(aStart, aDur, aSta, anAC, channel);
		}
	}

	@Override
	public void addText(JETime aTime, Integer aSta, String aText, int channel) {
		for (JE802TimelineSink sink : this.sinks) {
			sink.addText(aTime, aSta, aText, channel);
		}
	}

	@Override
	public void setupStation(int number) {
		for (JE802TimelineSink sink : this.sinks) {
			sink.setupStation(number);
		}
	}
}
