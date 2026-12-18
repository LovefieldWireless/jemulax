package station;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import kernel.JEEvent;
import kernel.JEEventHandler;
import kernel.JEEventScheduler;
import kernel.JETime;
import layer2_80211Mac.JE802_11Mac;
import layer2_80211Mac.JE802_11Mpdu;
import org.junit.jupiter.api.Test;

class JE802SmeBeaconTest {
  static final class Sink extends JEEventHandler {
    final List<JEEvent> events = new ArrayList<>();
    Sink(JEEventScheduler scheduler) { super(scheduler, new Random(1)); }
    @Override public void event_handler(JEEvent event) { events.add(event); }
  }

  @Test void smeOwnsTheFixedTbttGridAndLongBroadcastPayload() throws Exception {
    var scheduler = new JEEventScheduler();
    scheduler.setEmulationEnd(new JETime(3500.0));
    var sink = new Sink(scheduler);
    var mac = mock(JE802_11Mac.class);
    when(mac.getHandlerId()).thenReturn(sink.getHandlerId());
    when(mac.getMacAddress()).thenReturn(66);
    when(mac.getDot11BroadcastAddress()).thenReturn(255);
    var sme = new JE802Sme(scheduler, new Random(2));
    sme.setMac(mac);
    sme.configureBeacons(JE802BeaconConfigTest.element("role='ap' beaconEnabled='true' beaconSize_byte='1500'"));
    scheduler.start();
    assertEquals(4, sink.events.size());
    for (int i = 0; i < 4; i++) {
      var event = sink.events.get(i);
      var beacon = (JE802_11Mpdu) event.getParameterList().get(0);
      assertEquals("beacon_req", event.getName());
      assertEquals(i * 1000, event.getScheduledTime().getTimeMs());
      assertTrue(beacon.isBeacon());
      assertFalse(beacon.isData());
      assertEquals(255, beacon.getDA());
      assertEquals(66, beacon.getSA());
      assertEquals(1500, beacon.getFrameBodySize());
      assertEquals(i, beacon.getSeqNo());
      assertNull(beacon.getPayload());
    }
  }

  @Test void disabledBeaconingHasNoMacCallsOrRandomDraws() throws Exception {
    var scheduler = new JEEventScheduler();
    scheduler.setEmulationEnd(new JETime(10.0));
    var random = mock(Random.class);
    var mac = mock(JE802_11Mac.class);
    var sme = new JE802Sme(scheduler, random);
    sme.setMac(mac);
    sme.configureBeacons(JE802BeaconConfigTest.element("role='ap' beaconEnabled='false'"));
    scheduler.start();
    verifyNoInteractions(mac, random);
  }

  @Test void stopIsExclusiveAndReceptionRemainsInManagement() throws Exception {
    var scheduler = new JEEventScheduler();
    scheduler.setEmulationEnd(new JETime(3000.0));
    var sink = new Sink(scheduler);
    var mac = mock(JE802_11Mac.class);
    when(mac.getHandlerId()).thenReturn(sink.getHandlerId());
    when(mac.getMacAddress()).thenReturn(1);
    when(mac.getDot11BroadcastAddress()).thenReturn(255);
    var sme = new JE802Sme(scheduler, new Random(2));
    sme.setMac(mac);
    sme.configureBeacons(JE802BeaconConfigTest.element("role='ap' beaconEnabled='true' beaconStart_ms='125' beaconStop_ms='2125'"));
    scheduler.start();
    assertEquals(2, sink.events.size());
    var beacon = (JE802_11Mpdu) sink.events.get(0).getParameterList().get(0);
    sme.event_handler(new JEEvent("beacon_received", sme, new JETime(2200.0), new ArrayList<>(List.of(beacon))));
    assertEquals(1, sme.getReceivedBeaconCount());
    assertEquals(2200, sme.getLastBeaconTime(1).getTimeMs());
    assertEquals(2, sink.events.size());
  }
}
