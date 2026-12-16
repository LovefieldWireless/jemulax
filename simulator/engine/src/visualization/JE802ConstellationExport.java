package visualization;

import emulator.JE802ScenarioTime;
import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import kernel.JETime;
import org.w3c.dom.Element;
import station.JE802Station;
import util.Vector3d;

/** Point-cloud export for large geometry-only constellations, without per-device model meshes. */
final class JE802ConstellationExport {
    private JE802ConstellationExport() {}

    static void write(Element animation, List<JE802Station> stations, Path results, String name) throws Exception {
        if (stations.isEmpty()) throw new IllegalArgumentException("Constellation needs stations");
        double start = stations.get(0).getStatEval().getEvaluationStarttime().getTimeMs();
        double end = stations.get(0).getStatEval().getEvaluationEnd().getTimeMs();
        double interval = JE802EarthWebKml.number(animation, "trajectoryInterval_ms", 10000);
        if (interval <= 0 || end <= start || (end - start) / interval > 10000)
            throw new IllegalArgumentException("Constellation needs 2..10001 time samples");
        int steps = (int) Math.ceil((end - start) / interval);
        var definitions = animation.getOwnerDocument().getElementsByTagName("JE802Station");
        StringBuilder data = new StringBuilder("{\"epoch\":");
        quote(data, JE802ScenarioTime.start(animation).toString());
        data.append(",\"times\":[");
        for (int j = 0; j <= steps; j++) {
            if (j > 0) data.append(',');
            data.append(Math.min(end, start + j * interval) / 1000);
        }
        data.append("],\"nodes\":[");
        Path kml = results.resolve(name + ".kml");
        try (BufferedWriter out = Files.newBufferedWriter(kml, StandardCharsets.UTF_8)) {
            out.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?><kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document>");
            out.write("<name>" + xml(name) + "</name><description>Real catalogue geometry; radio disabled.</description>");
            for (int i = 0; i < stations.size(); i++) {
                JE802Station station = stations.get(i);
                Element definition = (Element) definitions.item(i);
                String label = definition.getAttribute("earthName");
                boolean satellite = "satellite".equals(definition.getAttribute("earthModel"));
                if (i > 0) data.append(',');
                data.append("{\"name\":"); quote(data, label);
                data.append(",\"satellite\":").append(satellite).append(",\"positions\":[");
                for (int j = 0; j <= steps; j++) {
                    JETime time = new JETime(Math.min(end, start + j * interval));
                    var geo = JE802EarthWebKml.geographic(new Vector3d(station.getXLocation(time),
                            station.getYLocation(time), station.getZLocation(time)));
                    if (j > 0) data.append(',');
                    data.append(String.format(Locale.US, "%.7f,%.7f,%.2f", geo.lon(), geo.lat(), geo.alt()));
                    if (j == 0) out.write("<Placemark><name>" + xml(label)
                            + "</name><Point><altitudeMode>absolute</altitudeMode><coordinates>"
                            + geo.coordinates() + "</coordinates></Point></Placemark>");
                }
                data.append("]}");
            }
            out.write("</Document></kml>");
        }
        data.append(']');
        String manifest = animation.getAttribute("catalogueMetadata");
        if (!manifest.isBlank()) {
            String metadata = Files.readString(emulator.JE802Starter.resolveFile(manifest).toPath(), StandardCharsets.UTF_8);
            data.append(",\"catalogue\":").append(metadata.replace("<", "\\u003c"));
            Files.writeString(results.resolve("catalogue-manifest.json"), metadata, StandardCharsets.UTF_8);
            Path orbits = emulator.JE802Starter.resolveFile(manifest).toPath().resolveSibling("orbit-paths.json");
            if (Files.isRegularFile(orbits)) data.append(",\"orbits\":").append(Files.readString(orbits, StandardCharsets.UTF_8));
        }
        data.append('}');
        Path directory = Files.createDirectories(results.resolve("animation"));
        Files.writeString(directory.resolve(name + "-orbits.json"), data, StandardCharsets.UTF_8);
        try (var zip = new ZipOutputStream(Files.newOutputStream(results.resolve(name + ".kmz")))) {
            zip.putNextEntry(new ZipEntry("doc.kml"));
            Files.copy(kml, zip);
            zip.closeEntry();
        }
        String template;
        try (var stream = JE802ConstellationExport.class.getResourceAsStream("/cesium-constellation.html")) {
            if (stream == null) throw new IllegalStateException("Constellation viewer missing");
            template = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
        try (var texture = JE802ConstellationExport.class.getResourceAsStream("/earth-blue-marble.png")) {
            if (texture == null) throw new IllegalStateException("Earth texture missing");
            template = template.replace("__EARTH_TEXTURE__", Base64.getEncoder().encodeToString(texture.readAllBytes()));
        }
        Files.writeString(directory.resolve(name + "-cesium.html"),
                template.replace("__CONSTELLATION_DATA__", data), StandardCharsets.UTF_8);
    }

    private static void quote(StringBuilder out, String value) {
        out.append('"');
        for (char c : value.toCharArray()) {
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '<' -> out.append("\\u003c");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> { if (c < 32) out.append(String.format("\\u%04x", (int) c)); else out.append(c); }
            }
        }
        out.append('"');
    }

    private static String xml(String value) {
        return value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}
