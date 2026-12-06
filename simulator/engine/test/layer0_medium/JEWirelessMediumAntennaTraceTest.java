package layer0_medium;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.nio.file.*;
import java.util.*;
import javax.xml.parsers.DocumentBuilderFactory;
import kernel.*;
import layer1_802Phy.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import util.Vector3d;

class JEWirelessMediumAntennaTraceTest {
    @TempDir Path temp;
    private JE802Phy phy(int mac,Vector3d position,JEAntenna antenna) {
        var phy=mock(JE802Phy.class,RETURNS_DEEP_STUBS);
        when(phy.getMac().getMacAddress()).thenReturn(mac);
        when(phy.getCurrentChannelId()).thenReturn(6);
        when(phy.getMobility().getLocation()).thenAnswer(a->position.copy());
        when(phy.getAntenna()).thenReturn(antenna);
        return phy;
    }
    @Test void registeredLinkDoesNotKeepCachedGainAfterTraceChanges() throws Exception {
        var scheduler=mock(JEEventScheduler.class);
        when(scheduler.now()).thenReturn(new JETime(0));
        String xml="<JEWirelessChannels CoverageRange_m='600000' AttenuationCoeff='2' orthogonalChannelDistance='1'>"
            +"<aChannel aChannelNumber='6' dot11CenterFreq_MHz='2437' dot11FreqBandWidth_MHz='22'/></JEWirelessChannels>";
        var element=DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8))).getDocumentElement();
        var medium=new JEWirelessMedium(scheduler,new Random(1),element);
        Path trace=temp.resolve("gain.txt");Files.writeString(trace,"0 enu 0 0 -1 0\n1 enu 0 0 -1 10\n");
        var antenna=new JEAntenna(0,0,-1,0,5);antenna.loadTrace(trace.toString(),0);
        var ground=new Vector3d();ground.setLatLong(0,0);
        var sky=ground.copy();sky.setAlt(1000);
        var tx=phy(1,sky,antenna);var rx=phy(2,ground,new JEAntenna(0,0,1,0,180));
        medium.event_handler(new JEEvent("register_req",medium,new JETime(0),List.of(tx)));
        medium.event_handler(new JEEvent("register_req",medium,new JETime(0),List.of(rx)));
        var method=JEWirelessMedium.class.getDeclaredMethod("getPathloss",int.class,int.class);method.setAccessible(true);
        double before=(double)method.invoke(medium,1,2);
        when(scheduler.now()).thenReturn(new JETime(1000.0));
        double after=(double)method.invoke(medium,1,2);
        assertTrue(before>0);assertEquals(10,after/before,1e-8,"A 10 dB gain change must change link power by 10x without another mobility event");
    }
}
