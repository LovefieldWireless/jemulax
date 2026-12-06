package layer1_802Phy;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import javax.xml.parsers.DocumentBuilderFactory;
import kernel.JETime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import util.Vector3d;

class JE802GeographicTraceTest {
    @TempDir Path temp;
    private JE802Mobility mobility(String content, String format, double offset) throws Exception {
        Path trace = temp.resolve("trace.txt");
        Files.writeString(trace, content);
        String xml = "<JE802Mobility isMobile='true' xLocation='0' yLocation='0' zLocation='0' "
                + "interpolationInterval_ms='1000' offsetTime_ms='" + offset + "' traceFile='"
                + trace.toString().replace("&", "&amp;") + "' " + format + "/>";
        var element = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(
                new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8))).getDocumentElement();
        return new JE802Mobility(element, 7.4474, 46.9481);
    }
    private Vector3d at(JE802Mobility m, double time) {
        var t = new JETime(time);
        return new Vector3d(m.getXLocation(t), m.getYLocation(t), m.getZLocation(t));
    }
    @Test void geographicTracePreservesAltitudeTimingAndInitialPosition() throws Exception {
        var m = mobility("# seconds latitude longitude altitude\n\n0 28.9481 7.4474 550000\n600 64.9481 7.4474 550000 # end\n",
                "traceFormat='geographic'", 1000);
        assertEquals(1000, m.getTraceStartTime().getTimeMs());
        assertEquals(601000, m.getTraceEndTime().getTimeMs());
        assertEquals(46.9481, at(m,301000).getLat(), 1e-8);
        assertEquals(28.9481, m.getLocation().getLat(), 1e-8);
        for (double t : new double[]{-1, 12345, 301000, 700000})
            assertEquals(550000, at(m,t).getAlt(), 1e-6);
    }
    @Test void altitudeInterpolatesAndDatelineUsesShortArc() throws Exception {
        var m = mobility("0 0 179 100\n4 0 -179 500\n10 0 -173 1100\n", "traceFormat='geographic'", 0);
        assertEquals(180, Math.abs(at(m,2000).getLon()), 1e-8);
        assertEquals(300, at(m,2000).getAlt(), 1e-6);
        assertEquals(800, at(m,7000).getAlt(), 1e-6);
    }
    @Test void rejectsMalformedGeographicTraces() {
        for (String data : new String[]{"0 0 0\n1 1 1\n", "0 0 0 1\n0 1 1 1\n",
                "0 91 0 1\n1 0 0 1\n", "0 0 0 NaN\n1 0 0 1\n", "0 0 0 1\n"})
            assertThrows(IllegalArgumentException.class, () -> mobility(data,"traceFormat='geographic'",0));
        assertThrows(IllegalArgumentException.class, () -> JE802WaypointTrajectory.fromTrace(temp.resolve("missing.txt").toString(),0));
    }
    @Test void defaultAndExplicitLegacyKeepThreeColumnBehavior() throws Exception {
        String data = "0 46.9481 7.4474\n2 46.9501 7.4474\n";
        var implicit = mobility(data,"",0);
        var explicit = mobility(data,"traceFormat='legacy'",0);
        for (double t : new double[]{0,1000,2000,5000}) {
            assertEquals(at(implicit,t).getLat(),at(explicit,t).getLat(),1e-10);
            assertEquals(at(implicit,t).getAlt(),at(explicit,t).getAlt(),1e-6);
        }
        assertEquals(0, at(implicit,0).getAlt(),1e-6);
    }
}
