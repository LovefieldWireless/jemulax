package layer1_802Phy;

import static org.junit.jupiter.api.Assertions.*;
import javax.xml.parsers.DocumentBuilderFactory;
import kernel.JETime;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import util.Vector3d;

class JE802WaypointTrajectoryTest {
    private Element xml(String settings,String points) throws Exception {
        String input="<JE802Mobility isMobile='true' xLocation='0' yLocation='0' zLocation='0' interpolationInterval_ms='1000' "+settings+">"+points+"</JE802Mobility>";
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new java.io.ByteArrayInputStream(input.getBytes(java.nio.charset.StandardCharsets.UTF_8))).getDocumentElement();
    }
    private String point(double time,double lat,double lon,double alt) {
        return "<Waypoint time_ms='"+time+"' latitude='"+lat+"' longitude='"+lon+"' altitude_m='"+alt+"'/>";
    }
    private Vector3d at(JE802Mobility mobility,double time) {
        return new Vector3d(mobility.getXLocation(new JETime(time)),mobility.getYLocation(new JETime(time)),mobility.getZLocation(new JETime(time)));
    }
    @Test void passCrossesBernAtTheCorrectTimeWithoutLosingAltitudeBetweenWaypoints() throws Exception {
        var mobility=new JE802Mobility(xml("",point(0,28.9481,7.4474,550000)+point(600000,64.9481,7.4474,550000)),7.4474,46.9481);
        assertEquals(46.9481,at(mobility,300000).getLat(),1e-8);
        assertEquals(7.4474,at(mobility,300000).getLon(),1e-8);
        for(double time:new double[]{0,12345,150000,300000,599999,600000}) assertEquals(550000,at(mobility,time).getAlt(),1e-6);
        assertEquals(28.9481,mobility.getLocation().getLat(),1e-8,"PHY initial position must match the first waypoint");
        assertEquals(64.9481,at(mobility,900000).getLat(),1e-8);
    }
    @Test void offsetAndNonuniformTimesUseSimulationTimeRatherThanArrayIndices() throws Exception {
        var mobility=new JE802Mobility(xml("offsetTime_ms='1000'",point(0,0,0,100)+point(4000,4,0,500)+point(10000,10,0,1100)),0,0);
        assertEquals(1000,mobility.getTraceStartTime().getTimeMs());
        assertEquals(11000,mobility.getTraceEndTime().getTimeMs());
        assertEquals(2,at(mobility,3000).getLat(),1e-8);
        assertEquals(300,at(mobility,3000).getAlt(),1e-6);
        assertEquals(0,at(mobility,-100).getLat(),1e-8);
    }
    @Test void datelineCrossingTakesTheShortArc() throws Exception {
        var trajectory=new JE802WaypointTrajectory(xml("",point(0,0,179,550000)+point(1000,0,-179,550000)));
        assertEquals(180,Math.abs(trajectory.at(500).getLon()),1e-8);
        assertEquals(550000,trajectory.at(500).getAlt(),1e-6);
    }
    @Test void geographicUpdateSchedulingKeepsDenseSamplesAndCoarsensAfterwards() throws Exception {
        var element=xml("",point(0,0,0,550000)+point(1000,1,0,550000)+point(2000,2,0,550000)+point(60000,3,0,550000));
        element.setAttribute("interpolationInterval_ms","60000");
        var mobility=new JE802Mobility(element,0,0);
        assertEquals(1000,mobility.getNextUpdateTime(new JETime(0.0)).getTimeMs());
        assertEquals(2000,mobility.getNextUpdateTime(new JETime(1000.0)).getTimeMs());
        assertEquals(60000,mobility.getNextUpdateTime(new JETime(2000.0)).getTimeMs());
        assertEquals(120000,mobility.getNextUpdateTime(new JETime(60000.0)).getTimeMs());
    }

    @Test void fractionalOrbitSampleTimesAlwaysAdvanceWithoutRoundingBackwards() throws Exception {
        StringBuilder points=new StringBuilder();
        for(int i=0;i<1000;i++) points.append(point(i*5731.443443443444,0,i*.01,550000));
        var element=xml("",points.toString());
        element.setAttribute("interpolationInterval_ms","60000");
        var mobility=new JE802Mobility(element,0,0);
        JETime time=new JETime(0.0);
        for(int i=1;i<1000;i++) {
            JETime next=mobility.getNextUpdateTime(time);
            assertTrue(next.getTime()>time.getTime(),"Every update must advance simulation time");
            time=next;
        }
        assertEquals(new JETime(999*5731.443443443444).getTime(),time.getTime());
    }

    @Test void rejectsInvalidTimesCoordinatesAndConflictingMobilitySources() throws Exception {
        assertThrows(IllegalArgumentException.class,()->new JE802WaypointTrajectory(xml("",point(0,0,0,0)+point(0,1,0,0))));
        assertThrows(IllegalArgumentException.class,()->new JE802WaypointTrajectory(xml("",point(0,91,0,0)+point(1000,0,0,0))));
        assertThrows(IllegalArgumentException.class,()->new JE802Mobility(xml("traceFile='missing.txt'",point(0,0,0,0)+point(1000,1,0,0)),0,0));
    }
}
