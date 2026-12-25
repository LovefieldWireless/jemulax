package visualization;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.nio.file.Path;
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
import station.JE802Station;
import util.Vector3d;

class JE802EarthWebKmlTest {
    @TempDir Path output;

    private Element animation(String extra) throws Exception {
        String xml = "<JE802><JE802Animation baseLatitude='46.9481' baseLongitude='7.4474' showHeatmaps='false' "
                + extra + "/><JE802Station earthModel='satellite' earthName='Bern satellite' earthScale_m='20000'>"
                + "<MIB802.11-1999 dot11MACAddress='2'/></JE802Station></JE802>";
        return (Element) DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .getElementsByTagName("JE802Animation").item(0);
    }

    private JE802Station satellite() {
        JE802Station station = mock(JE802Station.class, RETURNS_DEEP_STUBS);
        Vector3d position = new Vector3d();
        position.setLatLong(46.9481, 7.4474); position.setAlt(550000);
        when(station.getXLocation(any(JETime.class))).thenReturn(position.getX());
        when(station.getYLocation(any(JETime.class))).thenReturn(position.getY());
        when(station.getZLocation(any(JETime.class))).thenReturn(position.getZ());
        when(station.getMac().getMacAddress()).thenReturn(2);
        when(station.getPhy().getAntenna()).thenReturn(new JEAntenna(0,0,-1,20,5));
        when(station.getMobility()).thenReturn(mock(JE802Mobility.class));
        when(station.getTrafficGenList()).thenReturn(List.of());
        when(station.getStatEval().getEvaluationStarttime()).thenReturn(new JETime(0));
        when(station.getStatEval().getEvaluationEnd()).thenReturn(new JETime(2000));
        return station;
    }

    @Test void ground_layers_default_to_translucent_power_over_white_with_black_optional() throws Exception {
        Element config=animation("");config.setAttribute("showHeatmaps","true");
        config.setAttribute("PixelSize_m","20");
        JE802Station station=satellite();
        when(station.getPhy().getCurrentTransmitPower_mW()).thenReturn(1.0);
        when(station.getPhy().getCurrentChannel().getNoiseLevel_mW()).thenReturn(1e-12);
        JEWirelessMedium medium=mock(JEWirelessMedium.class);
        when(medium.getCoverageRange_m()).thenReturn(50.0);
        when(medium.calcPathloss(any(),any(Vector3d.class),any())).thenReturn(1e-6);
        Document scene=new JE802EarthWebKml(config,List.of(station),medium,output,"Layers").build();
        var xpath=javax.xml.xpath.XPathFactory.newInstance().newXPath();
        assertEquals("0",xpath.evaluate("//*[local-name()='Folder'][*[local-name()='name']='Black ground plane']/*[local-name()='visibility']",scene));
        assertEquals("",xpath.evaluate("//*[local-name()='Folder'][*[local-name()='name']='White ground plane']/*[local-name()='visibility']",scene));
        assertEquals("",xpath.evaluate("//*[local-name()='Folder'][*[local-name()='name']='Radio Power']/*[local-name()='visibility']",scene));
        String alpha=xpath.evaluate("//*[local-name()='Folder'][*[local-name()='name']='Radio Power']//*[local-name()='PolyStyle']/*[local-name()='color']",scene);
        assertTrue(alpha.startsWith("96"),"Radio power is 150/255 opaque: " + alpha);
        String white=xpath.evaluate("//*[local-name()='Placemark'][*[local-name()='name']='White ground plane']//*[local-name()='coordinates']",scene);
        String power=xpath.evaluate("//*[local-name()='Folder'][*[local-name()='name']='Radio Power']//*[local-name()='coordinates']",scene);
        assertTrue(white.contains(",0.0"));assertTrue(power.contains(",0.0"));
        assertEquals("clampToGround",xpath.evaluate("//*[local-name()='Placemark'][*[local-name()='name']='White ground plane']//*[local-name()='altitudeMode']",scene));
        assertEquals("1",xpath.evaluate("//*[local-name()='Placemark'][*[local-name()='name']='White ground plane']//*[local-name()='tessellate']",scene));
        String radio="//*[local-name()='Folder'][*[local-name()='name']='Radio Power']";
        assertEquals("0",xpath.evaluate("count("+radio+"//*[local-name()='Polygon'][*[local-name()='altitudeMode']!='clampToGround'])",scene));
        assertEquals("00000000",xpath.evaluate(radio+"//*[local-name()='LineStyle']/*[local-name()='color']",scene));
        assertEquals("0",xpath.evaluate(radio+"//*[local-name()='LineStyle']/*[local-name()='width']",scene));
        assertEquals("0",xpath.evaluate(radio+"//*[local-name()='PolyStyle']/*[local-name()='outline']",scene));

    }

    @Test void heatmap_can_keep_fine_grid_and_limit_sources_to_fixed_stations() throws Exception {
        Element config=animation("");config.setAttribute("showHeatmaps","true");
        config.setAttribute("PixelSize_m","20");config.setAttribute("heatmapMaxGrid","4");config.setAttribute("heatmapSources","fixed");
        JE802Station fixed=satellite(),moving=satellite();
        when(moving.isMobile()).thenReturn(true);when(moving.getMac().getMacAddress()).thenReturn(3);
        when(fixed.getPhy().getCurrentTransmitPower_mW()).thenReturn(1.0);
        when(fixed.getPhy().getCurrentChannel().getNoiseLevel_mW()).thenReturn(1e-12);
        JEWirelessMedium medium=mock(JEWirelessMedium.class);when(medium.getCoverageRange_m()).thenReturn(100.0);
        when(medium.calcPathloss(any(),any(Vector3d.class),any())).thenReturn(1e-6);
        Document scene=new JE802EarthWebKml(config,List.of(fixed,moving),medium,output,"Fixed sources").build();
        var xpath=javax.xml.xpath.XPathFactory.newInstance().newXPath();
        assertEquals("16",xpath.evaluate("count(//*[local-name()='Folder'][*[local-name()='name']='Radio Power']//*[local-name()='Polygon'])",scene));
        verify(medium,never()).calcPathloss(eq(moving.getPhy()),any(Vector3d.class),any());
        for(String invalid:List.of("0","129","2.5")) {
            config.setAttribute("heatmapMaxGrid",invalid);
            assertThrows(IllegalArgumentException.class,()->new JE802EarthWebKml(config,List.of(fixed),medium,output,"Invalid grid").build());
        }
    }

    @Test void bernSceneContainsPortable3dGeometryAndGroundFootprint() throws Exception {
        JEWirelessMedium medium = mock(JEWirelessMedium.class);
        when(medium.getCoverageRange_m()).thenReturn(600000.0);
        Document scene = new JE802EarthWebKml(animation(""),List.of(satellite()),medium,output,"Bern").build();
        assertEquals(JE802EarthWebKml.NS,scene.getDocumentElement().getNamespaceURI());
        for (String unsupported : List.of("Model","Link","href","TimeSpan","GroundOverlay")) {
            assertEquals(0,scene.getElementsByTagNameNS(JE802EarthWebKml.NS,unsupported).getLength(),unsupported);
        }
        assertEquals(84,scene.getElementsByTagNameNS(JE802EarthWebKml.NS,"Polygon").getLength(),
                "36 spacecraft faces and 48 translucent cone panels");
        var rings = scene.getElementsByTagNameNS(JE802EarthWebKml.NS,"LinearRing");
        for (int i=0;i<rings.getLength();i++) {
            String[] points=rings.item(i).getTextContent().trim().split("\\s+");
            assertEquals(points[0],points[points.length-1],"closed polygon ring");
            for (String point:points) for (String value:point.split(",")) assertTrue(Double.isFinite(Double.parseDouble(value)));
        }
        var lines=scene.getElementsByTagNameNS(JE802EarthWebKml.NS,"LineString");
        Element footprint=null;
        for(int i=0;i<lines.getLength();i++) {
            Element line=(Element)lines.item(i);
            if(line.getParentNode().getTextContent().contains("Ground footprint")) footprint=line;
        }
        assertNotNull(footprint);
        assertEquals("clampToGround",footprint.getElementsByTagNameNS(JE802EarthWebKml.NS,"altitudeMode").item(0).getTextContent());
        String[] points=footprint.getElementsByTagNameNS(JE802EarthWebKml.NS,"coordinates").item(0).getTextContent().split("\\s+");
        double minLon=180,maxLon=-180;
        for(String point:points) { double lon=Double.parseDouble(point.split(",")[0]); minLon=Math.min(minLon,lon);maxLon=Math.max(maxLon,lon); }
        double diameter=Math.toRadians(maxLon-minLon)*Vector3d.earthRadius*Math.cos(Math.toRadians(46.9481));
        assertTrue(diameter>95000 && diameter<98000,"10-degree beam footprint should span about 96 km: "+diameter);
        var placemarks=scene.getElementsByTagNameNS(JE802EarthWebKml.NS,"Placemark");
        for(int i=0;i<placemarks.getLength();i++) {
            Element placemark=(Element)placemarks.item(i);
            if(!placemark.getElementsByTagNameNS(JE802EarthWebKml.NS,"name").item(0).getTextContent().equals("Beam panel 1")) continue;
            String[] coordinates=placemark.getElementsByTagNameNS(JE802EarthWebKml.NS,"coordinates").item(0).getTextContent().split("\\s+");
            Vector3d[] vertices=new Vector3d[3];
            for(int j=0;j<3;j++) {
                String[] values=coordinates[j].split(",");
                vertices[j]=new Vector3d();
                vertices[j].setLatLong(Double.parseDouble(values[1]),Double.parseDouble(values[0]));
                vertices[j].setAlt(Double.parseDouble(values[2]));
            }
            Vector3d normal=vertices[1].sub(vertices[0]).cross(vertices[2].sub(vertices[0]));
            Vector3d axis=vertices[0].normalize().reflect();
            Vector3d offset=vertices[1].add(vertices[2]).scale(.5).sub(vertices[0]);
            Vector3d radial=offset.sub(axis.scale(offset.dot(axis)));
            assertTrue(normal.dot(radial)>0,"Beam polygons must face outward to remain visible from outside the cone");
        }
        var all=scene.getElementsByTagName("*");
        for(int i=0;i<all.getLength();i++) assertEquals(JE802EarthWebKml.NS,all.item(i).getNamespaceURI());
    }

    @Test void intersectionUsesEarthSurfaceAndRejectsRaysPointingIntoSpace() {
        Vector3d origin=new Vector3d(0,0,Vector3d.earthRadius+550000);
        Vector3d ground=JE802EarthWebKml.earthIntersection(origin,new Vector3d(0,0,-1));
        assertNotNull(ground); assertEquals(0,ground.getAlt(),1e-6);
        assertNull(JE802EarthWebKml.earthIntersection(origin,new Vector3d(0,0,1)));
        assertNull(JE802EarthWebKml.earthIntersection(origin,new Vector3d(1,0,0)));
    }

    @Test void kmzContainsOneNativeSceneAndIsReproducibleAcrossTimeZones() throws Exception {
        Element options = animation("generateGoogleEarth='true'");
        var exporter = new JE802EarthVisualization(options, output.toString(),
                output.resolve("Bern scene.xml").toUri().toString(), List.of(satellite()), mock(JEWirelessMedium.class));
        java.util.TimeZone original = java.util.TimeZone.getDefault();
        try {
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Europe/Paris"));
            exporter.createDOM();
            byte[] first = java.nio.file.Files.readAllBytes(output.resolve("Bern scene.kmz"));
            java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone("Pacific/Auckland"));
            exporter.createDOM();
            assertArrayEquals(first, java.nio.file.Files.readAllBytes(output.resolve("Bern scene.kmz")));
            try (var zip = new java.util.zip.ZipFile(output.resolve("Bern scene.kmz").toFile())) {
                assertEquals(1, zip.size());
                assertEquals("Bern scene.kmz", exporter.kmzFile());
                assertNull(exporter.animationFile());
                assertFalse(java.nio.file.Files.exists(output.resolve("Bern scene.kml")));
                var parser = DocumentBuilderFactory.newInstance();
                parser.setNamespaceAware(true);
                var scene = parser.newDocumentBuilder().parse(zip.getInputStream(zip.getEntry("doc.kml")));
                assertTrue(scene.getElementsByTagNameNS(JE802EarthWebKml.NS, "Polygon").getLength() > 0);
            }
        } finally { java.util.TimeZone.setDefault(original); }
    }
    @Test void fleetKmzDoesNotRequirePlayerSamplingOrWriteLooseKml() throws Exception {
        var options = animation("generateGoogleEarth='true' satelliteDisplay='points' trajectoryInterval_ms='0'");
        var exporter = new JE802EarthVisualization(options, output.toString(), "Fleet.xml",
                List.of(satellite()), mock(JEWirelessMedium.class));
        exporter.createDOM();
        assertEquals("Fleet.kmz", exporter.kmzFile());
        assertNull(exporter.animationFile());
        assertFalse(java.nio.file.Files.exists(output.resolve("Fleet.kml")));
        assertFalse(java.nio.file.Files.exists(output.resolve("animation")));
        try (var zip = new java.util.zip.ZipFile(output.resolve("Fleet.kmz").toFile())) {
            assertEquals(1, zip.size());
            var parser = DocumentBuilderFactory.newInstance().newDocumentBuilder();
            var scene = parser.parse(zip.getInputStream(zip.getEntry("doc.kml")));
            assertEquals(1, scene.getElementsByTagName("Point").getLength());
            assertEquals("Bern satellite", scene.getElementsByTagName("name").item(1).getTextContent());
        }
    }

    @Test void ordinaryWifiDevicesUseTerrainRelativePolygonsWithoutSpecialScenarioSettings() throws Exception {
        for (boolean mobile : List.of(false, true)) {
            Element options = animation("");
            Element definition = (Element) options.getOwnerDocument().getElementsByTagName("JE802Station").item(0);
            definition.removeAttribute("earthModel");
            definition.removeAttribute("earthScale_m");
            JE802Station station = satellite();
            Vector3d ground = new Vector3d(); ground.setLatLong(46.9481, 7.4474);
            when(station.getXLocation(any(JETime.class))).thenReturn(ground.getX());
            when(station.getYLocation(any(JETime.class))).thenReturn(ground.getY());
            when(station.getZLocation(any(JETime.class))).thenReturn(ground.getZ());
            when(station.isMobile()).thenReturn(mobile);
            when(station.getPhy().getAntenna()).thenReturn(new JEAntenna(0,0,1,0,360));
            Document scene = new JE802EarthWebKml(options,List.of(station),mock(JEWirelessMedium.class),output,"WiFi").build();
            var polygons=scene.getElementsByTagNameNS(JE802EarthWebKml.NS,"Polygon");
            assertEquals(mobile ? 486 : 18,polygons.getLength());
            for(int i=0;i<polygons.getLength();i++) {
                Element polygon=(Element)polygons.item(i);
                assertEquals("relativeToGround",polygon.getElementsByTagNameNS(JE802EarthWebKml.NS,"altitudeMode").item(0).getTextContent());
            }
        }
    }
    @Test void groundDishHasOnePedestalAndNeverExceedsTwentyMetres() throws Exception {
        Element options = animation("");
        Element definition = (Element) options.getOwnerDocument().getElementsByTagName("JE802Station").item(0);
        definition.setAttribute("earthModel", "groundStation");
        definition.setAttribute("earthScale_m", "1500");
        JE802Station station = satellite();
        Vector3d ground = new Vector3d(); ground.setLatLong(46.9481,7.4474);
        when(station.getXLocation(any(JETime.class))).thenReturn(ground.getX());
        when(station.getYLocation(any(JETime.class))).thenReturn(ground.getY());
        when(station.getZLocation(any(JETime.class))).thenReturn(ground.getZ());
        when(station.getPhy().getAntenna()).thenReturn(new JEAntenna(0,0,1,0,360));
        Document scene = new JE802EarthWebKml(options,List.of(station),mock(JEWirelessMedium.class),output,"Dish").build();
        assertTrue(scene.getDocumentElement().getTextContent().contains("Single conical pedestal"));
        assertFalse(scene.getDocumentElement().getTextContent().contains("Antenna mast"));
        double minEast=100,maxEast=-100,maxHeight=0;
        var polygons=scene.getElementsByTagNameNS(JE802EarthWebKml.NS,"Polygon");
        assertEquals(481,polygons.getLength());
        for(int i=0;i<polygons.getLength();i++) {
            Element polygon=(Element)polygons.item(i);
            assertEquals("relativeToGround",polygon.getElementsByTagNameNS(JE802EarthWebKml.NS,"altitudeMode").item(0).getTextContent());
            String coordinates=polygon.getElementsByTagNameNS(JE802EarthWebKml.NS,"coordinates").item(0).getTextContent();
            for(String point:coordinates.split("\\s+")) {
                String[] v=point.split(",");
                double east=Math.toRadians(Double.parseDouble(v[0])-7.4474)*Vector3d.earthRadius*Math.cos(Math.toRadians(46.9481));
                minEast=Math.min(minEast,east);maxEast=Math.max(maxEast,east);
                double height=Double.parseDouble(v[2]);
                assertTrue(height>=0 && height<=12.000001);
                maxHeight=Math.max(maxHeight,height);
            }
        }
        assertEquals(20,maxEast-minEast,1e-5);
        assertEquals(12,maxHeight,1e-6);
    }

    @Test void tower_type_uses_declared_height_and_hidden_marker_icons() throws Exception {
        Element options=animation("");
        Element definition=(Element)options.getOwnerDocument().getElementsByTagName("JE802Station").item(0);
        definition.setAttribute("earthModel","cellTower");definition.setAttribute("earthScale_m","20");
        JE802Station station=satellite();Vector3d ground=new Vector3d();ground.setLatLong(46.9481,7.4474);
        when(station.getXLocation(any())).thenReturn(ground.getX());
        when(station.getYLocation(any())).thenReturn(ground.getY());
        when(station.getZLocation(any())).thenReturn(ground.getZ());
        when(station.getPhy().getAntenna()).thenReturn(new JEAntenna(0,0,1,0,360));
        Document scene=new JE802EarthWebKml(options,List.of(station),mock(JEWirelessMedium.class),output,"Tower").build();
        var xpath=javax.xml.xpath.XPathFactory.newInstance().newXPath();
        assertTrue(scene.getDocumentElement().getTextContent().contains("Original Jemula tower triangle"));
        assertEquals("0",xpath.evaluate("//*[local-name()='IconStyle']/*[local-name()='scale']",scene));
        var coordinates=scene.getElementsByTagNameNS(JE802EarthWebKml.NS,"coordinates");
        double max=0;
        for(int j=0;j<coordinates.getLength();j++)for(String point:coordinates.item(j).getTextContent().trim().split("\\s+"))
            max=Math.max(max,Double.parseDouble(point.split(",")[2]));
        assertEquals(20,max,1e-5);
        assertEquals(0,scene.getElementsByTagNameNS(JE802EarthWebKml.NS,"Model").getLength());
    }

    @Test void original_tower_mesh_preserves_normalized_height_and_material_colors() {
        double[] mesh=JE802CellTowerMesh.vertices();
        assertEquals(656*12,mesh.length);
        double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
        java.util.Set<String> colors=new java.util.HashSet<>();
        for(int i=0;i<mesh.length;i+=12) {
            for(int j=0;j<9;j++)assertTrue(Double.isFinite(mesh[i+j]));
            for(int j=2;j<9;j+=3){low=Math.min(low,mesh[i+j]);high=Math.max(high,mesh[i+j]);}
            for(int j=9;j<12;j++)assertTrue(mesh[i+j]>=0 && mesh[i+j]<=255);
            colors.add(mesh[i+9]+","+mesh[i+10]+","+mesh[i+11]);
        }
        assertEquals(0,low,1e-7);assertEquals(1,high,1e-7);assertTrue(colors.size()>1);
    }

    @Test void original_person_mesh_is_normalized_for_xml_height() {
        double[] vertices=JE802PersonMesh.vertices();double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
        assertEquals(486*9,vertices.length);
        for(int i=0;i<vertices.length;i++){assertTrue(Double.isFinite(vertices[i]));if(i%3==2){low=Math.min(low,vertices[i]);high=Math.max(high,vertices[i]);}}
        assertEquals(0,low,1e-7);assertEquals(1,high,1e-7);
    }

    @Test void snapshotMustFallInsideTheEvaluatedSimulation() throws Exception {
        assertThrows(IllegalArgumentException.class,()->new JE802EarthWebKml(animation("snapshotTime_ms='2000'"),
                List.of(satellite()),mock(JEWirelessMedium.class),output,"Bern"));
    }
}
