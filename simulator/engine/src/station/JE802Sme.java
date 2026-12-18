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

package station;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import kernel.JEEvent;
import kernel.JEEventHandler;
import kernel.JEEventScheduler;
import kernel.JETime;
import layer0_medium.JEWirelessChannel;
import layer2_80211Mac.JE802HopInfo;
import layer2_80211Mac.JE802_11Mac;
import layer2_80211Mac.JE802_11Mpdu;

import org.w3c.dom.Element;

/** @author Stefan Mangold */
/**
 * Station Management Entity - the per-station coordinator that sits beside
 * the protocol stack rather than inside it.
 *
 * <p>In 802.11 terms the SME is the entity that talks to every layer's
 * management interface. Here it is the event handler that ties the layers
 * together: it relays delivery requests down from IP toward the MAC
 * ({@code IP_Deliv_req}, {@code packet_forward}, {@code push_back_packet}),
 * receives outcome notifications back up ({@code MSDU_delivered_ind},
 * {@code MSDU_discarded_ind}, {@code empty_queue_ind}), drives channel
 * switching ({@code Channel_Switch_req}), and reports packets leaving the
 * system so the statistics layer can close out their end-to-end delay
 * ({@code packet_exiting_system_ind}).
 *
 * <p>It is also where a scenario's pluggable algorithm runs: the classes in
 * {@code layer2_802Algorithms} are loaded reflectively and driven from here,
 * which is what lets a course assignment change station behavior without
 * touching the engine.
 *
 * <p>Dispatch is a string-comparison chain over event names. That is the
 * convention throughout this codebase's event handlers; an unrecognized name
 * is a fatal error rather than a silent no-op, deliberately, so a typo in a
 * scenario or an algorithm surfaces immediately.
 */
public class JE802Sme extends JEEventHandler {
  // SME = Station Management Entity

  private JE802_11Mac theMac;

  private int ipHandlerId;

  private int channelHandlerId;

  private long seqNo = 0;

  private JE802BeaconConfig beaconConfig;
  private long beaconSequence;
  private final java.util.Map<Integer, JETime> lastBeacons = new java.util.TreeMap<>();
  private long receivedBeacons;

  public JE802Sme(JEEventScheduler aScheduler, Random aGenerator) {
    super(aScheduler, aGenerator);
    this.theState = state.active;
  }

  public void configureBeacons(Element element) {
    beaconConfig = JE802BeaconConfig.read(element);
    if (!beaconConfig.enabled()) return;
    theMac.configureBeaconQueue(element, beaconConfig.contentionWindow());
    send(new JEEvent("beacon_tick", this, new JETime(beaconConfig.startMs())));
  }

  public long getReceivedBeaconCount() { return receivedBeacons; }

  public JETime getLastBeaconTime(int source) { return lastBeacons.get(source); }

  private void beaconTick(JETime now) {
    if (now.getTimeMs() >= beaconConfig.stopMs()) return;
    var frame = new JE802_11Mpdu(getAddress(), theMac.getDot11BroadcastAddress(),
        JE802_11Mpdu.JE80211MpduType.beacon, beaconSequence++, beaconConfig.sizeBytes(),
        24, 0, getHandlerId(), null, now, null);
    send(new JEEvent("beacon_req", theMac, now, new ArrayList<>(List.of(frame))));
    // TBTT stays on the configured grid even if the preceding beacon was delayed.
    JETime next = new JETime(beaconConfig.startMs() + beaconSequence * beaconConfig.intervalMs());
    if (next.getTimeMs() < beaconConfig.stopMs()) send(new JEEvent("beacon_tick", this, next));
  }

  @Override
  public void event_handler(JEEvent anEvent) {
    JETime now = anEvent.getScheduledTime();
    String anEventName = anEvent.getName();

    if (anEventName.equals("beacon_tick")) {
      beaconTick(now);
    } else if (anEventName.equals("beacon_received")) {
      var frame = (JE802_11Mpdu) anEvent.getParameterList().get(0);
      receivedBeacons++;
      lastBeacons.put(frame.getSA(), now);
    } else if (anEventName.equals("packet_forward")) {
    	handlePacketForward(anEvent, now);
    } else if (anEventName.equals("start_req")) {
      // intentionally a no-op: nothing reads or resends parameterlist in this
      // branch, so clearing it here has no observable effect.

    } else if (anEventName.equals("Channel_Switch_req")) {
      Integer switchTo = (Integer) anEvent.getParameterList().get(1);
      this.parameterlist = new ArrayList<>();
      this.parameterlist.add(switchTo);
      this.send(new JEEvent("Channel_Switch_req", this.theMac
          .getHandlerId(), theUniqueEventScheduler.now(),
          this.parameterlist));

    } else if (anEventName.equals("IP_Deliv_req")) {
      anEvent.getParameterList().add(seqNo);
      anEvent.getParameterList().add(this.getHandlerId());
      seqNo++;
      this.send(new JEEvent("MSDUDeliv_req", this.theMac.getHandlerId(),
          now, anEvent.getParameterList()));
    } else if (anEventName.equals("broadcast_sent")) {
      this.send(new JEEvent("broadcast_sent", channelHandlerId, anEvent
          .getScheduledTime(), anEvent.getParameterList()));

    } else if (anEventName.equals("hop_evaluation")) {
    	handleHopEvaluation(anEvent);
    } else if (anEventName.equals("empty_queue_ind")) {
      this.send(new JEEvent("empty_queue_ind", this.ipHandlerId, anEvent
          .getScheduledTime(), anEvent.getParameterList()));

    } else if (anEventName.equals("packet_exiting_system_ind")) {
    	handlePacketExitingSystem(anEvent, now);
    } else if (anEventName.equals("MSDU_discarded_ind")) {
    	handleMsduDiscardedInd(anEvent, now);
    } else if (anEventName.equals("MSDU_delivered_ind")) {
      this.send(new JEEvent("IPPacket_delivered_ind", ipHandlerId, now,
          anEvent.getParameterList()));
    } else if (anEventName.equals("push_back_packet")) {
    	handlePushBackPacket(anEvent, now);
    } else {
      this.error("undefined event '" + anEventName + "' in state "
          + this.theState.toString());
    }
  }

  public int getAddress() {
    return this.theMac.getMacAddress();
  }

  public Integer getChannelsInUse() {
    return this.theMac.getPhy().getCurrentChannelId();
  }

  public List<JEWirelessChannel> getAvailableChannels() {
    List<JEWirelessChannel> availableChannels = new ArrayList<>();
    for (JEWirelessChannel channel : this.theMac.getPhy().getAvailableChannels().values()) {
      if (channel != null) {
        availableChannels.add(channel);
      }
    }
    return availableChannels;
  }

  public void setMac(JE802_11Mac mac) {
    this.theMac = mac;
  }

  public void checkQueueSize(int size) {
    this.theMac.checkQueueSize(size);
  }

  public void setIpHandlerId(int tcpHandlerId) {
    this.ipHandlerId = tcpHandlerId;
  }

  public void setChannelHandlerId(int channelHandlerId) {
    this.channelHandlerId = channelHandlerId;
  }

  @Override
  public String toString() {
    return "Sme at station " + this.getAddress();
  }


	/**
	 * Forwards a packet on behalf of another station - the multi-hop path.
	 */
	private void handlePacketForward(final JEEvent anEvent, final JETime now) {
      JE802_11Mpdu aMpdu = (JE802_11Mpdu) anEvent.getParameterList().get(
          0);
      JE802HopInfo nextHop = aMpdu.getHopAddresses().get(0);
      parameterlist = new ArrayList<>();
      parameterlist.add(nextHop); // Destination Address of MPDU
      parameterlist.add(aMpdu.getAC());
      parameterlist.add(aMpdu.getHopAddresses());
      parameterlist.add(aMpdu.getPayload());
      parameterlist.add(aMpdu.getSeqNo());
      parameterlist.add(aMpdu.getSourceHandler());
      JEEvent groupForwardEvent = new JEEvent("groupForwardEvent",
          this.theMac.getHandlerId(), theUniqueEventScheduler.now(),
          parameterlist);
      this.send(groupForwardEvent);

	}

	/**
	 * Per-hop evaluation sample.
	 */
	private void handleHopEvaluation(final JEEvent anEvent) {
      JE802_11Mpdu aMpdu = (JE802_11Mpdu) anEvent.getParameterList().get(
          0);
      anEvent.getParameterList().set(0, aMpdu.getPayload());
      anEvent.getParameterList().set(2, aMpdu.getSeqNo());
      anEvent.getParameterList().add(this.getAddress());
      this.send(new JEEvent("hop_evaluation", this.ipHandlerId, anEvent
          .getScheduledTime(), anEvent.getParameterList()));

	}

	/**
	 * A packet reached its destination; pass it on for evaluation.
	 */
	private void handlePacketExitingSystem(final JEEvent anEvent, final JETime now) {
      JE802_11Mpdu aMpdu = (JE802_11Mpdu) anEvent.getParameterList().get(
          0);
      anEvent.getParameterList().set(0, aMpdu.getPayload());
      anEvent.getParameterList().add(aMpdu.getSeqNo()); // mac sequence
      // number
      anEvent.getParameterList().add(aMpdu.getSA());
      this.send(new JEEvent("packet_exiting_system_ind",
          this.ipHandlerId, now, anEvent.getParameterList()));

	}

	/**
	 * The MAC gave up on an MSDU. Feeds the routing layer so a broken link
	 * stops being used.
	 */
	private void handleMsduDiscardedInd(final JEEvent anEvent, final JETime now) {
      JE802_11Mpdu aMPDU = (JE802_11Mpdu) anEvent.getParameterList().get(
          0);
      Integer channel = (Integer) anEvent.getParameterList().get(2);
      Integer retries = (Integer) anEvent.getParameterList().get(1);
      this.parameterlist = new ArrayList<>();
      this.parameterlist.add(aMPDU.getPayload());
      this.parameterlist.add(retries);
      this.parameterlist.add(aMPDU.getDA());
      this.parameterlist.add(channel);
      this.send(new JEEvent("IPPacket_discarded_ind", ipHandlerId,
          theUniqueEventScheduler.now(), this.parameterlist));
	}

	/**
	 * A packet the MAC could not send comes back up; re-queue it for a
	 * later attempt rather than dropping it.
	 */
	private void handlePushBackPacket(final JEEvent anEvent, final JETime now) {
      JE802_11Mpdu aMpdu = (JE802_11Mpdu) anEvent.getParameterList().get(
          0);
      Integer channel = (Integer) anEvent.getParameterList().get(1);
      List<Object> params = new ArrayList<>();
      params.add(aMpdu.getPayload());
      params.add(channel);
      params.add(aMpdu.getDA());
      this.send(new JEEvent("push_back_packet", channelHandlerId, now,
          params));
	}

}
