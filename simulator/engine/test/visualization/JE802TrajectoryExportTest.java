package visualization;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import kernel.JETime;
import layer0_medium.JEWirelessMedium;
import layer1_802Phy.JEAntenna;
import layer1_802Phy.JE802Mobility;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.w3c.dom.Document;
import org.w3c.dom.Element;

class JE802TrajectoryExportTest {
    @TempDir Path results;
    private Document embeddedTrack(String html) throws Exception {
        try (var files = java.nio.file.Files.walk(results)) {
            assertFalse(files.anyMatch(path -> path.toString().endsWith(".kml")));
        }
        String marker = "readKml('";
        assertTrue(html.contains(marker));
        int start = html.indexOf(marker) + marker.length();
        byte[] bytes = java.util.Base64.getDecoder().decode(html.substring(start, html.indexOf("'", start)));
        var parser = DocumentBuilderFactory.newInstance();
        parser.setNamespaceAware(true);
        return parser.newDocumentBuilder().parse(new java.io.ByteArrayInputStream(bytes));
    }

    @Test void stationaryOnlySceneHasAnExplicitSimulationClockWithoutInventingMobileTracks() throws Exception {
        String xml="<JE802><JE802Control startDateTime='2026-12-16T12:00:00Z'><JE802Animation baseLatitude='46.9' baseLongitude='7.4' showHeatmaps='false'/></JE802Control>"
                +"<JE802Station earthModel='groundStation' earthName='Receiver'><MIB802.11-1999 dot11MACAddress='1'/></JE802Station></JE802>";
        var factory=DocumentBuilderFactory.newInstance(); factory.setNamespaceAware(true);
        Document input=factory.newDocumentBuilder().parse(new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        Element animation=(Element)input.getElementsByTagName("JE802Animation").item(0);
        var device=mock(station.JE802Station.class,RETURNS_DEEP_STUBS);
        when(device.getMac().getMacAddress()).thenReturn(1);
        when(device.getPhy().getAntenna()).thenReturn(new JEAntenna(0,0,1,0,180));
        when(device.getStatEval().getEvaluationStarttime()).thenReturn(new JETime(0));
        when(device.getStatEval().getEvaluationEnd()).thenReturn(new JETime(1000.0));
        when(device.getTrafficGenList()).thenReturn(List.of());
        var stations=List.of(device);
        animation.setAttribute("generateGoogleEarth", "false");
        animation.setAttribute("exportTrajectory", "true");
        var exporter = new JE802EarthVisualization(animation,results.toString(),"Static.xml",stations,mock(JEWirelessMedium.class));
        exporter.createDOM();
        assertNull(exporter.kmzFile());
        assertFalse(java.nio.file.Files.exists(results.resolve("Static.kmz")));
        assertEquals("animation/Static-earth.html",exporter.animationFile());
        String html=java.nio.file.Files.readString(results.resolve(exporter.animationFile()));
        Document exported=embeddedTrack(html);
        assertEquals(0,exported.getElementsByTagNameNS(JE802TrajectoryExport.GX,"Track").getLength());
        assertTrue(exported.getElementsByTagNameNS(JE802EarthWebKml.NS,"Polygon").getLength()>0);
        assertTrue(html.contains("2026-12-16T12:00:00Z"));
        assertTrue(html.contains("2026-12-16T12:00:01Z"));
        assertFalse(html.contains("__SIMULATION_"));
        assertTrue(html.contains("swissLayerIndex('H4sI"));
        assertTrue(html.contains("id=\"buildings\""));
        assertTrue(html.contains("id=\"terrain\""));
        assertFalse(html.contains("id=\"onlineTrees\""));
        assertFalse(html.contains("id=\"onlineInfrastructure\""));
        assertFalse(html.contains("id=\"onlineTerrain\""));
        assertFalse(html.contains("id=\"onlineBuildings\""));
        assertFalse(html.contains("id=\"axis\""));
        assertFalse(html.contains("id=\"status\""));
        assertTrue(html.contains("swissCatalogue('H4sI")); // Embedded gzip availability index
        assertTrue(html.contains("wasmBinary=bytes('AGFzbQ")); // Embedded Draco WebAssembly
        assertTrue(html.contains("function decodeSwissTile("));

    }

    @Test void kmlTimestampsPositionsAndViewerAllUseTheSimulationMobility() throws Exception {
        String xml="<JE802><JE802Animation baseLatitude='46.9481' baseLongitude='7.4474' showHeatmaps='false' snapshotTime_ms='300000' trajectoryInterval_ms='10000' trajectoryEpoch='2026-12-05T12:00:00Z'/>"
                +"<JE802Station earthModel='satellite' earthScale_m='20000'><MIB802.11-1999 dot11MACAddress='2'/>"
                +"<JE802Mobility isMobile='true' xLocation='0' yLocation='0' zLocation='550000' interpolationInterval_ms='1000'>"
                +"<Waypoint time_ms='0' latitude='28.9481' longitude='7.4474' altitude_m='550000'/>"
                +"<Waypoint time_ms='300123' latitude='46.9481' longitude='7.4474' altitude_m='550000'/>"
                +"<Waypoint time_ms='600000' latitude='64.9481' longitude='7.4474' altitude_m='550000'/></JE802Mobility></JE802Station></JE802>";
        Document input=DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        Element animation=(Element)input.getElementsByTagName("JE802Animation").item(0);
        JE802Mobility mobility=new JE802Mobility(input.getElementsByTagName("JE802Mobility").item(0),7.4474,46.9481);
        var station=mock(station.JE802Station.class,RETURNS_DEEP_STUBS);
        when(station.isMobile()).thenReturn(true);when(station.getMac().getMacAddress()).thenReturn(2);
        when(station.getMobility()).thenReturn(mobility);
        when(station.getXLocation(any())).thenAnswer(a->mobility.getXLocation(a.getArgument(0)));
        when(station.getYLocation(any())).thenAnswer(a->mobility.getYLocation(a.getArgument(0)));
        when(station.getZLocation(any())).thenAnswer(a->mobility.getZLocation(a.getArgument(0)));
        when(station.getPhy().getAntenna()).thenReturn(new JEAntenna(0,0,-1,20,5));
        when(station.getStatEval().getEvaluationStarttime()).thenReturn(new JETime(0));
        when(station.getStatEval().getEvaluationEnd()).thenReturn(new JETime(600000.0));
        when(station.getTrafficGenList()).thenReturn(List.of());
        when(station.getPhy().getAntennaActivityJson()).thenReturn("[[0.0,10000.0]]");
        var stations=List.of(station);
        JEWirelessMedium medium=mock(JEWirelessMedium.class);
        when(medium.getCoverageRange_m()).thenReturn(50.0);
        Document snapshot=new JE802EarthWebKml(animation,stations,medium,results,"Pass").build();
        Element snapshotRoot=(Element)snapshot.getElementsByTagNameNS(JE802EarthWebKml.NS,"Document").item(0);
        Element ground=snapshot.createElementNS(JE802EarthWebKml.NS,"Folder");
        Element groundName=snapshot.createElementNS(JE802EarthWebKml.NS,"name");groundName.setTextContent("Ground heatmaps - sampled native polygons");ground.appendChild(groundName);
        for(String layer:List.of("Black ground plane","White ground plane","Radio Power")) {
            Element f=snapshot.createElementNS(JE802EarthWebKml.NS,"Folder"),n=snapshot.createElementNS(JE802EarthWebKml.NS,"name");
            n.setTextContent(layer);f.appendChild(n);ground.appendChild(f);
        }
        snapshotRoot.appendChild(ground);
        Document track=JE802TrajectoryExport.build(animation,stations,snapshot);
        var xpath=javax.xml.xpath.XPathFactory.newInstance().newXPath();
        assertEquals("50.0",xpath.evaluate("string(//*[local-name()='Document']/*[local-name()='ExtendedData']/*[local-name()='Data'][@name='omniRadius_m']/*[local-name()='value'])",track));
        assertEquals("[[0.0,10000.0]]",xpath.evaluate("string(//*[local-name()='Placemark'][@id='station-2']/*[local-name()='ExtendedData']/*[local-name()='Data'][@name='antennaActivity_ms']/*[local-name()='value'])",track));
        assertEquals("3",xpath.evaluate("count(//*[local-name()='Folder'][starts-with(*[local-name()='name'],'Ground heatmaps')]/*[local-name()='Folder'])",track),"Keep all ground layers even when the scenario has moving stations");
        var whens=track.getElementsByTagNameNS(JE802EarthWebKml.NS,"when");
        var coords=track.getElementsByTagNameNS(JE802TrajectoryExport.GX,"coord");
        assertEquals(62,whens.getLength(),"61 regular samples plus the off-grid turning waypoint");
        assertEquals(whens.getLength(),coords.getLength());
        assertEquals("2026-12-05T12:00:00Z",whens.item(0).getTextContent());
        assertEquals("2026-12-05T12:10:00Z",whens.item(61).getTextContent());
        for(int i=0;i<whens.getLength();i++) {
            double ms=java.time.Duration.between(Instant.parse("2026-12-05T12:00:00Z"),Instant.parse(whens.item(i).getTextContent())).toNanos()/1e6;
            var expected=JE802EarthWebKml.geographic(new util.Vector3d(mobility.getXLocation(new JETime(ms)),mobility.getYLocation(new JETime(ms)),mobility.getZLocation(new JETime(ms))));
            String[] values=coords.item(i).getTextContent().split(" ");
            assertEquals(expected.lat(),Double.parseDouble(values[1]),1e-10);
            assertEquals(550000,Double.parseDouble(values[2]),1e-6);
        }
        assertEquals(0,track.getElementsByTagNameNS(JE802EarthWebKml.NS,"Model").getLength());
        animation.setAttribute("trajectoryFrame","inertial");
        animation.setAttribute("trajectoryPlayback","step");
        Document stepped=JE802TrajectoryExport.build(animation,stations,snapshot);
        assertTrue(stepped.getDocumentElement().getTextContent().contains("step"));
        assertTrue(stepped.getDocumentElement().getTextContent().contains("inertial"));
        animation.setAttribute("trajectoryPlayback","invalid");
        assertThrows(IllegalArgumentException.class,()->JE802TrajectoryExport.build(animation,stations,snapshot));
        animation.setAttribute("trajectoryPlayback","step");
        JE802TrajectoryExport.write(animation,stations,snapshot,results,"Pass");
        String html=java.nio.file.Files.readString(results.resolve("animation/Pass-earth.html"));
        assertFalse(html.contains("__SIMULATION_START__"));
        assertFalse(html.contains("__SIMULATION_END__"));
        assertTrue(html.contains("2026-12-05T12:00:00Z"));
        assertTrue(html.contains("2026-12-05T12:10:00Z"));
        assertFalse(html.contains("__PERSON_MESH_JSON__"));
        assertFalse(html.contains("__TOWER_MESH_JSON__"));
        assertFalse(html.contains("__BUILDINGS_ENABLED__"));
        assertFalse(html.contains("__BUILDING_MESH__"));
        assertFalse(html.contains("__CAMPUS_PHOTO__"));
        assertFalse(html.contains("Cesium"));
        assertFalse(html.contains("<script src="));
        assertFalse(html.contains("__KML_BASE64__"));
        assertFalse(html.contains("__EARTH_TEXTURE__"));
        assertTrue(html.contains("getContext('webgl2'"));
        assertFalse(html.contains("__NIGHT_TEXTURE__"));
        assertFalse(html.contains("__TERRAIN__"));
        assertFalse(html.contains("__TILE_CACHE__"));
        assertFalse(html.contains("__TILES__"));
        assertTrue(html.contains("function onlineElevation("));
        assertFalse(html.contains("__HEIGHT_GRID__"));
        assertTrue(html.contains("elevationModel('H4sI"));
        assertEquals(4,html.split("data:image/jpeg;base64,/9j/",-1).length-1,"Embed the day, night and two Swiss maps");
        assertTrue(html.contains("new DOMParser()"));
        Document embedded = embeddedTrack(html);
        assertEquals(1, embedded.getElementsByTagNameNS(JE802TrajectoryExport.GX,"Track").getLength());
        assertEquals(62, embedded.getElementsByTagNameNS(JE802EarthWebKml.NS,"when").getLength());
        assertEquals(62, embedded.getElementsByTagNameNS(JE802TrajectoryExport.GX,"coord").getLength());
    }
}
