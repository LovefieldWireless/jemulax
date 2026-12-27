package layer0_medium;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import javax.xml.parsers.DocumentBuilderFactory;
import kernel.*;
import layer1_802Phy.*;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;

/** bitErrorProbabilitiesPerDb has one entry per dB, so it must be read with the SINR in dB. */
class JEWirelessMediumErrorLookupTest {
    private static final double DISTANCE_M = 100;
    private double noise_mW;

    private static Element xml(String text) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8))).getDocumentElement();
    }

    /** Sends one frame of 1 mW over 100 m and returns the receiver's SINR in the error table at its start and end. */
    private List<Double> lookups(boolean timeOfFlight, double noiseFigure_dB) throws Exception {
        var scheduler = new JEEventScheduler();
        scheduler.setEmulationEnd(new JETime(10.0));
        var sink = new JEEventHandler(scheduler, new Random(1)) {
            @Override public void event_handler(JEEvent event) { }
        };
        var medium = new JEWirelessMedium(scheduler, new Random(1), xml("<JEWirelessChannels CoverageRange_m='500' "
                + "AttenuationCoeff='2' orthogonalChannelDistance='1' timeOfFlight='" + timeOfFlight + "'>"
                + "<aChannel aChannelNumber='6' dot11CenterFreq_MHz='2437' dot11FreqBandWidth_MHz='20'/></JEWirelessChannels>"));
        noise_mW = medium.getChannels().get(6).getNoiseLevel_mW();
        var phys = new ArrayList<JE802Phy>();
        for (int mac = 1; mac <= 2; mac++) {
            var phy = mock(JE802Phy.class, RETURNS_DEEP_STUBS);
            when(phy.getMac().getMacAddress()).thenReturn(mac);
            when(phy.getHandlerId()).thenReturn(sink.getHandlerId());
            when(phy.getCurrentChannelId()).thenReturn(6);
            when(phy.getCurrentTransmitPower_mW()).thenReturn(1.0);
            when(phy.getNoiseFloor_dB()).thenReturn(noiseFigure_dB);
            var place = new JE802Mobility(xml("<JE802Mobility isMobile='false' xLocation='" + (mac - 1) * DISTANCE_M
                    + "' yLocation='0' zLocation='0' interpolationInterval_ms='1000'/>"), 0, 0);
            when(phy.getMobility()).thenReturn(place);
            when(phy.getAntenna()).thenReturn(new JEAntenna(0, 0, 1, 0, 360));
            phys.add(phy);
            scheduler.queue_event(new JEEvent("register_req", medium, new JETime(0.0), List.of(phy)));
        }
        var asked = new ArrayList<Double>();
        var packet = mock(JE802Ppdu.class, RETURNS_DEEP_STUBS);
        when(packet.clone()).thenReturn(packet);
        when(packet.getChannelNumber()).thenReturn(6);
        when(packet.getMpdu().getTxTime()).thenReturn(new JETime(0.052));
        when(packet.getMpdu().getPhyMode().getPacketErrorProb(anyInt(), anyDouble())).thenAnswer(call -> {
            asked.add(call.getArgument(1));
            return 0.0;
        });
        scheduler.queue_event(new JEEvent("MEDIUM_TxStart_req", medium, new JETime(1.0), List.of(phys.get(0), packet)));
        scheduler.start();
        // The receiver's lookups are the first and the last. The medium also asks for the sender, and drops that.
        return List.of(asked.get(0), asked.get(asked.size() - 1));
    }

    @Test void theErrorTableIsReadInDecibels() throws Exception {
        double friis_dB = 20 * Math.log10(3e8 / (4 * Math.PI * DISTANCE_M * 2437e6));
        for (boolean timeOfFlight : new boolean[] {false, true})
            for (double asked : lookups(timeOfFlight, 0))
                assertEquals(friis_dB - 10 * Math.log10(noise_mW), asked, 0.001, "time of flight " + timeOfFlight);
    }
}
