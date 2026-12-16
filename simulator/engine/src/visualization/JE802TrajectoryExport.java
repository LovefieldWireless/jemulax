package visualization;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.TreeSet;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.transform.OutputKeys;
import javax.xml.transform.TransformerFactory;
import javax.xml.transform.dom.DOMSource;
import javax.xml.transform.stream.StreamResult;
import kernel.JETime;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import station.JE802Station;
import util.Vector3d;

/** Time-stamped KML tracks and a CesiumJS player reading those same tracks. */
final class JE802TrajectoryExport {
    static final String GX = "http://www.google.com/kml/ext/2.2";
    private JE802TrajectoryExport() { }

    static Document build(Element animation, List<JE802Station> stations, Document snapshot) throws Exception {
        double interval = JE802EarthWebKml.number(animation,"trajectoryInterval_ms",1000);
        if (interval <= 0) throw new IllegalArgumentException("trajectoryInterval_ms must be positive");
        String playback = animation.hasAttribute("trajectoryPlayback") ? animation.getAttribute("trajectoryPlayback") : "smooth";
        if (!List.of("smooth","step").contains(playback)) throw new IllegalArgumentException("Unknown trajectoryPlayback: " + playback);
        String frame = animation.hasAttribute("trajectoryFrame") ? animation.getAttribute("trajectoryFrame") : "earthFixed";
        if (!List.of("earthFixed","inertial").contains(frame)) throw new IllegalArgumentException("Unknown trajectoryFrame: " + frame);
        Instant epoch = emulator.JE802ScenarioTime.start(animation);
        Document doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        Element root = child(doc,doc,"kml");
        root.setAttributeNS("http://www.w3.org/2000/xmlns/","xmlns:gx",GX);
        Element document = child(doc,root,"Document");
        text(doc,document,"name",animation.hasAttribute("title") ? animation.getAttribute("title")+" — trajectory" : "JemulaX trajectories");
        text(doc,document,"description","UTC time-stamped mobility positions. CesiumJS reconstructs moving polygon devices from ExtendedData."
                + " The separate snapshot KML contains the native 3D scene for Google Earth Web.");
        // Retain stationary device geometry and its styles from the Web snapshot.
        Element snapshotDocument = (Element)snapshot.getElementsByTagNameNS(JE802EarthWebKml.NS,"Document").item(0);
        for (Node node=snapshotDocument.getFirstChild();node!=null;node=node.getNextSibling()) {
            if (!(node instanceof Element source)) continue;
            if (source.getLocalName().equals("Style")) document.appendChild(doc.importNode(source,true));
            if (source.getLocalName().equals("Folder")) {
                String name = source.getElementsByTagNameNS(JE802EarthWebKml.NS,"name").item(0).getTextContent();
                if (!name.startsWith("Devices") && !name.startsWith("Antenna beams") && !name.startsWith("Landmarks") && !name.startsWith("Ground heatmaps")) continue;
                Element copy = (Element)doc.importNode(source,true);
                List<Element> groups = children(copy,"Folder");
                if(name.startsWith("Ground heatmaps")) {
                    for(Element layer:groups) {
                        String layerName=layer.getElementsByTagNameNS(JE802EarthWebKml.NS,"name").item(0).getTextContent();
                        if(!List.of("Black ground plane","White ground plane","Radio Power").contains(layerName))copy.removeChild(layer);
                    }
                }
                for (int i=0;i<stations.size() && i<groups.size();i++) {
                    if (!name.startsWith("Ground heatmaps") && stations.get(i).isMobile()) copy.removeChild(groups.get(i));
                }
                document.appendChild(copy);
            }
        }
        var definitions = animation.getOwnerDocument().getElementsByTagName("JE802Station");
        for (JE802Station station : stations) {
            if (!station.isMobile()) continue;
            int id = station.getMac().getMacAddress();
            Element config = null;
            for (int i=0;i<definitions.getLength();i++) {
                Element definition=(Element)definitions.item(i);
                Element mib=(Element)definition.getElementsByTagName("MIB802.11-1999").item(0);
                if (mib!=null && Integer.parseInt(mib.getAttribute("dot11MACAddress"))==id) config=definition;
            }
            String name=config!=null && config.hasAttribute("earthName") ? config.getAttribute("earthName") : "Station "+id;
            Element placemark=child(doc,document,"Placemark"); placemark.setAttribute("id","station-"+id);
            text(doc,placemark,"name",name);
            text(doc,placemark,"description","Simulation mobility positions from the scenario trace; orbital dynamics, when present, are supplied by the trace generator. No satellite link budget is inferred.");
            Element data=child(doc,placemark,"ExtendedData");
            String model=config!=null ? config.getAttribute("earthModel") : "mobile";
            if (model.isEmpty() || model.equals("auto")) model="mobile";
            data(doc,data,"earthModel",model);
            data(doc,data,"trajectoryPlayback",playback);
            data(doc,data,"trajectoryFrame",frame);
            data(doc,data,"earthScale_m",String.valueOf(JE802EarthWebKml.number(config,"earthScale_m",model.equals("satellite")?20000:1.7)));
            data(doc,data,"earthHeading_deg",String.valueOf(JE802EarthWebKml.number(config,"earthHeading_deg",0)));
            data(doc,data,"earthTilt_deg",String.valueOf(JE802EarthWebKml.number(config,"earthTilt_deg",0)));
            var antenna=station.getPhy().getAntenna();
            data(doc,data,"antennaPattern",antenna.isGaussian()?"gaussian":"legacy");
            data(doc,data,"gain_dBi",String.valueOf(antenna.getGain_dBi()));
            if(antenna.hasTrace()) data(doc,data,"antennaTrace",antenna.getTrace().toJson());
            data(doc,data,"beamHalfAngle_deg",String.valueOf(antenna.getApertureAngle()));
            data(doc,data,"directionX",String.valueOf(antenna.getDirection().getX()));
            data(doc,data,"directionY",String.valueOf(antenna.getDirection().getY()));
            data(doc,data,"directionZ",String.valueOf(antenna.getDirection().getZ()));
            Element track=doc.createElementNS(GX,"gx:Track");placemark.appendChild(track);
            text(doc,track,"altitudeMode",model.equals("satellite")?"absolute":"relativeToGround");
            double start=station.getStatEval().getEvaluationStarttime().getTimeMs();
            double end=station.getStatEval().getEvaluationEnd().getTimeMs();
            if (!(end>start) || (end-start)/interval>10000) throw new IllegalArgumentException("Trajectory needs 2–10001 samples; increase trajectoryInterval_ms");
            TreeSet<Double> times=new TreeSet<>(); times.add(start);times.add(end);
            for(int i=1;start+i*interval<end;i++) times.add(start+i*interval);
            // Keep every source waypoint, including turns between regular export samples.
            for(var location:station.getMobility().getLocations()) {
                double at=location.getTime().getTimeMs(); if(at>=start && at<=end) times.add(at);
            }
            if(antenna.hasTrace()) for(var command:antenna.getTrace().commands()) {
                if(command.timeMs()>=start && command.timeMs()<=end) times.add(command.timeMs());
            }
            if(times.size()>10001) throw new IllegalArgumentException("Too many trajectory samples; increase trajectoryInterval_ms");
            List<JE802EarthWebKml.Geo> positions=new ArrayList<>();
            for(double at:times) {
                text(doc,track,"when",epoch.plusNanos(Math.round(at*1000000)).toString());
                JETime time=new JETime(at);
                positions.add(JE802EarthWebKml.geographic(new Vector3d(station.getXLocation(time),station.getYLocation(time),station.getZLocation(time))));
            }
            for(var p:positions) {
                Element coord=doc.createElementNS(GX,"gx:coord");coord.setTextContent(p.lon()+" "+p.lat()+" "+p.alt());track.appendChild(coord);
            }
            Element path=child(doc,document,"Placemark");path.setAttribute("id","station-"+id+"-path");text(doc,path,"name",name+" — full trajectory");
            text(doc,path,"styleUrl","#axis");
            Element line=child(doc,path,"LineString");text(doc,line,"altitudeMode",model.equals("satellite")?"absolute":"relativeToGround");
            text(doc,line,"coordinates",positions.stream().map(JE802EarthWebKml.Geo::coordinates).collect(java.util.stream.Collectors.joining(" ")));
        }
        return doc;
    }

    static void write(Element animation,List<JE802Station> stations,Document snapshot,Path results,String filename) throws Exception {
        Path playerDirectory = Files.createDirectories(results.resolve("animation"));
        Document doc=build(animation,stations,snapshot);
        var transformer=TransformerFactory.newInstance().newTransformer();
        transformer.setOutputProperty(OutputKeys.ENCODING,"UTF-8");transformer.setOutputProperty(OutputKeys.INDENT,"yes");
        var buffer=new java.io.ByteArrayOutputStream();transformer.transform(new DOMSource(doc),new StreamResult(buffer));
        byte[] bytes=buffer.toByteArray();Files.write(playerDirectory.resolve(filename+"-cesium-track.kml"),bytes);
        Document earthWeb=earthWebTrajectory(snapshot,doc,animation);
        transformer.transform(new DOMSource(earthWeb),new StreamResult(results.resolve(filename+"-trajectory.kml").toFile()));
        try(var stream=JE802TrajectoryExport.class.getResourceAsStream("/cesium-trajectory.html")) {
            if(stream==null) throw new java.io.IOException("Cesium trajectory viewer resource is missing");
            String template=new String(stream.readAllBytes(),StandardCharsets.UTF_8);
            byte[] texture;
            try(var image=JE802TrajectoryExport.class.getResourceAsStream("/earth-blue-marble.png")) {
                if(image==null) throw new java.io.IOException("Bundled Earth texture is missing");
                texture=image.readAllBytes();
            }
            String earthDetail;
            try(var code=JE802TrajectoryExport.class.getResourceAsStream("/earth-detail.js")) {
                if(code==null) throw new java.io.IOException("Detailed Earth renderer is missing");
                earthDetail=new String(code.readAllBytes(),StandardCharsets.UTF_8);
            }
            Instant epoch = emulator.JE802ScenarioTime.start(animation);
            double startMs = stations.get(0).getStatEval().getEvaluationStarttime().getTimeMs();
            double endMs = stations.get(0).getStatEval().getEvaluationEnd().getTimeMs();
            String html=template.replace("__SIMULATION_START__", epoch.plusNanos(Math.round(startMs*1_000_000)).toString())
                    .replace("__SIMULATION_END__", epoch.plusNanos(Math.round(endMs*1_000_000)).toString())
                    .replace("__PERSON_MESH_JSON__", JE802PersonMesh.json())
                    .replace("__TOWER_MESH_JSON__", JE802CellTowerMesh.json())
                    .replace("__BUILDINGS_ENABLED__", String.valueOf("true".equals(animation.getAttribute("showBuildings"))))
                    .replace("__SCENE_LONGITUDE__", String.valueOf(JE802EarthWebKml.number(animation,"baseLongitude",0)))
                    .replace("__SCENE_LATITUDE__", String.valueOf(JE802EarthWebKml.number(animation,"baseLatitude",0)))
                    .replace("__KML_BASE64__",Base64.getEncoder().encodeToString(bytes))
                    .replace("__EARTH_TEXTURE_BASE64__",Base64.getEncoder().encodeToString(texture))
                    .replace("__EARTH_DETAIL_SOURCE__",earthDetail);
            Files.writeString(playerDirectory.resolve(filename+"-cesium.html"),html,StandardCharsets.UTF_8);
        }
    }
    /** Earth Web reads native paths and points; timestamps remain descriptive data, not gx animation. */
    static Document earthWebTrajectory(Document snapshot,Document animated,Element animation) {
        Document output=(Document)snapshot.cloneNode(true);
        Element document=(Element)output.getElementsByTagNameNS(JE802EarthWebKml.NS,"Document").item(0);
        Element paths=child(output,document,"Folder");text(output,paths,"name","Satellite trajectories — Google Earth Web");
        Element samples=child(output,document,"Folder");text(output,samples,"name","Time-stamped positions — enable to inspect");
        text(output,samples,"visibility","0");
        Instant epoch=emulator.JE802ScenarioTime.start(animation);
        Element source=(Element)animated.getElementsByTagNameNS(JE802EarthWebKml.NS,"Document").item(0);
        for(Element placemark:children(source,"Placemark")) {
            if(placemark.getElementsByTagNameNS(JE802EarthWebKml.NS,"LineString").getLength()>0) {
                paths.appendChild(output.importNode(placemark,true));
            }
            var tracks=placemark.getElementsByTagNameNS(GX,"Track");
            if(tracks.getLength()==0) continue;
            Element track=(Element)tracks.item(0);
            String name=placemark.getElementsByTagNameNS(JE802EarthWebKml.NS,"name").item(0).getTextContent();
            String mode=track.getElementsByTagNameNS(JE802EarthWebKml.NS,"altitudeMode").item(0).getTextContent();
            var whens=track.getElementsByTagNameNS(JE802EarthWebKml.NS,"when");
            var coords=track.getElementsByTagNameNS(GX,"coord");
            for(int i=0;i<whens.getLength();i++) {
                String utc=whens.item(i).getTextContent();
                double ms=java.time.Duration.between(epoch,Instant.parse(utc)).toNanos()/1000000.0;
                Element point=child(output,samples,"Placemark");text(output,point,"name",name+" — "+utc);
                text(output,point,"description","UTC: "+utc+"; simulation time: "+ms+" ms. Static position sample; use the Cesium viewer for animation.");
                Element data=child(output,point,"ExtendedData");data(output,data,"time_utc",utc);data(output,data,"simulation_ms",String.valueOf(ms));
                Element geometry=child(output,point,"Point");text(output,geometry,"altitudeMode",mode);
                text(output,geometry,"coordinates",coords.item(i).getTextContent().trim().replaceAll("\\s+",","));
            }
        }
        return output;
    }
    private static Element child(Document doc,Node parent,String name) {
        Element element=doc.createElementNS(JE802EarthWebKml.NS,name);parent.appendChild(element);return element;
    }
    private static void text(Document doc,Node parent,String name,String value) { child(doc,parent,name).setTextContent(value); }
    private static void data(Document doc,Element parent,String name,String value) {
        Element data=child(doc,parent,"Data");data.setAttribute("name",name);text(doc,data,"value",value);
    }
    private static List<Element> children(Element parent,String tag) {
        List<Element> result=new ArrayList<>();
        for(Node n=parent.getFirstChild();n!=null;n=n.getNextSibling()) if(n instanceof Element e && e.getLocalName().equals(tag)) result.add(e);
        return result;
    }
}
