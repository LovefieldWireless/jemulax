package layer0_medium;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import javax.xml.parsers.DocumentBuilderFactory;
import kernel.*;
import layer1_802Phy.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Element;

/** Received power and propagation delay must describe the same place at the same time. */
class JEWirelessMediumMovingLinkTest {
    @TempDir Path temp;

    private static Element xml(String text) throws Exception {
        return DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8))).getDocumentElement();
    }

    private JE802Phy phy(int mac, String mobility) throws Exception {
        var phy = mock(JE802Phy.class, RETURNS_DEEP_STUBS);
        when(phy.getMac().getMacAddress()).thenReturn(mac);
        when(phy.getCurrentChannelId()).thenReturn(6);
        when(phy.getCurrentTransmitPower_mW()).thenReturn(1000.0);
        var place = new JE802Mobility(xml(mobility), 0, 0);
        when(phy.getMobility()).thenReturn(place);
        when(phy.getAntenna()).thenReturn(new JEAntenna(0, 0, 1, 0, 360));
        return phy;
    }

    /** Overhead halfway between two samples 60 s apart: the slant range is then simply the altitude. */
    @Test void powerUsesTheSatellitePositionAtEmissionNotTheLastTraceSample() throws Exception {
        Path trace = temp.resolve("pass.txt");
        Files.writeString(trace, "0 0 -2 550000\n60 0 2 550000\n");
        var scheduler = mock(JEEventScheduler.class);
        var now = new JETime(30000.0);
        when(scheduler.now()).thenReturn(now);
        var medium = new JEWirelessMedium(scheduler, new Random(1), xml("<JEWirelessChannels CoverageRange_m='600000' "
                + "AttenuationCoeff='2' orthogonalChannelDistance='1' timeOfFlight='true' receptionModel='power'>"
                + "<aChannel aChannelNumber='6' dot11CenterFreq_MHz='2437' dot11FreqBandWidth_MHz='22'/></JEWirelessChannels>"));
        var satellite = phy(1, "<JE802Mobility isMobile='true' xLocation='0' yLocation='0' zLocation='0' traceFormat='geographic' "
                + "interpolationInterval_ms='60000' traceFile='" + trace + "'/>");
        var ground = phy(2, "<JE802Mobility isMobile='false' xLocation='0' yLocation='0' zLocation='0' interpolationInterval_ms='1000'/>");
        for (var phy : List.of(satellite, ground))
            medium.event_handler(new JEEvent("register_req", medium, now, List.of(phy)));

        var packet = mock(JE802Ppdu.class, RETURNS_DEEP_STUBS);
        when(packet.clone()).thenReturn(packet);
        when(packet.getMpdu().getTxTime()).thenReturn(new JETime(0.052));
        // Antennas stand 1.7 m above a mobile and 4 m above a fixed position. The medium uses c = 3e8 m/s for loss.
        double metres = 550000 + 1.7 - 4;
        double friis = Math.pow(3e8 / (4 * Math.PI * metres * 2437e6), 2);
        for (var direction : List.of(satellite, ground)) {
            clearInvocations(scheduler);
            medium.event_handler(new JEEvent("MEDIUM_TxStart_req", medium, now, List.of(direction, packet)));
            var arrival = mockingDetails(scheduler).getInvocations().stream().flatMap(call -> Arrays.stream(call.getArguments()))
                    .filter(JEEvent.class::isInstance).map(JEEvent.class::cast)
                    .filter(event -> event.getName().equals("signal_arrival")).findFirst().orElseThrow();
            assertEquals(Math.round(550000 / 299.792458), arrival.getScheduledTime().minus(now).getTime(), "delay");
            Object signal = arrival.getParameterList().get(0);
            var power = signal.getClass().getDeclaredField("power");
            power.setAccessible(true);
            assertEquals(10 * Math.log10(1000 * friis), 10 * Math.log10((double) power.get(signal)), 1e-6, "power in dBm");
        }
    }
}
