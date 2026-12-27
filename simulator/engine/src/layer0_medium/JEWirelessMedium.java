package layer0_medium;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Random;
import java.util.Set;

import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathExpressionException;
import javax.xml.xpath.XPathFactory;

import kernel.JEEvent;
import kernel.JEEventHandler;
import kernel.JEEventScheduler;
import kernel.JETime;
import kernel.JEmula;
import layer1_802Phy.JE802Phy;
import layer1_802Phy.JE802Ppdu;

import util.Vector3d;
import visualization.JE802KmlGenerator;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Models the shared wireless channel(s): tracks which PHYs are transmitting
 * on which channel, computes path loss/attenuation between every pair of
 * registered PHYs, and derives SINR at each receiver from every concurrently
 * active transmission (including cross-channel interference from adjacent
 * channels via {@link #crossChannelInterference}). Responsibilities are
 * split across three collaborators: this class handles registration/
 * transmission-start/transmission-end events; the inner
 * {@code JE802ChannelEntry} tracks per-channel state (which PHYs are on it,
 * which other channels interfere with it); the inner
 * {@code JE802MediumTxRecord} tracks one in-flight transmission's accumulated
 * interference at each of its receivers. This is a hot path - every event
 * here runs once per transmission per receiver per simulated frame, so
 * changes here should be profiled, not just reasoned about.
 */
public class JEWirelessMedium extends JEEventHandler {

  /**
   * Speed of light used for wavelength calculations.
   *
   * <p>Deliberately the rounded 3E8 m/s the original code hardcoded in three
   * separate places, NOT the exact 299792458 m/s. The difference is only
   * ~0.07%, but every path-loss figure in every scenario is derived from it,
   * so "correcting" it would shift the entire golden-master baseline for no
   * modelling benefit. Named here so the three call sites can't drift apart.
   */
  private static final double SPEED_OF_LIGHT_M_PER_S = 3E8;

  private final Map<Integer, JE802ChannelEntry> theChannels;

  private final Map<Integer, JEWirelessChannel> theAvailableChannels;

  private final double theCoverageRange_m;

  private final double theAttenuationCoeff;

  /**
   * Channel-number separation at which two channels stop interfering, from
   * the scenario's {@code orthogonalChannelDistance}. Every scenario in this
   * tree sets 1, meaning any two distinct channels are fully orthogonal.
   */
  private final double theOrthogonalChannelDistance;

  private final boolean radioEnabled;

  private final List<JE802Phy> allPhys;

  // Lookup table for attenuation factors, indexed [txMacAddress][rxMacAddress].
  //
  // This was a Map<Integer, Map<Integer, Double>>, and profiling (JFR, 3743
  // execution samples over a full WNMC_WiFi_Multistation run) showed that one
  // data structure was the single hottest thing in the simulator:
  // HashMap.getNode alone accounted for ~15% of all self time, and 421 of
  // those 570 samples came from getPathloss() below. Every lookup meant two
  // hash probes plus autoboxing both MAC addresses, on a path that runs once
  // per (receiver x transmission x interfering channel) - i.e. the innermost
  // SINR loop.
  //
  // A dense matrix makes that a pair of array index operations with no
  // boxing and no hashing. MAC addresses are small, dense integers assigned
  // per station, so the matrix stays tiny (N^2 doubles for N stations; the
  // largest scenario here has 37).
  //
  // `hasAttenuation` is tracked separately rather than encoding "absent" as
  // NaN, so a genuinely-NaN pathloss can never be silently reinterpreted as
  // "no link" (or vice versa) - the old map distinguished the two by key
  // presence and that distinction is load-bearing, see getPathloss().
  private double[][] attenuationFactor;

  private boolean[][] hasAttenuation;
  private final Map<Integer,JE802Phy> physByMac=new HashMap<>();
  private boolean hasAntennaTraces;

  // Which stations have completed registerPhy(). Needed to preserve an
  // existing behavior exactly - see the historical note in
  // updateAttenuations() explaining why the skipped reverse write is a
  // no-op rather than a lost entry.
  private boolean[] stationRegistered;


  public JEWirelessMedium(final JEEventScheduler aScheduler,
      final Random aGenerator, final Node aTopLevelNode) {

    super(aScheduler, aGenerator);
    this.theChannels = new HashMap<>();
    this.theAvailableChannels = new HashMap<>();
    attenuationFactor = new double[0][0];
    hasAttenuation = new boolean[0][0];
    stationRegistered = new boolean[0];
    allPhys = new ArrayList<>();
    Element wirelessElem = (Element) aTopLevelNode;
    radioEnabled = !"false".equals(wirelessElem.getAttribute("radioEnabled"));
    timeOfFlight = Boolean.parseBoolean(wirelessElem.getAttribute("timeOfFlight"));
    String model = wirelessElem.getAttribute("receptionModel");
    if (!model.isEmpty() && !model.equals("legacy") && !model.equals("power"))
      throw new IllegalArgumentException("receptionModel must be legacy or power");
    powerReception = model.equals("power");
    recordSpectrum = Boolean.parseBoolean(wirelessElem.getAttribute("recordSpectrum"));
    if (recordSpectrum && !powerReception)
      throw new IllegalArgumentException("recordSpectrum requires receptionModel=power");

    if (!wirelessElem.getAttribute("theCoverageRange_m").isEmpty()) {
      this.warning("Deprecated attribute \"theCoverageRange_m\" found. "
          + "Please change this entry to \"CoverageRange_m\" in your xml scenario description (get rid of the \"the\").");			
    }
    String aCoverageRange_m = wirelessElem.getAttribute("CoverageRange_m");
    if (!aCoverageRange_m.isEmpty()) {
      this.theCoverageRange_m = Integer.valueOf(aCoverageRange_m);
    } else {
      this.warning("missing attribute \"CoverageRange_m\", using default 10m.");
      this.theCoverageRange_m = 10;
    }
    String anAttenuationCoeff = wirelessElem.getAttribute("AttenuationCoeff");
    if (!anAttenuationCoeff.isEmpty()) {
      this.theAttenuationCoeff = Double.valueOf(anAttenuationCoeff);
    } else {
      this.warning("missing attribute \"AttenuationCoeff\", using default 2.");
      this.theAttenuationCoeff = 2.0;
    }
    String anOrthogonalChannelDistance = wirelessElem.getAttribute("orthogonalChannelDistance");
    if (!anOrthogonalChannelDistance.isEmpty()) {
      this.theOrthogonalChannelDistance = Double.valueOf(anOrthogonalChannelDistance);
    } else {
      this.warning("missing attribute \"orthogonalChannelDistance\", using default 1"
          + " (any two distinct channels fully orthogonal).");
      this.theOrthogonalChannelDistance = 1.0;
    }

    if (!wirelessElem.getAttribute("channelBusyThreshold_dBm").isEmpty()) {
      this.warning("Deprecated attribute \"channelBusyThreshold_dBm\" found. "
          + "Please remove this entry from your xml scenario description. "
          + "The threshold is station dependent and defined in each phy separately.");
    }

    // channel noise, deprecated:
    if (!wirelessElem.getAttribute("noiseLevel_dBm").isEmpty()) {
      this.warning("Deprecated attribute \"noiseLevel_dBm\" found. "
          + "Please remove this entry from your xml scenario description. "
          + "The thermal noise is now based on channel bandwidth only.");			
    }

    XPath xpath = XPathFactory.newInstance().newXPath();
    NodeList channelNodeList;
    try {
      channelNodeList = (NodeList) xpath.evaluate("aChannel", wirelessElem, XPathConstants.NODESET);
      if (channelNodeList != null && channelNodeList.getLength() > 0) {
        for (int i = 0; i < channelNodeList.getLength(); i++) {
          Node channelNode = channelNodeList.item(i);
          JEWirelessChannel aNewChannel = new JEWirelessChannel(channelNode);
          this.theAvailableChannels.put(aNewChannel.getChannelNumber(),aNewChannel);
        }
      } else {
        this.error("XML definition JE802WirelessChannels has no child nodes!");
      }
    } catch (XPathExpressionException e) {
      // Matches the else branch just above, which already fails loudly when
      // the node list comes back empty: a medium with no channels is
      // unusable either way, and the two arrived at it inconsistently.
      this.error("Wireless channel definitions could not be read from the scenario XML.", e);
    }
    for (JEWirelessChannel aChannel : this.theAvailableChannels.values()) {
      JE802ChannelEntry entry = new JE802ChannelEntry(
          aChannel.getChannelNumber(),
          aChannel.getDot11CenterFreq_MHz(),
          aChannel.getNoiseLevel_mW(),
          this.theAttenuationCoeff);
      this.theChannels.put(aChannel.getChannelNumber(), entry);
    }
  }

  public boolean isRadioEnabled() { return radioEnabled; }

  @Override
  public void event_handler(final JEEvent anEvent) {
    String eventName = anEvent.getName();
    if (eventName.equals("MEDIUM_TxStart_req")) {
      if (!radioEnabled) this.error("radioEnabled=false: disable all traffic generators for a geometry-only run");
      // Link powers must describe the same moment as flightTimeTo. A satellite moves about 42 km between trace samples.
      if (timeOfFlight || powerReception) for (JE802Phy phy : allPhys) phy.getMobility().followTrackTo(theUniqueEventScheduler.now());
      this.attenuationUpdate(anEvent);
      if (timeOfFlight || powerReception) scheduleSignals(anEvent);
      else this.transmitStart(anEvent);
    } else if (eventName.equals("signal_arrival")) {
      receiveSignal((Signal) anEvent.getParameterList().get(0), true);
    } else if (eventName.equals("signal_departure")) {
      receiveSignal((Signal) anEvent.getParameterList().get(0), false);
    } else if (eventName.equals("tx_end")) {
      this.transmitEnd(anEvent);
    } else if (eventName.equals("channel_switch_req")) {
      this.switchChannel(anEvent);
    } else if (eventName.equals("attenuation_update_req")) {
      this.attenuationUpdate(anEvent);
    } else if (eventName.equals("register_req")) {
      this.registerPhy(anEvent);
    } else {
      this.error("Undefined Event " + eventName + " at WirelessMedium");
    }
  }

  private final boolean timeOfFlight;
  private final boolean powerReception;
  private final boolean recordSpectrum;
  private gui.JE802SpectrumSink spectrumSink;

  /** Whether this run requested the optional receiver energy trace. */
  public boolean isSpectrumRecording() { return recordSpectrum; }

  public void setSpectrumSink(gui.JE802SpectrumSink sink) { spectrumSink = sink; }

  /** Whether acquisition and decoding use receiver-local power selection. */
  public boolean usesPowerReception() { return powerReception; }
  private final Map<JE802Phy, List<Signal>> arrivals = new HashMap<>();

  /** Whether this scenario uses receiver-specific arrival times. */
  public boolean usesTimeOfFlight() {
    return timeOfFlight;
  }

  static JETime propagationDelay(double metres) {
    // JETime's integral constructor takes microseconds.
    return new JETime(Math.round(metres / 299.792458));
  }

  private Vector3d position(JE802Phy phy, JETime time) {
    var mobility = phy.getMobility();
    return new Vector3d(mobility.getXLocation(time), mobility.getYLocation(time), mobility.getZLocation(time));
  }

  /** Sample the slant range at emission. Unknown destinations have no response to wait for. */
  public JETime flightTimeTo(JE802Phy source, int destination) {
    JE802Phy receiver = timeOfFlight ? physByMac.get(destination) : null;
    if (receiver == null) return new JETime(0L);
    JETime now = theUniqueEventScheduler.now();
    return propagationDelay(position(source, now).getDistanceTo(position(receiver, now)));
  }

  // A receiver can still be hearing a frame long after its transmitter finished.
  private static final class Signal {
    final JE802Phy receiver;
    final JE802Ppdu packet;
    final double power;
    final int channel;
    final long emittedAt;
    double peakInterference;
    layer1_802Phy.JE802Reception reception;

    Signal(JE802Phy receiver, JE802Ppdu packet, double power, long emittedAt) {
      this.receiver = receiver;
      this.packet = packet;
      this.power = power;
      this.emittedAt = emittedAt;
      this.channel = receiver.getCurrentChannelId();
    }
  }

  private void scheduleSignals(JEEvent event) {
    JE802Phy tx = (JE802Phy) event.getParameterList().get(0);
    JE802Ppdu packet = (JE802Ppdu) event.getParameterList().get(1);
    int source = tx.getMac().getMacAddress();
    for (JE802Phy rx : allPhys) {
      int destination = rx.getMac().getMacAddress();
      if (rx == tx || !hasAttenuation(source, destination)) continue;
      double factor = crossChannelInterference(tx.getCurrentChannelId(), rx.getCurrentChannelId());
      if (factor <= 0) continue;
      double power = tx.getCurrentTransmitPower_mW() * getPathloss(source, destination) * factor;
      Signal signal = new Signal(rx, packet.clone(), power, event.getScheduledTime().getTime());
      JETime start = event.getScheduledTime().plus(flightTimeTo(tx, destination));
      JETime end = start.plus(packet.getMpdu().getTxTime());
      if (powerReception) {
        signal.reception = new layer1_802Phy.JE802Reception(power, start.getTime(),
                rx.getPLCPPreambleAndHeaderDuration().getTime());
      }
      send(new JEEvent("signal_arrival", this, start, List.of(signal)));
      send(new JEEvent("signal_departure", this, end, List.of(signal)));
    }
  }

  private double receivedPower(JE802Phy rx, Signal exclude) {
    double sum = 0;
    for (Signal signal : arrivals.getOrDefault(rx, List.of())) {
      if (signal != exclude && signal.channel == rx.getCurrentChannelId()) sum += signal.power;
    }
    return sum;
  }

  /** Finish the last constant-power interval before a header-completion callback. */
  public void refreshReceptionEnergy(JE802Phy receiver) {
    long now = theUniqueEventScheduler.now().getTime();
    double noise = theChannels.get(receiver.getCurrentChannelId()).getNoiseLevel_mW()
            * dBToFactor(receiver.getNoiseFloor_dB());
    for (Signal signal : arrivals.getOrDefault(receiver, List.of())) {
      if (signal.reception != null && signal.channel == receiver.getCurrentChannelId()) {
        signal.reception.observeUntil(now, signal.power / (noise + receivedPower(receiver, signal)));
      }
    }
  }

  private record SignalChange(Signal signal, boolean start) { }
  private final java.util.TreeMap<Integer, List<SignalChange>> pendingSignals = new java.util.TreeMap<>();
  private static final java.util.Comparator<Signal> SIGNAL_ORDER =
          java.util.Comparator.comparingInt((Signal signal) -> signal.packet.getMpdu().getSA())
                  .thenComparingLong(signal -> signal.packet.getMpdu().getSeqNo())
                  .thenComparingLong(signal -> signal.emittedAt);

  private void settleSignals() {
    var groups = new ArrayList<>(pendingSignals.values());
    pendingSignals.clear();
    for (var changes : groups) settleReceiverSignals(changes);
  }

  private void settleReceiverSignals(List<SignalChange> changes) {
    JE802Phy receiver = changes.get(0).signal().receiver;
    List<Signal> active = arrivals.computeIfAbsent(receiver, ignored -> new ArrayList<>());
    refreshReceptionEnergy(receiver);
    var ending = changes.stream().filter(change -> !change.start()).map(SignalChange::signal)
            .sorted(SIGNAL_ORDER).collect(java.util.stream.Collectors.toList());
    var ended = new java.util.HashSet<>(ending);
    var completed = new ArrayList<Signal>();
    for (Signal signal : ending) if (active.remove(signal)) completed.add(signal);
    var starting = changes.stream().filter(SignalChange::start).map(SignalChange::signal)
            .filter(signal -> signal.channel == receiver.getCurrentChannelId() && !ended.contains(signal))
            .sorted(SIGNAL_ORDER).collect(java.util.stream.Collectors.toList());
    active.addAll(starting);
    active.sort(SIGNAL_ORDER);
    // Stable ordering also keeps seeded error draws independent of arrival insertion order.
    for (Signal signal : completed) deliverPowerSignal(signal, false);
    for (Signal signal : starting) {
      if (spectrumSink != null) recordSpectrumSignal(signal);
      deliverPowerSignal(signal, true);
    }
  }

  private void recordSpectrumSignal(Signal signal) {
    JETime now = theUniqueEventScheduler.now();
    double duration = Math.min(signal.packet.getMpdu().getTxTime().getTimeMs(),
            theUniqueEventScheduler.getEmulationEnd().minus(now).getTimeMs());
    if (duration <= 0) return;
    var channel = theAvailableChannels.get(signal.channel);
    double noise = channel.getNoiseLevel_mW() * dBToFactor(signal.receiver.getNoiseFloor_dB());
    spectrumSink.addSpectrumSignal(now, new JETime(duration), signal.receiver.getMac().getMacAddress(),
            signal.channel, signal.packet.getMpdu().getSA(), signal.packet.getMpdu().getType().toString(),
            signal.packet.getMpdu().getSeqNo(), signal.power, noise,
            channel.getDot11CenterFreq_MHz(), channel.getDot11FreqBandWidth_MHz());
  }

  private void deliverPowerSignal(Signal signal, boolean start) {
    JE802Phy rx = signal.receiver;
    if (signal.channel != signal.packet.getChannelNumber() || rx.getCurrentChannelId() != signal.channel) return;
    double sinr = receptionSinr(rx, signal.reception);
    JE802Ppdu packet = signal.packet;
    if (!start) {
      double sinrDb = 10 * Math.log10(signal.reception.minimumSinr());
      double probability = packet.getMpdu().getPhyMode().getPacketErrorProb(
              packet.getMpdu().getFrameBodySize() + packet.getMpdu().getHeaderSize(), sinrDb);
      if (probability > 0 && theUniqueRandomGenerator.nextDouble() < probability) packet.jam();
    }
    JETime now = theUniqueEventScheduler.now();
    if (start) send(new JEEvent("MEDIUM_RxStart_ind", rx, now, List.of(packet, signal.reception, sinr)));
    else send(new JEEvent("MEDIUM_RxEnd_ind", rx, now, List.of(packet, signal.reception)));
  }

  /** Instantaneous SINR after the complete set of arrivals at this timestamp is known. */
  public double receptionSinr(JE802Phy receiver, layer1_802Phy.JE802Reception reception) {
    double noise = theChannels.get(receiver.getCurrentChannelId()).getNoiseLevel_mW()
            * dBToFactor(receiver.getNoiseFloor_dB());
    for (Signal signal : arrivals.getOrDefault(receiver, List.of())) {
      if (signal.reception == reception) return signal.power / (noise + receivedPower(receiver, signal));
    }
    return 0;
  }

  private void receiveSignal(Signal signal, boolean start) {
    if (powerReception) {
      pendingSignals.computeIfAbsent(signal.receiver.getMac().getMacAddress(), ignored -> new ArrayList<>())
              .add(new SignalChange(signal, start));
      theUniqueEventScheduler.deferAtCurrentTime(layer1_802Phy.JE802Reception.ENERGY_PHASE, this, this::settleSignals);
      return;
    }
    JE802Phy rx = signal.receiver;
    List<Signal> active = arrivals.computeIfAbsent(rx, ignored -> new ArrayList<>());

    if (start) {
      if (rx.getCurrentChannelId() != signal.channel) return;
      active.add(signal);
      for (Signal other : active) {
        other.peakInterference = Math.max(other.peakInterference, receivedPower(rx, other));
      }
    } else if (!active.remove(signal)) {
      return;
    }
    // Adjacent channels contribute energy but cannot deliver frames.
    if (signal.channel != signal.packet.getChannelNumber() || rx.getCurrentChannelId() != signal.channel) return;
    double noise = theChannels.get(signal.channel).getNoiseLevel_mW();
    if (start) noise *= dBToFactor(rx.getNoiseFloor_dB());
    JE802Ppdu copy = signal.packet.clone();
    double sinr = signal.power / (noise + signal.peakInterference);
    double probability = copy.getMpdu().getPhyMode().getPacketErrorProb(copy.getMpdu().getFrameBodySize(), sinr);
    if (probability > 0 && theUniqueRandomGenerator.nextDouble() < probability) copy.jam();
    JETime now = theUniqueEventScheduler.now();
    if (start) send(new JEEvent("MEDIUM_RxStart_ind", rx, now, List.of(copy)));
    else send(new JEEvent("MEDIUM_RxEnd_ind", rx, now, List.of(copy)));
  }

  // there are two things to do at the start of a transmission,
  // first calculate the interference of all other transmissions for all our
  // receivers. Second, compute the interference introduced by this
  // transmission at all the receivers of the other transmission, also for
  // neighboring channels.
  private void transmitStart(final JEEvent anEvent) {
    JETime now = anEvent.getScheduledTime();
    JE802Ppdu aPpdu = (JE802Ppdu) anEvent.getParameterList().get(1);
    JE802Phy aTxPhy = (JE802Phy) anEvent.getParameterList().get(0);
    // channel on which to transmit
    int channel = aTxPhy.getCurrentChannelId();
    JE802ChannelEntry chan = theChannels.get(channel);
    // register packet transmission
    JE802MediumTxRecord ourTransmission = chan
        .addTransmittingPhy(
            aTxPhy,
            theUniqueEventScheduler.now().plus(
                aPpdu.getMpdu().getTxTime()));
    double txPower_mW = aTxPhy.getCurrentTransmitPower_mW();
    int txMac = aTxPhy.getMac().getMacAddress();

    recordInterferenceAtOngoingTransmissions(chan, aTxPhy);

    List<JE802Phy> channelPhys = chan.getPhyList();
    int size = channelPhys.size();
    for (int i = 0; i < size; i++) {
      JE802Phy rxPhy = channelPhys.get(i);
      // don't receive at own station and also not if too far away
      if (rxPhy != aTxPhy
          && hasAttenuation(txMac, rxPhy.getMac().getMacAddress())) {
        double totalInterference_mW = totalInterferenceAt(rxPhy, aTxPhy, chan);
        double factor = getPathloss(rxPhy.getMac().getMacAddress(), aTxPhy.getMac().getMacAddress());
        ourTransmission.addRxInterference(rxPhy, totalInterference_mW);
        double receptionPower = txPower_mW * factor;
        double SINR = receptionPower / (totalInterference_mW + chan.getNoiseLevel_mW() * this.dBToFactor(rxPhy.getNoiseFloor_dB()));

        // only deliver packet if power to interferenceRatio is bigger than threshold
        JE802Ppdu rxPpdu = aPpdu.clone();
        List<Object> parameterList = new ArrayList<>();

        // jam the packet with a certain probability
        double prob = rxPpdu.getMpdu().getPhyMode().getPacketErrorProb(aPpdu.getMpdu().getFrameBodySize(),SINR);
        if (prob > 0) {
          double rand = theUniqueRandomGenerator.nextDouble();
          if (rand < prob) {
            rxPpdu.jam();
          }
        }
        parameterList.add(rxPpdu);
        this.send(new JEEvent("MEDIUM_RxStart_ind", rxPhy, now,parameterList));
      }
    }
    List<Object> parameterList = new ArrayList<>();
    parameterList.add(aTxPhy);
    parameterList.add(aPpdu);
    this.send(new JEEvent("tx_end", this, now.plus(aPpdu.getMpdu().getTxTime()), parameterList));
  }

  /**
   * Tells every reception already in progress that this new transmission has
   * started interfering with it - at full strength on the same channel, and
   * scaled by channel separation on neighbouring ones.
   *
   * <p>The mirror of {@link #totalInterferenceAt}: that one asks "how much
   * noise does this new receiver already see", this one says "here is one
   * more source of noise for everyone already listening". Both have to happen
   * or interference is only counted in whichever direction the packets
   * happened to arrive.
   */
  private void recordInterferenceAtOngoingTransmissions(final JE802ChannelEntry chan,
      final JE802Phy aTxPhy) {
    // update interference introduced by this transmission at receivers of
    // all other transmissions on neighboring channels
    for (Integer interferingChannel : chan.getInterferingChannels()) {
      JE802ChannelEntry currentChan = theChannels.get(interferingChannel);
      List<JE802MediumTxRecord> otherChannelTransmissions = currentChan
          .getTransmittingPhys();
      double crossChannelInterference = crossChannelInterference(
          interferingChannel, chan.getChannelId());
      for (JE802MediumTxRecord aTransmission : otherChannelTransmissions) {
        aTransmission.addInterference(aTxPhy, crossChannelInterference);
      }
    }

    // update interference introduced by this transmission at receivers of
    // all other transmissions on this channel
    List<JE802MediumTxRecord> otherTransmissions = chan.getTransmittingPhys();
    for (JE802MediumTxRecord aTransmission : otherTransmissions) {
      aTransmission.addInterference(aTxPhy, 1);
    }
  }

  /**
   * Total interference power, in mW, that {@code rxPhy} sees while trying to
   * receive from {@code aTxPhy}: every other concurrent transmission on this
   * channel at full strength, plus those on neighbouring channels scaled by
   * how far apart the channels are.
   *
   * <p>This is the denominator of the SINR, and therefore what decides
   * whether a frame survives. It is O(concurrent transmitters) per receiver
   * per transmission and that is inherent, not accidental - a receiver's SINR
   * genuinely depends on every transmitter it can hear.
   *
   * <p>The own-channel and neighbouring-channel terms are summed in that
   * order, and the neighbours in {@code getInterferingChannels()} order,
   * because floating-point addition is not associative and the golden-master
   * baselines were produced with exactly this sequence.
   */
  private double totalInterferenceAt(final JE802Phy rxPhy, final JE802Phy aTxPhy,
      final JE802ChannelEntry chan) {
    double neighborChannelInterferencemW = 0.0;
    // calculate interference for all neighboring channels
    for (Integer interferingChannel : chan.getInterferingChannels()) {
      JE802ChannelEntry currentChan = theChannels.get(interferingChannel);
      double neighborInterference = this.calcInterference(rxPhy, aTxPhy, currentChan);
      // the neighboring channel interference depends on the distance between channels
      double crossChannelInterference = crossChannelInterference(interferingChannel, chan.getChannelId());
      neighborChannelInterferencemW += neighborInterference * crossChannelInterference;
    }

    // calculate interference of own transmissions on own channel
    double currentChannelInterferencemW = this.calcInterference(rxPhy, aTxPhy, chan);
    return currentChannelInterferencemW + neighborChannelInterferencemW;
  }

  private void transmitEnd(final JEEvent anEvent) {
    JETime now = anEvent.getScheduledTime();
    JE802Ppdu aPpdu = (JE802Ppdu) anEvent.getParameterList().get(1);
    JE802Phy aTxPhy = (JE802Phy) anEvent.getParameterList().get(0);
    JE802ChannelEntry channel = theChannels.get(aTxPhy.getCurrentChannelId());
    JE802MediumTxRecord transmission = channel.removeTransmittingPhy(aTxPhy);

    // create a list of all ongoing transmissions on ownChannel and on interfering channels
    for (Integer neighborChannel : channel.getInterferingChannels()) {
      JE802ChannelEntry neighbor = theChannels.get(neighborChannel);
      List<JE802MediumTxRecord> txOnNeighborChanel = neighbor.getTransmittingPhys();
      double crossChannelInterference = crossChannelInterference(aTxPhy.getCurrentChannelId(), neighborChannel);
      for (JE802MediumTxRecord txNeighbor : txOnNeighborChanel) {
        txNeighbor.decreaseInterference(aTxPhy, crossChannelInterference);
      }
    }
    for (JE802MediumTxRecord ownChannelTx : channel.getTransmittingPhys()) {
      ownChannelTx.decreaseInterference(aTxPhy, 1);
    }

    // deliver packet and indicate whether interference was too high
    for (Integer rxStation : transmission.getRxStations()) {
      double interferenceAtRx = transmission.getMaxInterference(rxStation) + channel.getNoiseLevel_mW(); // TODO: add here rx noise floor
      double attenuationTxRx = getPathloss(aTxPhy.getMac().getMacAddress(), rxStation);
      double powerAtRx = aTxPhy.getCurrentTransmitPower_mW() * attenuationTxRx;
      double SNIR = powerAtRx / interferenceAtRx;      // SINR = Signal to (Noise + Interference) Ratio
      JE802Ppdu aRxPpdu = aPpdu.clone(); // prevent aliasing, otherwise jam signal would be set to one value for all theStations
      double prob = aRxPpdu.getMpdu().getPhyMode().getPacketErrorProb(aPpdu.getMpdu().getFrameBodySize(),SNIR); // jam the packet with a certain probability
      if (prob > 0) {
        double rand = theUniqueRandomGenerator.nextDouble();
        if (rand < prob) {
          aRxPpdu.jam();
        }
      }

      List<Object> parameterList = new ArrayList<>();
      parameterList.add(aRxPpdu);
      JE802Phy rxPhy = null;
      // search for rxPhy
      for (JE802Phy aRxPhy : channel.getPhyList()) {
        if (aRxPhy.getMac().getMacAddress() == rxStation) {
          rxPhy = aRxPhy;
          break;
        }
      }
      // rx Station could have switched the channel during the time a packet is transmitted
      if (rxPhy != null && rxPhy != aTxPhy) {
        this.send(new JEEvent("MEDIUM_RxEnd_ind", rxPhy.getHandlerId(), now, parameterList));
      }
    }
  }

  private void switchChannel(JEEvent anEvent) {
    JE802Phy phy = (JE802Phy) anEvent.getParameterList().get(0);
    Integer from = (Integer) anEvent.getParameterList().get(1);
    Integer to = (Integer) anEvent.getParameterList().get(2);
    JE802ChannelEntry fromEntry = theChannels.get(from);
    fromEntry.removePhy(phy);
    JE802ChannelEntry toEntry = theChannels.get(to);
    toEntry.addPhy(phy);
  }

  private double dBToFactor(final double dB) {
    return Math.pow(10, dB / 10);
  }

  // Friis free-space path loss beyond 1m: attenuation_dB = attenuationCoeff *
  // 10 * log10(lambda / (4*pi*distance)), where attenuationCoeff
  // (this.getAttenuationCoeff(), set once from XML) is the path-loss exponent
  // scaling factor - it directly controls simulated transmission range, not
  // a unitless fudge constant. Within 1m, aPathLossAt1m_dB is used directly
  // instead (the log-distance formula isn't meaningful that close).
  private double calcPathloss(final JE802Phy aSourcePhy, final JE802Phy aDestinationPhy, final double aPathLossAt1m_dB, final double aFrequency_MHz) {

	Vector3d src = aSourcePhy.getMobility().getLocation();
    Vector3d dst = aDestinationPhy.getMobility().getLocation();

    if (aSourcePhy.getMobility().isMobile()) {
      src.setAlt(src.getAlt() + JE802KmlGenerator.theStationSize_m);
    } else {
      src.setAlt(src.getAlt() + JE802KmlGenerator.theAccessPointAntennaSize_m);
    }

    if (aDestinationPhy.getMobility().isMobile()) {
      dst.setAlt(dst.getAlt() + JE802KmlGenerator.theStationSize_m);
    } else {
      dst.setAlt(dst.getAlt() + JE802KmlGenerator.theAccessPointAntennaSize_m);
    }

    Vector3d pathDirection = dst.sub(src).normalize();
    double distance = src.getDistanceTo(dst);

    double anAttenuation_dB;
    if (distance > 1.0) {
      anAttenuation_dB = freeSpacePathLoss_dB(distance, aFrequency_MHz, this.getAttenuationCoeff());
    } else {
      anAttenuation_dB = aPathLossAt1m_dB;
    }
    // compute directional gains - the effect of mobility/heading on antenna
    // orientation is deliberately not modeled (heading passed as 0 below),
    // unlike an earlier version that read it from the mobility trace.
    double srcDirectionalGain_dBi = aSourcePhy.getAntenna().at(theUniqueEventScheduler.now().getTimeMs(),src).getGainIndBForDirection(pathDirection, src.getLat(),src.getLon(), 0);
    double dstDirectionalGain_dBi = aDestinationPhy.getAntenna().at(theUniqueEventScheduler.now().getTimeMs(),dst).getGainIndBForDirection(pathDirection.reflect(), dst.getLat(), dst.getLon(), 0);
    return dBToFactor(anAttenuation_dB + srcDirectionalGain_dBi	+ dstDirectionalGain_dBi);
  }

  public double calcPathloss(final JE802Phy aSourcePhy, final Vector3d dst, JEWirelessChannel aChannel) {
    // compute the path loss from phy to an arbitrary location, used for visualization
    Vector3d src = aSourcePhy.getMobility().getLocation();

    Vector3d pathDirection = dst.sub(src).normalize();

    double distance = src.getDistanceTo(dst);

    double anAttenuation_dB;
    if (distance > 1.0) {
      anAttenuation_dB = freeSpacePathLoss_dB(distance, aChannel.getDot11CenterFreq_MHz(),
          this.getAttenuationCoeff());
    } else {
      // Same formula pinned to exactly one metre. Note this overload gets
      // the arithmetic right; JE802ChannelEntry's thePathlossAt1m_dB now
      // - see the flagged precedence bug there.
      anAttenuation_dB = freeSpacePathLoss_dB(1.0, aChannel.getDot11CenterFreq_MHz(),
          this.getAttenuationCoeff());
    }
    // compute directional gains - "effect of mobility, heading, is removed
    // double srcDirectionalGain_dBi = aSourcePhy.getAntenna().at(theUniqueEventScheduler.now().getTimeMs(),src).getGainIndBForDirection(pathDirection, src.getLat(),src.getLon(), aSourcePhy.getMobility().getTraceHeading());
    double srcDirectionalGain_dBi = aSourcePhy.getAntenna().at(theUniqueEventScheduler.now().getTimeMs(),src).getGainIndBForDirection(pathDirection, src.getLat(),src.getLon(), 0);
    return dBToFactor(anAttenuation_dB + srcDirectionalGain_dBi);

  }

  private double calcInterference(final JE802Phy atPhy, final JE802Phy txPhy, final JE802ChannelEntry chan) {
    // calculates the interference power level in mW at the position of atPhy
    double interferenceSum_mW = 0.0;
    List<JE802MediumTxRecord> physOnChannel = chan.getTransmittingPhys();
    int size = physOnChannel.size();
    for (int i = 0; i < size; i++) { // performance critical...
      JE802MediumTxRecord otherTx = physOnChannel.get(i);
      JE802Phy currentPhy = otherTx.getTxPhy();
      if (currentPhy != txPhy) {
        // first thing, add other transmissions interference to our own interference
        double attenuationFactor = getPathloss(atPhy.getMac().getMacAddress(), currentPhy.getMac().getMacAddress());
        double powerLevelAtcurrentPhy = currentPhy.getCurrentTransmitPower_mW() * attenuationFactor;
        interferenceSum_mW += powerLevelAtcurrentPhy;
      }
    }
    return interferenceSum_mW;
  }

  /**
   * Cross-channel leakage between two channels.
   *
   * <p>This used to consult a precomputed
   * {@code Map<Integer, Map<Integer, Double>>} built in the constructor,
   * added in an earlier performance pass on the reasoning that recomputing
   * a formula in the innermost loop must be slower than a lookup. Profiling
   * says otherwise: the "cached" version costs two hash probes plus
   * autoboxing of both channel numbers, where the formula itself is a
   * subtract, an abs, a max and a divide. The memo table was never measured
   * when it was introduced, and it also caused a real initialization-order
   * NullPointerException at the time (JE802ChannelEntry's constructor
   * consults it while it is still being built).
   *
   * <p>Calling the pure formula directly is faster, removes a field, removes
   * the constructor loop, and removes the ordering hazard outright.
   */
  private double crossChannelInterference(final int a, final int b) {
    return crossChannelInterferenceFactor(a, b, this.theOrthogonalChannelDistance);
  }

  /**
   * Reference path loss at one metre - Friis at {@code d = 1}.
   *
   * <p>This used to be its own expression,
   * {@code coeff * 10 * log10(lambda / 4 * Math.PI)}, which Java evaluates as
   * {@code (lambda/4) * PI} where Friis needs {@code lambda / (4*PI)}. The
   * two differ by a factor of pi^2 - about 9.94dB - and in the direction that
   * *understates* attenuation, so a station one metre away appeared some 20dB
   * louder than physics allows (-20.3dB against Friis's -40.2dB at the
   * attenuation coefficient every scenario uses).
   *
   * <p><b>It is consulted constantly, and correcting it moved every
   * scenario's numbers.</b> An earlier note claimed {@code calcPathloss}
   * reaches it "only when two stations are within one metre of each other,
   * which no scenario puts them", and used that to classify the fix as
   * unreachable and therefore safe. Both halves were wrong. The branch is
   * {@code distance > 1.0}, so it is also taken at {@code distance == 0} -
   * a station's path loss to <em>itself</em>, which the attenuation matrix
   * holds for every station. Instrumenting one run of
   * {@code WNMC_WiFi_Multistation} counted <b>796,629</b> hits, all at
   * distance 0.
   *
   * <p>So this correction required a re-baseline, and got one. Note what the
   * dominant case actually is: "path loss at one metre" standing in for a
   * zero-metre separation is a placeholder whatever number it returns, and
   * neither -20.3dB nor the correct -40.2dB means anything physical for a
   * station receiving its own transmission. Making the formula right is
   * still right; whether the self-pathloss entry should exist at all is a
   * separate modelling question, recorded in
   * {@code _project/notes/correctness-defects-and-fixes.md}.
   *
   * <p>The fix is to delete the second expression rather than repair it:
   * {@link #freeSpacePathLoss_dB} is the same formula, already written with
   * the parenthesisation right, and one of the two copies having been wrong
   * for years is the argument against keeping two copies.
   */
  static double pathLossAt1m_dB(final double frequency_MHz, final double attenuationCoeff) {
    return freeSpacePathLoss_dB(1.0, frequency_MHz, attenuationCoeff);
  }

  /**
   * How much of a transmission on channel {@code a} leaks into channel
   * {@code b}, as a factor in [0,1] (1 = same channel, 0 = far enough apart
   * to be independent).
   *
   * <p>Extracted from the memo-table build loop so the formula itself can be
   * tested directly: it is one of the few pieces of physics in the medium
   * that is pure arithmetic, but reaching it previously required
   * constructing the whole medium from XML.
   *
   * <p>A deliberately crude linear roll-off, not a real spectral mask: two
   * channels {@code orthogonalDistance} apart or more do not interfere at
   * all, and everything closer scales linearly.
   *
   * <p><b>The scale used to be {@code theCoverageRange_m} - a metres
   * quantity standing in for a channel-number separation.</b> An earlier
   * pass recorded that conflation and preserved it under the
   * behaviour-preserving rule. What it did not connect is that the scenario
   * schema already carries the right quantity:
   * {@code <JEWirelessChannels orthogonalChannelDistance="1">} is
   * {@code #REQUIRED} by the DTD, so every scenario in this tree has always
   * declared it - and no code read it. The name says exactly what this
   * parameter is.
   *
   * <p>The two are not close. With {@code CoverageRange_m="50"} and the
   * 802.11 channels every scenario declares, channels 1 and 11 came out
   * 90% interfering - ten channels apart treated as almost the same
   * channel. With the declared value of 1, any two distinct channels are
   * orthogonal, which is the standard simplification and what a reader of
   * the scenario file would expect.
   *
   * <p><b>This moves one scenario's numbers, and the reasoning that said it
   * could not is worth keeping.</b> Every scenario sets
   * {@code channelSwitchingEnabled="false"} and gives every station
   * {@code dot11CurrentChannelNumber="6"}, from which it follows - wrongly -
   * that no transmission ever happens on another channel and every
   * neighbouring-channel list is empty. What that reading misses is
   * {@link layer3_network.JE802HybridChannelManager#broadcastIPPacketAll},
   * which sends route-discovery traffic across <em>every</em> declared
   * channel so that discovery is not confined to the sender's own. In
   * {@code HelloWorld_FourStations_routing}, the one scenario with
   * {@code routingEnabled="true"}, there really are transmissions on
   * channels 1 and 11 - and under the old metres scale they interfered with
   * channel 6 at 90%.
   *
   * <p>Attributed by reverting each edit separately and rerunning that
   * scenario: both reverted matches the baseline, this change alone produces
   * the difference, and the missing-factor fix in
   * {@link #getNoisePlusInterference_mW} alone moves nothing. The baseline
   * was regenerated for it.
   *
   * <p>The result does not depend on reading the attribute's intent
   * precisely. Every scenario declares channels 1, 6 and 11 - the
   * non-overlapping 2.4GHz set, five apart - so a separation scale of 1 (any
   * distinct channel orthogonal) and of 5 (real 802.11 adjacent-channel
   * overlap) give the same answer for this channel set: no interference.
   * Only the metres scale disagreed.
   *
   * @param a                 one channel number
   * @param b                 the other channel number
   * @param orthogonalDistance channel-number separation at which the two
   *                          stop interfering
   */
  static double crossChannelInterferenceFactor(final int a, final int b, final double orthogonalDistance) {
    double separation = Math.max(0, orthogonalDistance - Math.abs(a - b));
    return separation / orthogonalDistance;
  }

  /**
   * Free-space (Friis) path loss in dB for a given distance, before antenna
   * gains are applied. The result is negative (it is an attenuation
   * expressed as a gain).
   *
   * <p><b>{@code attenuationCoeff} is the path-loss exponent, and 2 means
   * true free space.</b> That is worth stating explicitly because the
   * implementation uses {@code 10 * log10(...)} where the textbook Friis
   * equation uses {@code 20 * log10(...)} - the factor of two lives in the
   * coefficient instead. So a coefficient of 2 yields the physically correct
   * 20dB per decade of distance, while 1 would model an implausibly
   * transparent medium at 10dB/decade. Every scenario in this repository
   * sets {@code AttenuationCoeff="2"}; anyone reading 1.0 as "the neutral
   * default" would halve the simulated path loss by accident.
   *
   * <p>Extracted as a static helper purely so it is reachable from a test;
   * the expression is byte-for-byte the one that was inlined in
   * {@link #calcPathloss}. See JEWirelessMediumFormulaTest.
   *
   * @param distance_m     separation between the two stations, in metres;
   *                       callers must use the {@code > 1m} branch only, as
   *                       the log-distance model is meaningless closer in
   * @param frequency_MHz  carrier centre frequency
   * @param attenuationCoeff path-loss exponent (2 = free space)
   */
  static double freeSpacePathLoss_dB(final double distance_m, final double frequency_MHz,
      final double attenuationCoeff) {
    double lambda = SPEED_OF_LIGHT_M_PER_S / (frequency_MHz * 1E6);
    return attenuationCoeff * 10 * Math.log10(lambda / (4 * Math.PI * distance_m));
  }

  private void registerPhy(final JEEvent anEvent) {
    JE802Phy newPhy = (JE802Phy) anEvent.getParameterList().get(0);
    int channel = newPhy.getCurrentChannelId();
    JE802ChannelEntry entry = theChannels.get(channel);
    // Validate here, at the earliest point a PHY joins the medium, rather
    // than letting the null propagate. dot11CurrentChannelNumber comes
    // straight from the scenario XML and is not checked against the
    // <aChannel> list anywhere, so a typo used to surface as a bare
    // NullPointerException - either on the next line, or later and more
    // confusingly inside transmitStart(). Same class of scenario-authoring
    // mistake as the MAC-address range guard below.
    if (entry == null) {
      this.error("station PHY is configured for channel " + channel
          + ", which is not one of the channels this medium declares ("
          + theChannels.keySet() + "). Check dot11CurrentChannelNumber against the "
          + "<aChannel> elements in your scenario XML.");
    }
    // add phy to existing channel
    entry.addPhy(newPhy);
    // compute the pathloss to all other theStations and store in attenuation table
    allPhys.add(newPhy);
    physByMac.put(newPhy.getMac().getMacAddress(),newPhy);
    hasAntennaTraces |= newPhy.getAntenna().hasTrace();
    updateAttenuations(newPhy);
  }

  private void attenuationUpdate(JEEvent anEvent) {
    JE802Phy updatePhy = (JE802Phy) anEvent.getParameterList().get(0);
    // on a location update, we have to update the attenuation table and
    // recalculate the attenuation for the connections to all neighboring
    // theStations
    this.updateAttenuations(updatePhy);
  }

  private void updateAttenuations(JE802Phy newPhy) {
    if (!radioEnabled) return; // No dense radio table or all-pairs work for geometry-only scenes.
    JE802ChannelEntry entry = theChannels.get(newPhy.getCurrentChannelId());
    int newMac = newPhy.getMac().getMacAddress();
    ensureStationCapacity(newMac);
    for (JE802Phy otherPhy : allPhys) {
      int otherMac = otherPhy.getMac().getMacAddress();
      double pathLossFactor = calcPathloss(newPhy, otherPhy, entry.getPathlossAt1m_dB(), entry.getFrequency_MHz());
      // update attenuation from us to other station
      putAttenuation(newMac, otherMac, pathLossFactor);
      // update our attenuation at the other station
      if (stationRegistered[otherMac]) {
        putAttenuation(otherMac, newMac, pathLossFactor);
      }
      // Historical note: this skip was carried here from the map-based
      // implementation, where it was flagged for years as a suspected
      // "silently dropped reverse entry" bug (the old code built a
      // throwaway HashMap, populated it, and never stored it - which looks
      // exactly like an accident).
      //
      // It is NOT a live bug. Proof: registerPhy() appends newPhy to
      // allPhys *before* calling this method, so the only unregistered
      // element this loop can ever encounter is newPhy itself. For that
      // self-iteration, otherMac == newMac, and the forward putAttenuation
      // immediately above has already written that exact cell with that
      // exact value. The skipped write would therefore have been a
      // redundant write of an identical value to an identical cell. No
      // reverse entry is ever actually lost, in either implementation.
      //
      // The skip is kept (rather than "fixed" by always writing) purely so
      // behavior stays bit-identical, and documented here so the next
      // reader doesn't re-flag it a fourth time.
    }
    stationRegistered[newMac] = true;
  }

  // Callers must be prepared for a NaN result (see below) and let it
  // propagate through the SINR calculation rather than treating it as a
  // normal pathloss value - it means "no known link," not "zero loss."
  private double getPathloss(final int sta1, final int sta2) {
    if (hasAttenuation(sta1, sta2)) {
      if(hasAntennaTraces) {
        JE802Phy source=physByMac.get(sta1),destination=physByMac.get(sta2);
        if(source!=null && destination!=null && (source.getAntenna().hasTrace() || destination.getAntenna().hasTrace())) {
          JE802ChannelEntry channel=theChannels.get(source.getCurrentChannelId());
          return calcPathloss(source,destination,channel.getPathlossAt1m_dB(),channel.getFrequency_MHz());
        }
      }
      return attenuationFactor[sta1][sta2];
    }
    // outside of transmission range
    this.warning("returning NaN for pathloss calculation");
    return Double.NaN;
  }

  /**
   * Whether a pathloss between these two stations has been computed - the
   * matrix equivalent of the old {@code neighbors.containsKey(rx)} /
   * {@code neighbors.get(rx) != null} checks.
   *
   * <p>Out-of-range indices answer false rather than throwing. The map
   * version would have thrown a NullPointerException for an unregistered
   * transmitter (it called {@code .get()} straight through a possibly-null
   * inner map); answering "no link known" is strictly safer and reachable
   * only in a case that previously crashed.
   */
  private boolean hasAttenuation(final int sta1, final int sta2) {
    return sta1 >= 0 && sta1 < hasAttenuation.length
        && sta2 >= 0 && sta2 < hasAttenuation[sta1].length
        && hasAttenuation[sta1][sta2];
  }

  private void putAttenuation(final int sta1, final int sta2, final double factor) {
    ensureStationCapacity(Math.max(sta1, sta2));
    attenuationFactor[sta1][sta2] = factor;
    hasAttenuation[sta1][sta2] = true;
  }

  /**
   * Largest MAC address that may be used as a matrix index.
   *
   * <p>Guards a robustness regression the dense matrix would otherwise
   * introduce. A MAC address comes straight from the scenario XML
   * ({@code dot11MACAddress}) and is never range-checked, so it is
   * attacker- (well, typo-) controlled. The previous {@code HashMap}
   * tolerated any {@code int}; an array index does not: a negative value
   * throws {@link ArrayIndexOutOfBoundsException}, and a large one would
   * try to allocate an N^2 matrix (at 100000 that is roughly 80GB, i.e. an
   * OutOfMemoryError rather than a comprehensible message).
   *
   * <p>4096 keeps the worst case at ~134MB while being far above anything
   * a teaching scenario would plausibly use - the largest here has 37
   * stations.
   */
  private static final int MAX_SUPPORTED_MAC_ADDRESS = 4096;

  /** Grows the square attenuation matrix so {@code maxMacAddress} is addressable. */
  private void ensureStationCapacity(final int maxMacAddress) {
    if (maxMacAddress < 0 || maxMacAddress > MAX_SUPPORTED_MAC_ADDRESS) {
      this.error("dot11MACAddress " + maxMacAddress + " is out of the supported range 0.."
          + MAX_SUPPORTED_MAC_ADDRESS + ". Station MAC addresses are used to index the "
          + "attenuation matrix, so they must be small non-negative integers - "
          + "check the dot11MACAddress attributes in your scenario XML.");
      // error() always throws (JEmulaFatalException), so nothing follows.
    }
    int required = maxMacAddress + 1;
    if (required <= attenuationFactor.length) {
      return;
    }
    double[][] grownFactors = new double[required][required];
    boolean[][] grownFlags = new boolean[required][required];
    for (int i = 0; i < attenuationFactor.length; i++) {
      System.arraycopy(attenuationFactor[i], 0, grownFactors[i], 0, attenuationFactor[i].length);
      System.arraycopy(hasAttenuation[i], 0, grownFlags[i], 0, hasAttenuation[i].length);
    }
    attenuationFactor = grownFactors;
    hasAttenuation = grownFlags;
    stationRegistered = java.util.Arrays.copyOf(stationRegistered, required);
  }

  public class JE802ChannelEntry extends JEmula {

    private final List<JE802Phy> phyList;

    private final List<JE802MediumTxRecord> transmittingPhys;

    private final List<Integer> interferingChannels;

    private final int theChannelId;

    private final double thePathlossAt1m_dB;  // reference path loss at 1m distance

    private final double theNoiseLevel_mW;

    private final double theFrequency_MHz;

    public JE802ChannelEntry(final int channel, final double aFrequency_MHz, final double aNoiseLevel_mW, final double anAttenuationCoeff) {
      phyList = new ArrayList<>();
      this.theChannelId = channel;
      interferingChannels = new ArrayList<>();
      transmittingPhys = new ArrayList<>();

      for (JEWirelessChannel chan : theAvailableChannels.values()) {
        if (crossChannelInterference(chan.getChannelNumber(), channel) > 0.0
            && chan.getChannelNumber() != channel) {
          interferingChannels.add(chan.getChannelNumber());
        }
      }
      this.thePathlossAt1m_dB = pathLossAt1m_dB(aFrequency_MHz, anAttenuationCoeff);
      this.theNoiseLevel_mW = aNoiseLevel_mW;
      this.theFrequency_MHz = aFrequency_MHz;
    }

    public double getNoiseLevel_mW() {
      return this.theNoiseLevel_mW;
    }

    public double getFrequency_MHz() {
      return this.theFrequency_MHz;
    }

    public void removePhy(JE802Phy toRemove) {
      phyList.remove(toRemove);
      for (JE802MediumTxRecord rec : transmittingPhys) {
        if (rec.getTxPhy().equals(toRemove)) {
          error("Switching Channel during packet transmission");
        }
      }
    }

    public List<JE802Phy> getPhyList() {
      return phyList;
    }

    public void addPhy(final JE802Phy phy) {
      phyList.add(phy);
      for (JE802MediumTxRecord rec : transmittingPhys) {
        double interference = calcInterference(phy, rec.getTxPhy(), this);
        rec.addRxStation(phy, interference);
      }

    }

    public JE802MediumTxRecord removeTransmittingPhy(final JE802Phy aTxPhy) {
      int size = transmittingPhys.size();
      int index = 0;
      for (int i = 0; i < size; i++) {
        JE802Phy aPhy = transmittingPhys.get(i).getTxPhy();
        if (aPhy.equals(aTxPhy)) {
          index = i;
        }
      }
      return transmittingPhys.remove(index);
    }

    public JE802MediumTxRecord addTransmittingPhy(final JE802Phy txPhy,
        final JETime txEnd) {
      JE802MediumTxRecord txRec = new JE802MediumTxRecord(txPhy, txEnd);
      int txMac = txPhy.getMac().getMacAddress();
      Set<Integer> rxStations = new HashSet<>();
      for (JE802Phy addr : phyList) {
        if (hasAttenuation(txMac, addr.getMac().getMacAddress())) {
          rxStations.add(addr.getMac().getMacAddress());
        }
      }
      txRec.addRxStations(rxStations);
      transmittingPhys.add(txRec);
      return txRec;
    }

    public double getPathlossAt1m_dB() {
      return this.thePathlossAt1m_dB;
    }

    public List<JE802MediumTxRecord> getTransmittingPhys() {
      return this.transmittingPhys;
    }

    public int getChannelId() {
      return this.theChannelId;
    }

    public List<Integer> getInterferingChannels() {
      return this.interferingChannels;
    }

    @Override
    public String toString() {
      return "Channel " + theChannelId + " #Phys" + phyList.size()
      + " #transmittingPhys " + transmittingPhys.size();
    }
  }

  private class JE802MediumTxRecord {

    private final JETime txEnd;

    private final JE802Phy txPhy;

    // READ THIS BEFORE CHANGING HOW RECEIVERS ARE STORED OR ITERATED.
    //
    // getRxStations() below is iterated by getNoisePlusInterference_mW,
    // which draws from theUniqueRandomGenerator once per receiver whose
    // packet-error probability is non-zero. The iteration order therefore
    // decides which random number reaches which station, and so decides
    // simulation output. It is not a presentation detail.
    //
    // That order must be *specified*, not incidental. It used to come from
    // HashMap iteration over Integer keys, which happens to be ascending for
    // small non-negative ints on current JDKs and is guaranteed nowhere: the
    // Java 18 toolchain pin masked it, and a JDK upgrade could silently have
    // shifted every published result with nothing in the output to say so.
    // Worse, the receiver set is built as a HashSet in addTransmittingPhy
    // before it ever gets here, so even insertion order was unspecified -
    // a LinkedHashMap would not have fixed this.
    //
    // The order now lives in rxAddressesAscending, held sorted beside the
    // maps. That is deliberately not the obvious fix: making both maps
    // TreeMaps is simpler and also correct, and it cost +9.7% wall time,
    // because it puts an O(log n) lookup in the per-receiver loop that
    // finding 7 of _project/notes/performance_findings.md calls the inherent
    // hot path. Holding the order separately keeps the lookups O(1) and the
    // iteration specified.
    //
    // So: iterate rxAddressesAscending, never a key set, and keep it sorted
    // whenever a receiver is added. Ascending by station address is also a
    // meaningful order to a reader of the results, not an arbitrary one.
    // current interference at receiverStation
    private final Map<Integer, Double> rxInterference_mW;

    // maximal interference at receiverStation
    private final Map<Integer, Double> rxMaxInterference_mW;

    /**
     * The receiver addresses above, held once in ascending order.
     *
     * <p>This exists so the maps can stay {@link HashMap}s. Every iteration
     * in this class goes through this list, never through a key set, which
     * is what makes the order specified; the maps are then free to be the
     * fastest thing available for the lookups, which is where the time
     * actually goes.
     *
     * <p><b>Measured, not assumed.</b> Both maps were briefly {@code TreeMap}s
     * - correct, and the obvious way to get a specified order - which cost
     * <b>+9.7% wall time</b> on {@code WNMC_WiFi_Multistation} (74.3s against
     * 67.7s, medians of three). That is the O(log n) landing in the
     * per-receiver loop that this file's own notes call the inherent hot
     * path. Holding the order beside the data instead gets both.
     */
    private final List<Integer> rxAddressesAscending = new ArrayList<>();

    public JE802MediumTxRecord(final JE802Phy aPhy, final JETime txEnd) {
      txPhy = aPhy;
      this.txEnd = txEnd;
      rxInterference_mW = new HashMap<>();
      rxMaxInterference_mW = new HashMap<>();
    }

    public void addRxStation(JE802Phy phy, double interference) {
      Integer addr = phy.getMac().getMacAddress();
      if (rxInterference_mW.put(addr, interference) == null) {
        // New receiver: keep the iteration order sorted by inserting at the
        // position binarySearch reports rather than re-sorting the list.
        int at = Collections.binarySearch(rxAddressesAscending, addr);
        rxAddressesAscending.add(at < 0 ? -(at + 1) : at, addr);
      }
      rxMaxInterference_mW.put(addr, interference);
    }

    public void addRxStations(final Set<Integer> keySet) {
      for (Integer addr : keySet) {
        rxInterference_mW.put(addr, Double.valueOf(0.0));
        rxMaxInterference_mW.put(addr, Double.valueOf(0.0));
      }
      // Sorted once here rather than per insertion: the caller hands over the
      // whole receiver set at record construction, and it arrives from a
      // HashSet, so its own order is unspecified and cannot be relied on.
      rxAddressesAscending.clear();
      rxAddressesAscending.addAll(keySet);
      Collections.sort(rxAddressesAscending);
    }

    public double getCurrentInterference(final Integer addr) {
      Double interference = rxInterference_mW.get(addr);
      if (interference != null) {
        return interference;
      } else {
        return 0.0;
      }
    }

    public double getMaxInterference(final Integer addr) {
      Double interference = rxMaxInterference_mW.get(addr);
      if (interference != null) {
        return interference;
      } else {
        return 0.0;
      }
    }

    // update the rx interferences induced by txPhy
    public void addInterference(final JE802Phy aTxPhy,
        final double crossChannelInterference) {
      if (aTxPhy != txPhy) {
        for (Integer rxAddr : rxAddressesAscending) {
          double attenuation = getPathloss(aTxPhy.getMac()
              .getMacAddress(), rxAddr);
          double interferenceAtRx = aTxPhy
              .getCurrentTransmitPower_mW()
              * attenuation
              * crossChannelInterference;
          Double existingInterference = rxInterference_mW.get(rxAddr);
          double newInterference = existingInterference
              + interferenceAtRx;
          rxInterference_mW.put(rxAddr, newInterference);
          Double maxInterference = rxMaxInterference_mW.get(rxAddr);
          if (maxInterference < newInterference) {
            rxMaxInterference_mW.put(rxAddr, newInterference);
          }
        }
      }
    }

    public void addRxInterference(final JE802Phy aRxPhy,
        final double interferencemW) {
      Integer addr = aRxPhy.getMac().getMacAddress();
      Double interference = rxInterference_mW.get(addr);
      Double newInterference = interference + interferencemW;
      rxInterference_mW.put(addr, newInterference);
      Double maxInterference = rxMaxInterference_mW.get(addr);
      if (maxInterference < newInterference) {
        rxMaxInterference_mW.put(addr, newInterference);
      }
    }

    public void decreaseInterference(final JE802Phy aTxPhy,
        final double crossChannelInterference) {
      if (aTxPhy != txPhy) {
        for (Integer rxAddr : rxAddressesAscending) {
          double attenuation = getPathloss(aTxPhy.getMac()
              .getMacAddress(), rxAddr);
          double interferenceAtRx = aTxPhy
              .getCurrentTransmitPower_mW()
              * attenuation
              * crossChannelInterference;
          Double existingInterference = rxInterference_mW.get(rxAddr);
          rxInterference_mW.put(rxAddr, existingInterference
              - interferenceAtRx);
        }
      }
    }

    /** Receiver addresses in ascending order - see {@link #rxAddressesAscending}. */
    public List<Integer> getRxStations() {
      return rxAddressesAscending;
    }

    public JE802Phy getTxPhy() {
      return txPhy;
    }

    @Override
    public String toString() {
      return "TxRecord: " + txPhy + " txEnd: " + txEnd;
    }
  }

  public Map<Integer, JE802ChannelEntry> getChannels() {
    return this.theChannels;
  }

  public double getCoverageRange_m() {
    return this.theCoverageRange_m;
  }

  public double getAttenuationCoeff() {
    return this.theAttenuationCoeff;
  }

  public double getNoisePlusInterference_mW(JE802Phy aPhy) {
    if (timeOfFlight || powerReception) {
      return theChannels.get(aPhy.getCurrentChannelId()).getNoiseLevel_mW() + receivedPower(aPhy, null);
    }
    double neighborChannelInterference = 0.0;
    JE802ChannelEntry channel = theChannels.get(aPhy.getCurrentChannelId());
    if (channel == null) {
      this.error("Channel " + aPhy.getCurrentChannelId() + " not defined in XML");
      return 0.0;
    } else {
      for (Integer interferingChannel : channel.getInterferingChannels()) {
        JE802ChannelEntry entry = theChannels.get(interferingChannel);
        List<JE802MediumTxRecord> neighborTransmissions = entry.getTransmittingPhys();
        // Scaled by channel separation, as in totalInterferenceAt. This
        // factor was missing here: the two methods compute the same physical
        // quantity - power arriving at a receiver from elsewhere - and only
        // one of them applied the receiver's channel filter, so this one
        // counted a neighbouring-channel transmitter at full strength. It
        // feeds CCA (JE802Phy.isChannelBusy) and the noise floor
        // (JE802_11Phy), so the overestimate would have made stations defer
        // to transmissions on channels they are not listening to.
        //
        // Measured as moving nothing: reverting just this line and
        // rerunning HelloWorld_FourStations_routing - the one scenario that
        // does put traffic on other channels, via the hybrid channel
        // manager's broadcast-on-every-channel route discovery - reproduces
        // the baseline exactly. It is still wrong, and it would bite the
        // moment a scenario enabled channel switching.
        double crossChannelInterference = crossChannelInterference(
            interferingChannel, channel.getChannelId());
        for (JE802MediumTxRecord rec : neighborTransmissions) {
          JE802Phy txPhy = rec.getTxPhy();
          double attenuation = getPathloss(aPhy.getMac().getMacAddress(), txPhy.getMac().getMacAddress());
          double interference = txPhy.getCurrentTransmitPower_mW() * attenuation;
          neighborChannelInterference += interference * crossChannelInterference;
        }
      }
      List<JE802MediumTxRecord> ownTransmssions = channel.getTransmittingPhys();
      double ownChannelInterference = 0.0;
      for (JE802MediumTxRecord rec : ownTransmssions) {
        ownChannelInterference += rec.getCurrentInterference(aPhy.getMac().getMacAddress());
        double attenuation = getPathloss(rec.getTxPhy().getMac().getMacAddress(), aPhy.getMac().getMacAddress());
        double rxPower = rec.getTxPhy().getCurrentTransmitPower_mW() * attenuation;
        ownChannelInterference += rxPower;
      }
      return neighborChannelInterference + ownChannelInterference + channel.getNoiseLevel_mW();
    }
  }

  public Map<Integer, JEWirelessChannel> getAvailableChannels() {
    return this.theAvailableChannels;
  }
}
