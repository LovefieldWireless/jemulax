package layer2_802Algorithms;

import layer2_80211Mac.JE802_11BackoffEntity;
import layer2_80211Mac.JE802_11Mac;
import layer2_80211Mac.JE802_11MacAlgorithm;

/**
 * Example MAC algorithm for the access point of BSS 1.
 *
 * <p><b>This is a template, not production code.</b> Nothing in the
 * repository instantiates it: a scenario selects an algorithm by writing a
 * class name into {@code NameOfAlgorithm}, and no scenario here names any
 * {@code Bss*} class. It exists to be copied as the starting point for a
 * student's own algorithm - which is also why it, {@code Bss2AccessPoint}
 * and {@code Bss3AccessPoint} are near-identical rather than sharing a base
 * class. Each one has to show the whole shape of an algorithm on its own;
 * a five-line subclass of a shared base would demonstrate nothing. See
 * {@code _project/notes/inventory.md} for that decision written out.
 *
 * <p>The commented-out blocks in {@link #compute()} and {@link #plot()} below
 * are <b>deliberate worked examples</b>, not dead code left behind: they show
 * how to read the backoff entity's queue and EDCA parameters, how to change
 * PHY mode and transmit power mid-run, and how to drive a live plotter. That
 * is the API a student needs and would otherwise have to reverse-engineer.
 * They are kept commented rather than active because an algorithm that
 * actually did these things would not be a neutral starting point.
 */
public class Bss1AccessPoint extends JE802_11MacAlgorithm {

	private JE802_11BackoffEntity theBackoffEntity;

	private int theBSS;

	private int step;

	public Bss1AccessPoint(String name, JE802_11Mac aMac) {
		super(name, aMac);
		this.theBSS = 1;
		this.theBackoffEntity = this.mac.getBackoffEntity(theBSS);
		this.step = 0;
	}

	@Override
	public void compute() {
		this.step++;
		message(step + ": AP " + this.theBSS + " with MAC address "
				+ this.dot11MACAddress.toString() + ". Algorithm: '"
				+ this.algorithmName + "'.", 10);

		// int aAIFSN = this.theBackoffEntity.getDot11EDCAAIFSN();
		// int aCWmin = this.theBackoffEntity.getDot11EDCACWmin();
		// int aQueueSize = this.theBackoffEntity.getQueueSize();
		// int aCurrentQueueSize = this.theBackoffEntity.getCurrentQueueSize();
		//
		// double aCurrentTxPower_dBm = this.mac.getPhy()
		// .getCurrentTransmitPower_dBm();
		// JE802PhyMode aCurrentPhyMode = this.mac.getPhy().getCurrentPhyMode();

		//		if (step == 1) {
		//			this.mac.getPhy().setCurrentPhyMode("BPSK12");
		//			this.mac.getPhy().setCurrentTransmitPower_dBm(0);
		//		}
		//		if (step == 50) {
		//			this.mac.getPhy().setCurrentPhyMode("64QAM34");
		//			this.mac.getPhy().setCurrentTransmitPower_dBm(0);
		//		}
		//		if (step == 100) {
		//			this.mac.getPhy().setCurrentPhyMode("64QAM34");
		//			this.mac.getPhy().setCurrentTransmitPower_dBm(30);
		//		}
		//		if (step == 150) {
		//			this.mac.getPhy().setCurrentPhyMode("BPSK12");
		//			this.mac.getPhy().setCurrentTransmitPower_dBm(30);
		//		}
		//		if (step >= 200 && step < 250) {
		//			this.mac.getPhy().setCurrentPhyMode("64QAM34");
		//			this.mac.getPhy().setCurrentTransmitPower_dBm(
		//					this.mac.getPhy().getCurrentTransmitPower_dBm()-0.5);
		//		}
		//		if (step == 250) {
		//			this.mac.getPhy().setCurrentTransmitPower_dBm(0);
		//		}
	}

	@Override
	public void plot() {
		//    if (plotter == null) {
		//      plotter = new JEMultiPlotter("", "TxPower/30dBm",
		//          "emulation time [ms]", "Access Point 1" + "", theUniqueEventScheduler.getEmulationEnd().getTimeMs(), true);
		//      plotter.addSeries("PhyMode/54Mb/s");
		//      plotter.addSeries("queue");
		//      plotter.display();
		//    }
		//    plotter.plot(theUniqueEventScheduler.now().getTimeMs(), this.mac.getPhy().getCurrentTransmitPower_dBm() / 30.0, 0);
		//    plotter.plot(theUniqueEventScheduler.now().getTimeMs(), this.mac.getPhy().getCurrentPhyMode().getRateMbps() / 54.0, 1);
		//    plotter.plot(theUniqueEventScheduler.now().getTimeMs(), 0.01 + (double) this.theBackoffEntity.getCurrentQueueSize() / (double) this.theBackoffEntity.getQueueSize(), 2);
	}
}
