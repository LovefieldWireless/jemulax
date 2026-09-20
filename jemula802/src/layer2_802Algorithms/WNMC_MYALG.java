package layer2_802Algorithms;

import plot.JEMultiPlotter;
import layer1_802Phy.JE802PhyMode;
import layer2_80211Mac.JE802_11BackoffEntity;
import layer2_80211Mac.JE802_11Mac;
import layer2_80211Mac.JE802_11MacAlgorithm;

// --------------------- ASSIGNMENT - add your full PID algorithm here:
public class WNMC_MYALG extends JE802_11MacAlgorithm {

	// TODO: you can add private attributes / classes here as needed

	private JE802_11BackoffEntity theBackoffEntityAC01;

	private double theSamplingTime_sec;

	public WNMC_MYALG(String name, JE802_11Mac mac) {
		super(name, mac);
		this.theBackoffEntityAC01 = this.mac.getBackoffEntity(1);
		message("This is station " + this.dot11MACAddress.toString() +". MobComp algorithm: '" + this.algorithmName + "'.", 100);
		// TODO: you can add further initialization here as needed
	}

	@SuppressWarnings("unused")
	@Override
	public void compute() {

		this.mac.getMlme().setTheIterationPeriod(0.1);  // the sampling period in seconds, which is the time between consecutive calls of this method "compute()"
		this.theSamplingTime_sec =  this.mac.getMlme().getTheIterationPeriod().getTimeS(); // this sampling time can only be read after the MLME was constructed.

		this.theSamplingTime_sec = this.theSamplingTime_sec + 0;
		
		// --------------------- View `JE802_11BackoffEntity` for available observations like the next line ---------------------
		// int collisions = this.theBackoffEntityAC01.getTheCollisionCnt();

		// TODO: add your other observations here as needed. 
		JE802PhyMode aCurrentPhyMode = this.mac.getPhy().getCurrentPhyMode();

		// TODO: set PhyMode values based on your algorithm
		// Possible Phy modes: "BPSK12", "BPSK34", "QPSK12", "QPSK34", "16QAM12", "16QAM34", "64QAM23", "64QAM34"
		this.mac.getPhy().setCurrentPhyMode("16QAM34");   // it is possible to change the PhyMode
		this.mac.getPhy().setCurrentTransmitPower_dBm(0); // it is also possible to change the transmission power (please not higher than 0dBm)

		// TODO: set Contention window parameters based on your algorithm
		this.theBackoffEntityAC01.setDot11EDCACWmin(15); // cwmin must be > 0
		this.theBackoffEntityAC01.setDot11EDCAAIFSN(2); // aifsn must be > 0

	}


	@Override
	public void plot() {
		// TODO: change plotter as needed for your PID controller
		if (plotter == null) {
			plotter = new JEMultiPlotter("PID Controller, Station " + this.dot11MACAddress.toString(), "max", "time [s]", "MAC Queue", this.theUniqueEventScheduler.getEmulationEnd().getTimeMs() / 1000.0, true);
			plotter.addSeries("current");
			plotter.display();
		}
		plotter.plot(((Double) theUniqueEventScheduler.now().getTimeMs()).doubleValue() / 1000.0, theBackoffEntityAC01.getQueueSize(), 0);
		plotter.plot(((Double) theUniqueEventScheduler.now().getTimeMs()).doubleValue() / 1000.0, theBackoffEntityAC01.getCurrentQueueSize(), 1);
	}

}
	// --------------------- ASSIGNMENT -------------------------------