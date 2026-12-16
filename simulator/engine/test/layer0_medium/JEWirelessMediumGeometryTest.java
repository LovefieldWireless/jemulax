package layer0_medium;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.io.StringReader;
import java.util.List;
import java.util.Random;
import javax.xml.parsers.DocumentBuilderFactory;
import kernel.JEEvent;
import kernel.JEEventScheduler;
import kernel.JETime;
import kernel.JEmulaFatalException;
import layer1_802Phy.JE802Phy;
import org.junit.jupiter.api.Test;
import org.xml.sax.InputSource;

class JEWirelessMediumGeometryTest {
    private JEWirelessMedium medium(String extra) throws Exception {
        String xml = "<JEWirelessChannels CoverageRange_m='200' AttenuationCoeff='2' "
                + "orthogonalChannelDistance='1' " + extra + ">"
                + "<aChannel aChannelNumber='6' dot11CenterFreq_MHz='2437' dot11FreqBandWidth_MHz='22'/>"
                + "</JEWirelessChannels>";
        var node = DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new InputSource(new StringReader(xml))).getDocumentElement();
        return new JEWirelessMedium(new JEEventScheduler(), new Random(1), node);
    }

    @Test void radioIsEnabledUnlessExplicitlyDisabled() throws Exception {
        assertTrue(medium("").isRadioEnabled());
        assertFalse(medium("radioEnabled='false'").isRadioEnabled());
    }

    @Test void geometryRegistrationAbove4096DoesNotAllocateAnAttenuationMatrix() throws Exception {
        var medium = medium("radioEnabled='false'");
        for (int address : new int[] {1, 4097, 11160}) {
            var phy = mock(JE802Phy.class, RETURNS_DEEP_STUBS);
            when(phy.getMac().getMacAddress()).thenReturn(address);
            when(phy.getCurrentChannelId()).thenReturn(6);
            medium.event_handler(new JEEvent("register_req", medium, new JETime(0L), List.of(phy)));
            medium.event_handler(new JEEvent("attenuation_update_req", medium, new JETime(0L), List.of(phy)));
        }
        var field = JEWirelessMedium.class.getDeclaredField("attenuationFactor");
        field.setAccessible(true);
        assertEquals(0, ((double[][]) field.get(medium)).length);
    }

    @Test void geometryOnlyModeRejectsTrafficRatherThanPretendingToSimulateRadio() throws Exception {
        var medium = medium("radioEnabled='false'");
        var error = assertThrows(JEmulaFatalException.class, () -> medium.event_handler(
                new JEEvent("MEDIUM_TxStart_req", medium, new JETime(0L))));
        assertTrue(error.getMessage().contains("disable all traffic"));
    }
}
