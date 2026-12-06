package layer1_802Phy;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import util.Vector3d;

class JEAntennaTraceTest {
    @TempDir Path temp;
    private Path write(String text) throws Exception {Path path=temp.resolve("antenna.txt");Files.writeString(path,text);return path;}
    private Vector3d at(double lat,double lon,double altitude) {var v=new Vector3d();v.setLatLong(lat,lon);v.setAlt(altitude);return v;}

    @Test void commandsHoldNormalizeAndChangeBothDirectionAndGainWithoutMutation() throws Exception {
        var antenna=new JEAntenna(0,0,-1,20,30);
        antenna.loadTrace(write("# commands\n0 enu 0 0 -2 0\n1 enu 0 0 -1 10\n2 enu 1 0 0 6 # turn east\n").toString(),0);
        var origin=at(46,7,550000);
        var initial=antenna.at(999,origin);var changed=antenna.at(1000,origin);
        assertEquals(0,initial.getGain_dBi());assertEquals(10,changed.getGain_dBi());
        assertTrue(changed.getGainLowAsFactor()<initial.getGainLowAsFactor());
        assertEquals(1,antenna.at(2000,origin).getDirection().getX(),1e-12);
        assertEquals(-1,initial.getDirection().getZ(),1e-12);
        assertEquals(20,antenna.getGain_dBi(),"Queries must not mutate the configured antenna");
        assertEquals(0,antenna.at(0,origin).getGain_dBi(),"Out-of-order snapshot queries remain deterministic");
        var axis=changed.getDirectionForLatLon(origin.getLat(),origin.getLon(),0);
        assertEquals(10,changed.getGainIndBForDirection(axis,origin.getLat(),origin.getLon(),0),1e-8);
    }

    @Test void targetCommandKeepsPointingAtGroundAsStationMoves() throws Exception {
        var antenna=new JEAntenna(0,0,-1,20,5);
        antenna.loadTrace(write("0 target 7.4781694 46.8867944 0 20\n").toString(),0);
        var target=at(46.8867944,7.4781694,0);
        for(double lat:new double[]{45,46.8867944,48}) {
            var origin=at(lat,7.4781694,550000);
            var sample=antenna.at(1234,origin);
            var actual=sample.getDirectionForLatLon(origin.getLat(),origin.getLon(),0);
            var expected=target.sub(origin).normalize();
            assertTrue(actual.sub(expected).getLength()<1e-12);
            assertEquals(20,sample.getGainIndBForDirection(expected,origin.getLat(),origin.getLon(),0),1e-8);
        }
    }

    @Test void offsetsEndpointsAndStaticAntennasArePreserved() throws Exception {
        var trace=new JEAntennaTrace(write("0 enu 0 0 -1 4\n2 enu 1 0 0 8\n").toString(),1000);
        assertEquals(4,trace.commandAt(-100).gainDbi());
        assertEquals(4,trace.commandAt(2999).gainDbi());
        assertEquals(8,trace.commandAt(3000).gainDbi());
        assertEquals(8,trace.commandAt(999999).gainDbi());
        var fixed=new JEAntenna(0,0,-1,20,5);
        assertSame(fixed,fixed.at(1000,at(46,7,550000)));
    }

    @Test void rejectsBadFilesCoordinatesTimesAndDirections() throws Exception {
        for(String text:new String[]{"", "0 enu 0 0 0 20\n", "0 target 0 91 0 20\n", "0 enu 0 0 -1 NaN\n",
                "0 enu 0 0 -1 20\n0 enu 1 0 0 10\n", "0 unknown 0 0 -1 20\n", "0 enu 0 0 -1\n"}) {
            Path path=write(text);
            assertThrows(IllegalArgumentException.class,()->new JEAntennaTrace(path.toString(),0));
        }
        assertThrows(IllegalArgumentException.class,()->new JEAntennaTrace(temp.resolve("missing").toString(),0));
    }
}
