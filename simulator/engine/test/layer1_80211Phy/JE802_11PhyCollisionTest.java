package layer1_80211Phy;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.xml.parsers.DocumentBuilderFactory;
import emulator.JE802StatEval;
import kernel.*;
import layer0_medium.JEWirelessMedium;
import layer1_802Phy.JE802Mobility;
import layer2_80211Mac.JE802_11Mac;
import layer2_80211Mac.JE802_11Mpdu;
import org.junit.jupiter.api.Test;

/** Two overlapping frames are both lost, in whatever order their ends are handled. */
class JE802_11PhyCollisionTest {
    private final JEEventScheduler scheduler = new JEEventScheduler();
    private final JEWirelessMedium medium = mock(JEWirelessMedium.class);

    private JE802_11Phy radio() throws Exception {
        var statistics = mock(JE802StatEval.class);
        when(statistics.getEvaluationStarttime()).thenReturn(new JETime(0.0));
        var xml = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new ByteArrayInputStream((
                "<JE80211PHY channelBusyThreshold_dBm='-82' noiseFloor_dB='5' PLCPHeaderWithoutServiceField_ms='0.004' "
                + "PLCPPreamble_ms='0.016' PLCPServiceField_bit='16' PLCPTail_bit='6' SymbolDuration_ms='0.004'>"
                + "<MIB802.11abgn SIFS='0.016' aSlotTime='0.009' dot11CurrentChannelNumber='6' dot11CurrentTransmitPowerLevel_dBm='20'/>"
                + "<JEAntenna xDirection='0' yDirection='0' zDirection='1' angle_degrees='360' gain_dBi='0'/>"
                + "</JE80211PHY>").getBytes(StandardCharsets.UTF_8))).getDocumentElement();
        return new JE802_11Phy(scheduler, statistics, new Random(1), medium, null, xml);
    }

    /** A running radio whose own events go to handlers that only record them. */
    private JE802_11Phy running(List<JEEvent> toMac) throws Exception {
        scheduler.setEmulationEnd(new JETime(100.0));
        var macEvents = new JEEventHandler(scheduler, new Random(2)) {
            @Override public void event_handler(JEEvent event) { toMac.add(event); }
        };
        var mac = mock(JE802_11Mac.class);
        when(mac.getHandlerId()).thenReturn(macEvents.getHandlerId());
        when(medium.getHandlerId()).thenReturn(new JEEventHandler(scheduler, new Random(3)) {
            @Override public void event_handler(JEEvent event) { }
        }.getHandlerId());
        var radio = radio();
        radio.setMac(mac);
        radio.setMobility(mock(JE802Mobility.class));
        radio.event_handler(new JEEvent("start_req", radio, new JETime(0.0)));
        return radio;
    }

    private static JE802_11Mpdu frame(double duration_ms) {
        var frame = new JE802_11Mpdu();
        frame.setTxTime(new JETime(duration_ms));
        return frame;
    }

    private List<Object> received(double firstStart, double secondStart) throws Exception {
        var toMac = new ArrayList<JEEvent>();
        var radio = running(toMac);
        for (double start : new double[] {firstStart, secondStart}) {
            var packet = List.<Object>of(new JE802_11Ppdu(frame(1.0), 20, 6));
            scheduler.queue_event(new JEEvent("MEDIUM_RxStart_ind", radio, new JETime(start), packet));
            scheduler.queue_event(new JEEvent("MEDIUM_RxEnd_ind", radio, new JETime(start + 1.0), packet));
        }
        scheduler.start();
        var frames = new ArrayList<Object>();
        for (var event : toMac) if (event.getName().equals("PHY_RxEnd_ind")) frames.add(event.getParameterList().get(0));
        return frames;
    }

    @Test void framesThatStartAndEndTogetherAreBothLost() throws Exception {
        assertEquals(Arrays.asList(null, null), received(1.0, 1.0));
    }

    @Test void theFrameAfterACollisionIsReceived() throws Exception {
        var frames = received(1.0, 3.0);
        assertNotNull(frames.get(0));
        assertNotNull(frames.get(1));
    }
}
