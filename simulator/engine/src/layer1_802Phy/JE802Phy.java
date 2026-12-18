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

package layer1_802Phy;

import emulator.JE802StatEval;
import gui.JE802TimelineSink;

import java.util.List;
import java.util.Map;
import java.util.Random;

import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;

import kernel.JEEvent;
import kernel.JEEventHandler;
import kernel.JEEventScheduler;
import kernel.JETime;
import layer0_medium.JEWirelessMedium;
import layer0_medium.JEWirelessChannel;
import layer2_80211Mac.JE802_11Mac;
import layer2_802Mac.JE802_Mac;

import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Base class for every PHY-layer implementation (e.g. {@code JE802_11Phy}
 * for 802.11). Owns the antenna model, available PHY modes, and mobility;
 * a subclass is responsible for channel access timing (SIFS/slot time),
 * transmit power, and reacting to medium events via
 * {@link kernel.JEEventHandler#event_handler(kernel.JEEvent)}. {@link #theMac}
 * is set after construction via {@code setMac(...)}, not in the constructor -
 * do not reference it during construction (see the antenna-setup code below
 * for why that used to be a real bug).
 */
public abstract class JE802Phy extends JEEventHandler {

  protected JE802_Mac theMac;

  protected List<JE802PhyMode> thePhyModeList;

  protected JE802PhyMode theDefaultPhyMode;

  protected JE802PhyMode theCurrentPhyMode;

  protected final JE802TimelineSink theUniqueGui;

  protected final JEWirelessMedium theUniqueRadioChannel;

  protected JE802Mobility mobility;

  protected boolean useBasicModes;

  protected JETime currentTxEnd = new JETime(-1.0);

  protected JETime currentRxEnd = new JETime(-1.0);

  protected enum state {
    idle, active, active_sync
  }

  protected state theState;

  protected int concurrentRx = 0;

  protected int maxConcurrentRx = 0;

  protected final JE802StatEval statEval;

  protected JEAntenna theAntenna;

  protected int theChannelId;

  protected double theTxPower_dBm;

  protected double theTxPower_mW;

  protected Double theNoiseFloor_dB;

  private final JE802AntennaActivity antennaActivity;

  protected void recordAntennaTransmission(JETime time) {
    antennaActivity.record(time.getTimeMs());
  }

  /** Simulation milliseconds; visibility follows the configured animation sample interval. */
  public String getAntennaActivityJson() {
    return antennaActivity.toJson();
  }

  protected boolean onceTx = false;

  protected double theBusyThreshold_dBm;

  /** Absolute signal-power gate for acquisition, distinct from energy-based CCA. */
  protected double detectionThresholdDbm;

  public double getRxDetectionThresholdDbm() { return detectionThresholdDbm; }

  /** Header timing for receiver-local power histories. */
  public abstract JETime getPLCPPreambleAndHeaderDuration();


  public JE802Phy(JEEventScheduler aScheduler, JE802StatEval statEval, Random aGenerator, JEWirelessMedium aChannel,
      JE802TimelineSink aGui, Node aTopLevelNode) throws XPathExpressionException {

    super(aScheduler, aGenerator);
    this.theUniqueGui = aGui;
    this.theState = state.idle;
    this.theUniqueRadioChannel = aChannel;
    this.statEval = statEval;

    Element phyElem = (Element) aTopLevelNode;
    Element animation = (Element) phyElem.getOwnerDocument().getElementsByTagName("JE802Animation").item(0);
    double animationInterval = animation != null && animation.hasAttribute("trajectoryInterval_ms")
        ? Double.parseDouble(animation.getAttribute("trajectoryInterval_ms")) : 1000;
    antennaActivity = new JE802AntennaActivity(animationInterval, statEval.getEvaluationStarttime().getTimeMs());

    if (phyElem.getTagName().startsWith("JE802") && phyElem.getTagName().endsWith("PHY")) {

      XPath xpath = XPathFactory.newInstance().newXPath();

      String basicModes = phyElem.getAttribute("useBasicModesForCtrl");
      if (basicModes.equals("")) {
        this.useBasicModes = false;
      } else {
        this.useBasicModes = Boolean.valueOf(basicModes);
      }

      this.theCurrentPhyMode = this.theDefaultPhyMode;

      // setup antenna (like specified in XML if "JEAntenna" element
      // exists, uniform/omnidirectional otherwise
      Element antennaElem = (Element) xpath.evaluate("JEAntenna", phyElem, XPathConstants.NODE);
      if (antennaElem != null) {
        double gain = Double.valueOf(antennaElem.getAttribute("gain_dBi"));
        if (gain < 0) {
          this.warning("Antenna gain must be positive, using an omnidirectional antenna instead.");
        }

        String pattern=antennaElem.getAttribute("pattern");
        if(!pattern.isEmpty() && !pattern.equals("legacy") && !pattern.equals("gaussian"))
          throw new IllegalArgumentException("Unknown antenna pattern: "+pattern);
        boolean gaussian=pattern.equals("gaussian") || (pattern.isEmpty() && !antennaElem.hasAttribute("angle_degrees"));
        if(!gaussian && !antennaElem.hasAttribute("angle_degrees"))
          throw new IllegalArgumentException("Legacy antenna pattern requires angle_degrees");
        this.theAntenna = new JEAntenna(Double.valueOf(antennaElem.getAttribute("xDirection")), Double.valueOf(
            antennaElem.getAttribute("yDirection")), Double.valueOf(antennaElem.getAttribute("zDirection")), gain,
            gaussian ? 0 : Double.valueOf(antennaElem.getAttribute("angle_degrees")));
        this.theAntenna.setGaussianPattern(gaussian);
        String antennaTrace=antennaElem.getAttribute("traceFile");
        if(!antennaTrace.isEmpty()) {
          double offset=antennaElem.hasAttribute("traceOffsetTime_ms") ? Double.parseDouble(antennaElem.getAttribute("traceOffsetTime_ms")) : 0;
          this.theAntenna.loadTrace(antennaTrace,offset);
        }
      } else {
        // this.theMac is not set until setMac() is called after construction,
        // so it cannot be included in this message - referencing it here used
        // to NPE unconditionally whenever a scenario omitted the JEAntenna tag.
        this.warning("No JEAntenna XML tag found. Assuming an omnidirectional antenna.");
        this.useOmnidirectionalAntenna();
      }
    } else {
      this.error("Construction of JE802Phy did not receive JE802Phy xml node");
    }
  }

  @Override
  public abstract void event_handler(final JEEvent anEvent);

  /*
   * (non-Javadoc)
   * 
   * @see jemula.kernel.JEEventHandler#event_handler(jemula.kernel.JEEvent)
   */

  public double getCoverageRange_m() {
    return this.theUniqueRadioChannel.getCoverageRange_m();
  }

  /** One-way flight time for MAC reservations and response deadlines. */
  public JETime flightTimeTo(int destination) {
    return theUniqueRadioChannel.flightTimeTo(this, destination);
  }

  /** Whether MAC reservations must account for unequal paths to listeners. */
  public boolean usesTimeOfFlight() {
    return theUniqueRadioChannel.usesTimeOfFlight();
  }

  public JE802Mobility getMobility() {
    return mobility;
  }

  public JE802PhyMode getCurrentPhyMode() {
    return theCurrentPhyMode;
  }

  /**
   * The rate a control frame (CTS, ACK) protecting a data frame sent at
   * {@code aPhyMode} goes out at: the highest <em>basic</em> rate that does
   * not exceed the data rate, so every station that could decode the data
   * can decode the control frame too. With {@code useBasicModesForCtrl}
   * off, control frames simply use the data rate.
   *
   * <p><b>This used to index the mode list by position</b> - {@code get(4)}
   * for 24Mb/s, {@code get(2)} for 12, {@code get(0)} for 6 - keyed off
   * {@code getModeId()} thresholds, while {@code basic="true"} in the
   * scenario XML was parsed, copied, printed by {@code display_status} and
   * asserted by a test, but never read by the simulation. Two sources of
   * truth for one concept, and the authoritative-looking one was the inert
   * one.
   *
   * <p>They agreed only by coincidence of table layout: all 20 shipped
   * scenarios carry the same 802.11a table (6, 9, 12, 18, 24, 36, 48, 54)
   * in the same order, where positions 0/2/4 happen to be exactly the
   * {@code basic="true"} entries. Checked, which is why this rewrite moves
   * no numbers. But a scenario that reordered its modes, dropped one, or
   * marked a different set basic - all things the DTD permits and a student
   * building a scenario might reasonably do - silently sent control frames
   * at whatever rate landed at index 4, with plausible output and no
   * warning. Reading the flag makes the attribute mean what it says.
   */
  /** Beacons use the lowest basic rate, independently of the unicast control-rate switch. */
  public JE802PhyMode getBeaconPhyMode() {
    return thePhyModeList.stream().filter(JE802PhyMode::isBasic)
        .min(java.util.Comparator.comparingInt(JE802PhyMode::getRateMbps))
        .orElseThrow(() -> new IllegalArgumentException("AP beacons require at least one basic PHY mode"));
  }

  public JE802PhyMode getBasicPhyMode(JE802PhyMode aPhyMode) {
    if (!useBasicModes) {
      return aPhyMode;
    }
    return basicModeFor(thePhyModeList, aPhyMode);
  }

  /**
   * The choice itself, as a pure function of the mode table - extracted for
   * the reason the NAV and airtime formulas in {@code JE802_11BackoffEntity}
   * were: as an instance method it needs a whole constructed PHY, which
   * needs a station, a medium and a scenario, so the rule that decides what
   * rate every control frame in the simulation goes out at had nothing
   * exercising it directly.
   *
   * @param modes    the scenario's PHY-mode table, in declaration order
   * @param aPhyMode the rate the data frame being protected is sent at
   */
  static JE802PhyMode basicModeFor(List<JE802PhyMode> modes, JE802PhyMode aPhyMode) {
    JE802PhyMode highestAtOrBelow = null;
    JE802PhyMode lowestBasic = null;
    for (JE802PhyMode candidate : modes) {
      if (!candidate.isBasic()) {
        continue;
      }
      if (lowestBasic == null || candidate.getRateMbps() < lowestBasic.getRateMbps()) {
        lowestBasic = candidate;
      }
      if (candidate.getRateMbps() <= aPhyMode.getRateMbps()
          && (highestAtOrBelow == null
              || candidate.getRateMbps() > highestAtOrBelow.getRateMbps())) {
        highestAtOrBelow = candidate;
      }
    }
    if (highestAtOrBelow != null) {
      return highestAtOrBelow;
    }
    // Every basic rate is faster than the data rate - impossible with a
    // sane basic-rate set, but a scenario can declare one. The slowest
    // basic rate is the best available approximation of "everyone hears
    // this", and matches what the positional version did in its else
    // branch. A mode list with no basic rate at all is rejected when the
    // list is installed, so lowestBasic is only null if that check was
    // bypassed; returning the data rate keeps this a total function.
    return lowestBasic != null ? lowestBasic : aPhyMode;
  }

  protected void setCurrentPhyMode(String aName) {
    this.message("cannot set current phy mode in abstact 802 phy. Use, for example, 802_11 phy instead.");
  }

  public Map<Integer, JEWirelessChannel> getAvailableChannels() {
    return theUniqueRadioChannel.getAvailableChannels();
  }

  public void setThePhyModeList(List<JE802PhyMode> thePhyModeList) {
    this.thePhyModeList = thePhyModeList;
    if (this.theDefaultPhyMode == null) {
      this.theDefaultPhyMode = this.thePhyModeList.get(0);
      this.theCurrentPhyMode = this.theDefaultPhyMode;
    }
  }

  public void setMobility(JE802Mobility mobility) {
    this.mobility = mobility;
  }

  public void setOnceTx(boolean onceTx) {
    this.onceTx = onceTx;
  }

  public boolean isOnceTx() {
    return onceTx;
  }

  /**
   * A stable hash: the handler id, which is assigned once at construction
   * and unique per instance.
   *
   * <p><b>Overriding {@code hashCode} without {@code equals} is deliberate
   * here, not an oversight.</b> Handler ids are unique per instance, so this
   * hash agrees with the inherited identity {@code equals} - the contract
   * holds, since only an object equal to itself needs a matching hash.
   *
   * <p>What it buys is determinism. {@code Object.hashCode()} is an identity
   * hash that varies between JVM runs, so any hash-based collection holding
   * these would iterate in a different order each time - and in this
   * simulator iteration order reaches the random number stream and therefore
   * the published results. A handler id does not vary.
   *
   * <p>So do not "tidy this up" by deleting it, and do not add a
   * value-based {@code equals} without revisiting it: that would make two
   * distinct radios compare equal while still hashing apart from any third.
   */
  @Override
  public int hashCode() {
    return this.getHandlerId();
  }

  public boolean isCcaBusy() {
    double powerLevel_mW = this.theUniqueRadioChannel.getNoisePlusInterference_mW(this);
    boolean busy = powerLevel_mW > this.getBusyThreshold_mW();
    return busy;
  }

  @Override
  public String toString() {
    return this.theChannelId + "/" + this.currentRxEnd + "/" + this.currentTxEnd + super.toString();
  }

  public JEAntenna getAntenna() {
    return theAntenna;
  }

  public void useOmnidirectionalAntenna() {
    this.theAntenna = new JEAntenna(1, 0, 0, 0, 180);
  }

  public double getCurrentTransmitPower_dBm() {
    return theTxPower_dBm;
  }

  public void setCurrentTransmitPower_dBm(double currentTransmitPowerLevel_dBm) {
    if (currentTransmitPowerLevel_dBm != this.theTxPower_dBm) {
      reportPropertyChangeToGui("txPower=" + currentTransmitPowerLevel_dBm + "dBm");
    }
    this.theTxPower_dBm = currentTransmitPowerLevel_dBm;
    this.theTxPower_mW = Math.pow(10,(currentTransmitPowerLevel_dBm) / 10);

  }

  public double getCurrentTransmitPower_mW() {
    return theTxPower_mW;
  }

  public void setCurrentTransmitPower_mW(double currentTransmitPower_mW) {
    if (currentTransmitPower_mW != this.theTxPower_mW) {
      reportPropertyChangeToGui("txPower=" + currentTransmitPower_mW + "mW");
    }
    this.theTxPower_mW = currentTransmitPower_mW;
    this.theTxPower_dBm = 10 * Math.log10(this.theTxPower_mW);
  }

  /**
   * Phase 5 (GUIDE.md item 5b): surfaces an algorithm-driven property change
   * (tx power, PHY mode, ...) on the live GUI timeline as it happens, instead
   * of only being visible in the final result files. Uses the existing
   * timeline's addText note mechanism - additive, no existing capability
   * changed. A no-op whenever there's no GUI (showGui=false, the default for
   * automated/headless runs) or no MAC wired up yet.
   *
   * Recorded directly, on the simulation thread like every other timeline
   * call, so notes keep their place among the frames around them. (It used
   * to be handed to Swing's event thread for the timeline window, which is
   * gone.)
   */
  protected void reportPropertyChangeToGui(String aDescription) {
    if (this.theUniqueGui != null && this.theMac != null) {
      this.theUniqueGui.addText(this.theUniqueEventScheduler.now(), this.theMac.getMacAddress(), aDescription,
          this.getCurrentChannelId());
    }
  }

  public void setMac(JE802_11Mac mac) {
    this.theMac = mac;
  }

  public JE802_Mac getMac() {
    return theMac;
  }

  public int getCurrentChannelId() {
    return this.theChannelId;
  }

  public JEWirelessChannel getCurrentChannel() {
    return this.theUniqueRadioChannel.getAvailableChannels().get(this.theChannelId);
  }

  public void setChannelId(int channel) {
    this.theChannelId = channel;
  }

  public double getNoiseFloor_dB() {
    return this.theNoiseFloor_dB;
  }
  
  protected double getBusyThreshold_mW() {
    return Math.pow(10, this.theBusyThreshold_dBm / 10);
  }




}
