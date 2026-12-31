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

/** channelBusyThreshold_dBm applies to the power on the air, whatever the noise figure. */
class JE802_11PhyCarrierSenseTest {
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

    @Test void theChannelIsBusyExactlyAboveTheConfiguredThreshold() throws Exception {
        var radio = radio(); // threshold -82 dBm, noise figure 5 dB
        for (double power_dBm : new double[] {-90, -84, -82.1, -81.9, -70}) {
            when(medium.getNoisePlusInterference_mW(radio)).thenReturn(Math.pow(10, power_dBm / 10));
            assertEquals(power_dBm > -82, radio.isCcaBusy(), power_dBm + " dBm");
        }
    }
}
