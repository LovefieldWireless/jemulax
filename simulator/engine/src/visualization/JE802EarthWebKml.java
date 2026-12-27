package visualization;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.imageio.ImageIO;
import javax.xml.parsers.DocumentBuilderFactory;
import kernel.JETime;
import layer0_medium.JEWirelessMedium;
import layer1_802Phy.JEAntenna;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import station.JE802Station;
import util.Vector3d;

/** Native KML geometry, following the Bern polygon-device reference. No model importer is needed. */
final class JE802EarthWebKml {
    static final String NS = "http://www.opengis.net/kml/2.2";
    private static final int BEAM_SEGMENTS = 48;
    private static final int HEATMAP_GRID = 24;
    private final Document doc;
    private final Element animation;
    private final List<JE802Station> stations;
    private final JEWirelessMedium medium;
    private final Path results;
    private final String title;
    private final JETime time;
    private final Map<Integer, Element> stationXml = new HashMap<>();

    JE802EarthWebKml(Element animation, List<JE802Station> stations, JEWirelessMedium medium,
            Path results, String title) throws Exception {
        this.doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument();
        this.animation = animation;
        this.stations = stations;
        this.medium = medium;
        this.results = results;
        this.title = title;
        double start = stations.isEmpty() ? 0 : stations.get(0).getStatEval().getEvaluationStarttime().getTimeMs();
        double snapshot = number(animation, "snapshotTime_ms", start);
        if (snapshot < start || (!stations.isEmpty()
                && snapshot >= stations.get(0).getStatEval().getEvaluationEnd().getTimeMs())) {
            throw new IllegalArgumentException("snapshotTime_ms must lie inside the simulation evaluation period");
        }
        time = new JETime(snapshot);
        var definitions = animation.getOwnerDocument().getElementsByTagName("JE802Station");
        for (int i = 0; i < definitions.getLength(); i++) {
            Element station = (Element) definitions.item(i);
            Element mib = (Element) station.getElementsByTagName("MIB802.11-1999").item(0);
            if (mib != null) stationXml.put(Integer.parseInt(mib.getAttribute("dot11MACAddress")), station);
        }
    }

    Document build() throws IOException {
        Element root = element("kml");
        doc.appendChild(root);
        Element document = child(root, "Document");
        text(document, "name", animation.hasAttribute("title") ? animation.getAttribute("title") : title);
        text(document, "description", "JemulaX Google Earth Web snapshot at " + time.getTimeMs()
                + " ms. Devices and antenna beams use native KML polygons. Display sizes may be exaggerated;"
                + " beams illustrate configured antenna geometry, not measured coverage or a validated satellite link budget.");
        style(document, "frame", "ffd9d5cc", "ff584f3e", "1");
        style(document, "dish", "fff0ece7", "00f0ece7", "0");
        style(document, "panel", "ffa68053", "ffd9d5cc", "1");
        style(document, "body", "ff54a9de", "ff584f3e", "1");
        style(document, "beam", "4054a9de", "0054a9de", "0");
        style(document, "axis", "0054a9de", "ff54a9de", "2");
        style(document, "footprint", "0054a9de", "ff54a9de", "3");
        style(document, "ground-black", "ff000000", "00000000", "0");
        style(document, "ground-white", "ffffffff", "00ffffff", "0");
        style(document, "mobile", "ffdfb649", "ff584f3e", "1");
        var towerColors=new java.util.HashSet<String>();
        double[] towerMesh=JE802CellTowerMesh.vertices();
        for(int i=0;i<towerMesh.length;i+=12) {
            int r=(int)towerMesh[i+9],g=(int)towerMesh[i+10],b=(int)towerMesh[i+11];
            String id="tower-"+r+"-"+g+"-"+b;
            if(towerColors.add(id))style(document,id,String.format(Locale.ROOT,"ff%02x%02x%02x",b,g,r),"00000000","0");
        }
        // The player uses the same illustrative radius for fixed and moving omnidirectional radios.
        double omniRadius = Math.min(medium.getCoverageRange_m(), 1000);
        metadata(child(document, "ExtendedData"), "omniRadius_m", String.valueOf(omniRadius));
        Element devices = folder(document, "Devices — native 3D polygons", true);
        Element antennas = folder(document, "Antenna beams and footprints — geometric illustration", true);
        for (JE802Station station : stations) {
            Geo location = position(station);
            Device device = device(station);
            Element scene = folder(devices, device.name(), true);
            Element marker=point(scene, device.name(), location);
            JEAntenna configured=station.getPhy().getAntenna();
            JEAntenna sampled=configured.at(time.getTimeMs(),new Vector3d(station.getXLocation(time),station.getYLocation(time),station.getZLocation(time)));
            Element data=child(marker,"ExtendedData");
            metadata(data,"earthModel",device.type());
            metadata(data,"antennaActivity_ms",station.getPhy().getAntennaActivityJson());
            metadata(data,"earthScale_m",String.valueOf(device.size()));
            metadata(data,"earthHeading_deg",String.valueOf(device.heading()));
            metadata(data,"earthTilt_deg",String.valueOf(device.tilt()));
            metadata(data,"antennaPattern",sampled.isGaussian()?"gaussian":"legacy");
            metadata(data,"gain_dBi",String.valueOf(sampled.getGain_dBi()));
            metadata(data,"beamHalfAngle_deg",String.valueOf(sampled.getApertureAngle()));
            metadata(data,"directionX",String.valueOf(sampled.getDirection().getX()));
            metadata(data,"directionY",String.valueOf(sampled.getDirection().getY()));
            metadata(data,"directionZ",String.valueOf(sampled.getDirection().getZ()));
            if(configured.hasTrace()) metadata(data,"antennaTrace",configured.getTrace().toJson());
            device(scene, location, device);
            antenna(folder(antennas, device.name(), true), station, location, omniRadius);
        }
        if (!"false".equals(animation.getAttribute("showHeatmaps"))) heatmaps(document);
        appendSnapshot(document, new JE802LinksKml(doc, stations, number(animation, "maxThrp", 5)).createDOM());
        // Preserve offered/delivered traffic bars as native cuboids at the selected interval.
        appendSnapshot(document, new JE802KmlGeneratorTrafficBlocks(doc, stations,
                number(animation, "mbPerBlock", 0.5)).createDOM());
        return doc;
    }

    private Device device(JE802Station station) {
        Element config = stationXml.get(station.getMac().getMacAddress());
        String type = config == null ? "auto" : config.getAttribute("earthModel");
        if (type.isEmpty() || type.equals("auto")) type = station.isMobile() ? "mobile" : "accessPoint";
        if (!List.of("satellite", "mobile", "accessPoint", "groundStation", "cellTower").contains(type)) {
            throw new IllegalArgumentException("Unknown earthModel: " + type);
        }
        double size = number(config, "earthScale_m", type.equals("satellite") ? 20000 : type.equals("mobile") ? 1.7 : type.equals("groundStation") || type.equals("cellTower") ? 20 : 4);
        if (type.equals("groundStation")) size = Math.min(size, 20);
        if (size <= 0) throw new IllegalArgumentException("earthScale_m must be positive");
        String name = config != null && config.hasAttribute("earthName") ? config.getAttribute("earthName")
                : "Station " + station.getMac().getMacAddress();
        return new Device(type, name, size, number(config, "earthHeading_deg", 0), number(config, "earthTilt_deg", 0));
    }

    private void device(Element parent, Geo origin, Device device) {
        double size = device.size();
        if (device.type().equals("satellite")) {
            text(parent, "description", "Satellite display size is exaggerated: body width " + size + " m; position is unchanged.");
            box(parent, "Gold spacecraft body", origin, device, 0, 0, 0, size, size * .65, size * .65, "body");
            box(parent, "Solar array support", origin, device, 0, 0, 0, size * 4.8, size * .08, size * .08, "frame");
            for (int side : new int[] {-1, 1}) {
                for (int panel = 0; panel < 2; panel++) {
                    box(parent, (side < 0 ? "West" : "East") + " solar panel " + (panel + 1), origin, device,
                            side * size * (1.15 + panel * .85), 0, 0, size * .75, size * 1.2, size * .04, "panel");
                }
            }
        } else if (device.type().equals("groundStation")) {
            groundStation(parent, origin, device);
        } else if (device.type().equals("mobile")) {
            double[] points=JE802PersonMesh.vertices();
            for (int i=0;i<points.length;i+=9) {
                List<Geo> face=new ArrayList<>();
                for(int j=0;j<9;j+=3) {
                    double x=points[i+j]*size,y=points[i+j+1]*size,z=points[i+j+2]*size;
                    Vector3d local=new Vector3d(x,y,z).rotate(device.tilt(),0).rotate(device.heading(),2);
                    face.add(origin.offset(local.getX(),local.getY(),local.getZ()));
                }
                polygon(parent,"Person triangle "+i/9,face,"mobile","relativeToGround");
            }
        } else if (device.type().equals("cellTower")) {
            double[] mesh=JE802CellTowerMesh.vertices();
            for(int i=0;i<mesh.length;i+=12) {
                List<Geo> face=new ArrayList<>();
                for(int j=0;j<9;j+=3) {
                    Vector3d local=new Vector3d(mesh[i+j]*size,mesh[i+j+1]*size,mesh[i+j+2]*size)
                            .rotate(device.tilt(),0).rotate(device.heading(),2);
                    face.add(origin.offset(local.getX(),local.getY(),local.getZ()));
                }
                polygon(parent,"Original Jemula tower triangle "+i/12,face,
                        "tower-"+(int)mesh[i+9]+"-"+(int)mesh[i+10]+"-"+(int)mesh[i+11],"relativeToGround");
            }
        } else {
            box(parent, "Ground station base", origin, device, 0, 0, size * .04, size * .4, size * .4, size * .08, "frame");
            box(parent, "Antenna mast", origin, device, 0, 0, size * .5, size * .05, size * .05, size, "frame");
            box(parent, "Radio panel", origin, device, 0, 0, size * .85, size * .3, size * .12, size * .3, "panel");
        }
    }

    /** Zenith-facing circular reflector on a single tapered pedestal. Size is dish diameter. */
    private void groundStation(Element parent, Geo origin, Device device) {
        double size = device.size();
        text(parent, "description", "Sky-facing dish: " + size + " m diameter, " + size * .6
                + " m total height; one tapered pedestal. Physical display dimensions, capped at 20 m.");
        Element support = folder(parent, "Single conical pedestal", true);
        Element dish = folder(parent, "Circular sky-facing dish", true);
        List<Geo> base = new ArrayList<>();
        for (int i = 0; i < BEAM_SEGMENTS; i++) {
            double a = i * 2 * Math.PI / BEAM_SEGMENTS;
            double b = (i + 1) * 2 * Math.PI / BEAM_SEGMENTS;
            Geo bottomA = origin.offset(size * .18 * Math.cos(a), size * .18 * Math.sin(a), 0);
            Geo bottomB = origin.offset(size * .18 * Math.cos(b), size * .18 * Math.sin(b), 0);
            Geo topA = origin.offset(size * .08 * Math.cos(a), size * .08 * Math.sin(a), size * .4);
            Geo topB = origin.offset(size * .08 * Math.cos(b), size * .08 * Math.sin(b), size * .4);
            base.add(bottomA);
            polygon(support, "Pedestal side " + i, List.of(bottomA,bottomB,topB,topA), "frame", "relativeToGround");
            for (int ring = 0; ring < 4; ring++) {
                double r0 = ring / 4.0, r1 = (ring + 1) / 4.0;
                List<Geo> face = List.of(dishPoint(origin,size,r0,a,0),dishPoint(origin,size,r1,a,0),
                        dishPoint(origin,size,r1,b,0),dishPoint(origin,size,r0,b,0));
                polygon(dish, "Reflector " + ring + ":" + i, face, "dish", "relativeToGround");
                polygon(dish, "Dish underside " + ring + ":" + i,
                        List.of(dishPoint(origin,size,r0,b,-.02),dishPoint(origin,size,r1,b,-.02),
                                dishPoint(origin,size,r1,a,-.02),dishPoint(origin,size,r0,a,-.02)), "frame", "relativeToGround");
            }
            polygon(dish, "Dish rim " + i, List.of(dishPoint(origin,size,1,a,0),dishPoint(origin,size,1,a,-.02),
                    dishPoint(origin,size,1,b,-.02),dishPoint(origin,size,1,b,0)), "frame", "relativeToGround");
        }
        java.util.Collections.reverse(base);
        polygon(support, "Pedestal bottom", base, "frame", "relativeToGround");
    }

    private static Geo dishPoint(Geo origin, double size, double radius, double angle, double thickness) {
        return origin.offset(size * .5 * radius * Math.cos(angle), size * .5 * radius * Math.sin(angle),
                size * (.4 + .2 * radius * radius + thickness));
    }

    record Geo(double lon, double lat, double alt) {
        String coordinates() { return lon + "," + lat + "," + alt; }
        Geo offset(double east, double north, double up) {
            double latitude = lat + Math.toDegrees(north / Vector3d.earthRadius);
            double longitude = lon + Math.toDegrees(east / (Vector3d.earthRadius * Math.cos(Math.toRadians(lat))));
            return new Geo(longitude, latitude, alt + up);
        }
    }
    private record Device(String type, String name, double size, double heading, double tilt) { }

    private Geo position(JE802Station station) {
        return geographic(new Vector3d(station.getXLocation(time), station.getYLocation(time), station.getZLocation(time)));
    }

    static Geo geographic(Vector3d vector) {
        return new Geo(vector.getLon(), vector.getLat(), Math.abs(vector.getAlt()) < 1e-6 ? 0 : vector.getAlt());
    }

    private void box(Element parent, String name, Geo origin, Device device, double x, double y, double z,
            double width, double depth, double height, String style) {
        List<Geo> vertices = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            Vector3d point = new Vector3d(x + ((i & 1) == 0 ? -width : width) / 2,
                    y + ((i & 2) == 0 ? -depth : depth) / 2,
                    z + ((i & 4) == 0 ? -height : height) / 2);
            point = point.rotate(device.tilt(), 0).rotate(device.heading(), 2);
            vertices.add(origin.offset(point.getX(), point.getY(), point.getZ()));
        }
        // Outward-facing, counterclockwise rings (KML's right-hand rule).
        int[][] faces = {{0,2,3,1}, {4,5,7,6}, {0,1,5,4}, {2,6,7,3}, {0,4,6,2}, {1,3,7,5}};
        Element group = folder(parent, name, true);
        for (int i = 0; i < faces.length; i++) {
            List<Geo> ring = new ArrayList<>();
            for (int index : faces[i]) ring.add(vertices.get(index));
            polygon(group, name + " — face " + (i + 1), ring, style,
                    device.type().equals("satellite") ? "absolute" : "relativeToGround");
        }
    }

    /** First positive ray/sphere hit. A negative discriminant is a beam ray missing Earth. */
    static Vector3d earthIntersection(Vector3d origin, Vector3d direction) {
        Vector3d ray = direction.normalize();
        double b = origin.dot(ray);
        double c = origin.dot(origin) - Vector3d.earthRadius * Vector3d.earthRadius;
        double discriminant = b * b - c;
        if (discriminant < 0) return null;
        double distance = -b - Math.sqrt(discriminant);
        if (distance <= .01) distance = -b + Math.sqrt(discriminant);
        return distance > .01 ? origin.add(ray.scale(distance)) : null;
    }

    private void antenna(Element parent, JE802Station station, Geo location, double radius) {
        Vector3d origin = new Vector3d(station.getXLocation(time), station.getYLocation(time), station.getZLocation(time));
        JEAntenna antenna = station.getPhy().getAntenna().at(time.getTimeMs(),origin);
        if (!antenna.isDirectional()) {
            List<Geo> circle = new ArrayList<>();
            for (int i = 0; i < BEAM_SEGMENTS; i++) {
                double angle = i * 2 * Math.PI / BEAM_SEGMENTS;
                circle.add(location.offset(radius * Math.cos(angle), radius * Math.sin(angle), 0));
            }
            line(parent, "Omnidirectional antenna — illustrative display ring, not a coverage contour", circle, "footprint", "clampToGround", true);
            return;
        }
        Vector3d axis = antenna.getDirectionForLatLon(location.lat(), location.lon(),
                station.getMobility().getTraceHeading(time)).normalize();
        if (axis.getLength() == 0) return;
        Vector3d helper = Math.abs(axis.getZ()) < .9 ? new Vector3d(0, 0, 1) : new Vector3d(1, 0, 0);
        Vector3d u = axis.cross(helper).normalize();
        Vector3d v = axis.cross(u).normalize();
        double angle = Math.toRadians(antenna.getApertureAngle());
        if (angle <= 0 || angle >= Math.PI / 2) {
            line(parent, "Antenna axis (wide or zero-width beam)", List.of(location,
                    geographic(origin.add(axis.scale(Math.min(medium.getCoverageRange_m(), 5000))))), "axis", "absolute", false);
            return;
        }
        List<Geo> ring = new ArrayList<>();
        boolean allHitGround = true;
        for (int i = 0; i < BEAM_SEGMENTS; i++) {
            double phase = i * 2 * Math.PI / BEAM_SEGMENTS;
            Vector3d ray = axis.scale(Math.cos(angle)).add(u.scale(Math.sin(angle) * Math.cos(phase)))
                    .add(v.scale(Math.sin(angle) * Math.sin(phase)));
            Vector3d hit = location.alt() > 1 ? earthIntersection(origin, ray) : null;
            if (hit == null) {
                allHitGround = false;
                hit = origin.add(ray.scale(Math.min(medium.getCoverageRange_m(), 5000)));
            }
            ring.add(geographic(hit));
        }
        text(parent, "description", "Full beam opening " + (2 * antenna.getApertureAngle())
                + (antenna.isGaussian()?" degrees at the half-power (3 dB) boundary. Ideal circular Gaussian, unity efficiency; ":" degrees. Geometric cone; ") + "Earth intersection uses the simulator's spherical Earth.");
        for (int i = 0; i < ring.size(); i++) {
            polygon(parent, "Beam panel " + (i + 1), List.of(location, ring.get((i + 1) % ring.size()), ring.get(i)), "beam", "absolute");
        }
        line(parent, allHitGround ? "Ground footprint" : "Beam display boundary (range limited)", ring,
                "footprint", allHitGround ? "clampToGround" : "absolute", true);
        Vector3d axisHit = location.alt() > 1 ? earthIntersection(origin, axis) : null;
        line(parent, "Beam axis", List.of(location, geographic(axisHit != null ? axisHit
                : origin.add(axis.scale(Math.min(medium.getCoverageRange_m(), 5000))))), "axis", "absolute", false);
    }

    private void heatmaps(Element parent) throws IOException {
        double requestedGrid=number(animation,"heatmapMaxGrid",HEATMAP_GRID);
        if(requestedGrid!=Math.rint(requestedGrid)||requestedGrid<1||requestedGrid>128)
            throw new IllegalArgumentException("heatmapMaxGrid must be an integer from 1 to 128");
        int gridLimit=(int)requestedGrid;
        List<JE802Station> sources="fixed".equals(animation.getAttribute("heatmapSources"))
                ? stations.stream().filter(station->!station.isMobile()).toList() : stations;
        if(sources.isEmpty())throw new IllegalArgumentException("heatmapSources requires at least one matching station");
        Element legacy = new JE802KmlGeneratorHeatMap(doc, sources, title,
                number(animation, "PixelSize_m", 20), number(animation, "maxTxdBm", -30),
                number(animation, "minTxdBm", -100), medium, results.toString()).createDOM();
        Element maps = folder(parent, "Ground heatmaps — sampled native polygons", true);
        var overlays = legacy.getElementsByTagName("GroundOverlay");
        for (int n = 0; n < overlays.getLength(); n++) {
            Element overlay = (Element) overlays.item(n);
            String href = overlay.getElementsByTagName("href").item(0).getTextContent();
            BufferedImage image = ImageIO.read(results.resolve(href).toFile());
            if (image == null) throw new IOException("Cannot read generated heatmap " + href);
            Element sourceFolder = (Element) overlay.getParentNode();
            String name = sourceFolder.getElementsByTagName("name").item(0).getTextContent();
            double north = value(overlay, "north"), south = value(overlay, "south");
            double east = value(overlay, "east"), west = value(overlay, "west");
            if (n == 0) {
                polygon(folder(maps, "Black ground plane", false), "Black ground plane",
                        List.of(new Geo(west,south,0),new Geo(east,south,0),new Geo(east,north,0),new Geo(west,north,0)),
                        "ground-black", "clampToGround");
                polygon(folder(maps, "White ground plane", true), "White ground plane",
                        List.of(new Geo(west,south,0),new Geo(east,south,0),new Geo(east,north,0),new Geo(west,north,0)),
                        "ground-white", "clampToGround");
            }
            Element layer = folder(maps, name, n == 0);
            int columns = Math.min(gridLimit, image.getWidth()), rows = Math.min(gridLimit, image.getHeight());
            for (int y = 0; y < rows; y++) {
                for (int x = 0; x < columns; x++) {
                    int color = image.getRGB(Math.min(image.getWidth()-1, (int)((x+.5)*image.getWidth()/columns)),
                            Math.min(image.getHeight()-1, (int)((y+.5)*image.getHeight()/rows)));
                    if ((color >>> 24) == 0) continue;
                    double x0 = west + (east-west)*x/columns, x1 = west + (east-west)*(x+1)/columns;
                    double y0 = north - (north-south)*(y+1)/rows, y1 = north - (north-south)*y/rows;
                    Element placemark = polygon(layer, name + " sample", List.of(new Geo(x0,y0,0),new Geo(x1,y0,0),
                            new Geo(x1,y1,0),new Geo(x0,y1,0)), null, "clampToGround");
                    Element style = child(placemark, "Style");
                    placemark.insertBefore(style, direct(placemark, "Polygon"));
                    Element edge = child(style, "LineStyle");
                    text(edge, "color", "00000000"); text(edge, "width", "0");
                    Element poly = child(style, "PolyStyle");
                    text(poly, "color", String.format(Locale.ROOT, "%02x%02x%02x%02x", Math.min(color>>>24,150), color&255, (color>>8)&255, (color>>16)&255));
                    text(poly, "fill", "1");
                    text(poly, "outline", "0");
                }
            }
        }
    }

    // Convert legacy numeric result layers at one interval. Drop desktop time
    // controls and hidden-child styles, and replace traffic-block meshes.
    private void appendSnapshot(Element target, Element source) {
        Element span = direct(source, "TimeSpan");
        if (span != null && (time.getTimeMs() < value(span,"begin") || time.getTimeMs() >= value(span,"end"))) return;
        String tag = source.getTagName();
        if (tag.equals("TimeSpan") || tag.equals("styleUrl") || tag.equals("ListStyle")) return;
        if (tag.equals("Placemark") && direct(source,"Model") != null) {
            Element model = direct(source,"Model");
            Element location = direct(model,"Location");
            Geo origin = new Geo(value(location,"longitude"), value(location,"latitude"), value(location,"altitude"));
            boolean lost = model.getElementsByTagName("href").item(0).getTextContent().contains("redBlock");
            box(target, lost ? "Offered traffic (not delivered)" : "Delivered traffic", origin,
                    new Device("block", "traffic", 1,0,0), 0,0,.25, .5,.5,.5, lost ? "body" : "frame");
            return;
        }
        Element copy = child(target, tag);
        for (Node node = source.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) appendSnapshot(copy, element);
            else copy.appendChild(doc.importNode(node, true));
        }
        if (tag.equals("Placemark")) {
            Element geometry = direct(copy, "LineString");
            Element style = direct(copy, "Style");
            if (geometry != null && style != null) copy.insertBefore(style, geometry);
        }
    }

    private void style(Element parent, String id, String fill, String edge, String width) {
        Element style = child(parent,"Style"); style.setAttribute("id",id);
        Element line = child(style,"LineStyle"); text(line,"color",edge); text(line,"width",width);
        Element polygon = child(style,"PolyStyle"); text(polygon,"color",fill); text(polygon,"fill","1");
        text(polygon,"outline",width.equals("0") ? "0" : "1");
    }
    private Element folder(Element parent, String name, boolean visible) {
        Element folder = child(parent,"Folder"); text(folder,"name",name);
        if (!visible) text(folder,"visibility","0");
        return folder;
    }
    private Element point(Element parent, String name, Geo location) {
        Element placemark = child(parent,"Placemark"); text(placemark,"name",name);
        Element markerStyle=child(placemark,"Style");
        text(child(markerStyle,"IconStyle"),"scale","0");
        Element point = child(placemark,"Point"); text(point,"altitudeMode",location.alt() > 0 ? "absolute" : "clampToGround");
        text(point,"coordinates",location.coordinates());
        return placemark;
    }
    private void metadata(Element parent,String name,String value) {
        Element data=child(parent,"Data");data.setAttribute("name",name);text(data,"value",value);
    }
    private Element polygon(Element parent, String name, List<Geo> ring, String style, String mode) {
        Element placemark = child(parent,"Placemark"); text(placemark,"name",name);
        if (style != null) text(placemark,"styleUrl","#"+style);
        Element polygon = child(placemark,"Polygon"); text(polygon,"altitudeMode",mode);
        if (mode.equals("clampToGround")) text(polygon,"tessellate","1");
        Element boundary = child(polygon,"outerBoundaryIs");
        text(child(boundary,"LinearRing"),"coordinates",coordinates(ring,true));
        return placemark;
    }
    private void line(Element parent, String name, List<Geo> points, String style, String mode, boolean close) {
        Element placemark = child(parent,"Placemark"); text(placemark,"name",name); text(placemark,"styleUrl","#"+style);
        Element line = child(placemark,"LineString"); text(line,"altitudeMode",mode); text(line,"coordinates",coordinates(points,close));
    }
    private static String coordinates(List<Geo> points, boolean close) {
        StringBuilder value = new StringBuilder();
        for (Geo point : points) value.append(point.coordinates()).append(' ');
        if (close) value.append(points.get(0).coordinates());
        return value.toString().trim();
    }
    private Element element(String name) { return doc.createElementNS(NS,name); }
    private Element child(Element parent, String name) { Element node = element(name); parent.appendChild(node); return node; }
    private void text(Element parent, String name, String value) { child(parent,name).setTextContent(value); }
    private static Element direct(Element parent, String name) {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element e && e.getTagName().equals(name)) return e;
        }
        return null;
    }
    private static double value(Element parent, String tag) {
        return Double.parseDouble(parent.getElementsByTagName(tag).item(0).getTextContent());
    }
    static double number(Element element, String name, double fallback) {
        double value = element != null && element.hasAttribute(name) ? Double.parseDouble(element.getAttribute(name)) : fallback;
        if (!Double.isFinite(value)) throw new IllegalArgumentException(name + " must be finite");
        return value;
    }
}
