package visualization;

import emulator.JE802ScenarioTime;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import kernel.JETime;
import org.w3c.dom.Element;
import station.JE802Station;
import util.Vector3d;

/** Point-cloud export for large geometry-only constellations, without per-device model meshes. */
final class JE802ConstellationExport {
    private JE802ConstellationExport() {}

    private static JE802EarthWebKml.Geo position(JE802Station station, JETime time) {
        return JE802EarthWebKml.geographic(new Vector3d(station.getXLocation(time),
                station.getYLocation(time), station.getZLocation(time)));
    }

    static void writeSnapshot(Element animation, List<JE802Station> stations, String name, OutputStream stream)
            throws IOException {
        var definitions = animation.getOwnerDocument().getElementsByTagName("JE802Station");
        var out = new BufferedWriter(new OutputStreamWriter(stream, StandardCharsets.UTF_8));
        out.write("<?xml version=\"1.0\" encoding=\"UTF-8\"?><kml xmlns=\"http://www.opengis.net/kml/2.2\"><Document>");
        out.write("<name>" + xml(name) + "</name><description>Real catalogue geometry; radio disabled.</description>");
        for (int i = 0; i < stations.size(); i++) {
            JE802Station station = stations.get(i);
            String label = ((Element) definitions.item(i)).getAttribute("earthName");
            var geo = position(station, station.getStatEval().getEvaluationStarttime());
            out.write("<Placemark><name>" + xml(label)
                    + "</name><Point><altitudeMode>absolute</altitudeMode><coordinates>"
                    + geo.coordinates() + "</coordinates></Point></Placemark>");
        }
        out.write("</Document></kml>");
        out.flush();
    }

    static void writePlayer(Element animation, List<JE802Station> stations, Path results, String name) throws Exception {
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
        for (int i = 0; i < stations.size(); i++) {
            JE802Station station = stations.get(i);
            Element definition = (Element) definitions.item(i);
            String label = definition.getAttribute("earthName");
            boolean satellite = "satellite".equals(definition.getAttribute("earthModel"));
            if (i > 0) data.append(',');
            data.append("{\"name\":"); quote(data, label);
            data.append(",\"satellite\":").append(satellite).append(",\"positions\":[");
            for (int j = 0; j <= steps; j++) {
                var geo = position(station, new JETime(Math.min(end, start + j * interval)));
                if (j > 0) data.append(',');
                data.append(String.format(Locale.US, "%.7f,%.7f,%.2f", geo.lon(), geo.lat(), geo.alt()));
            }
            data.append("]}");
        }
        data.append(']');
        String manifest = animation.getAttribute("catalogueMetadata");
        if (!manifest.isBlank()) {
            String metadata = Files.readString(emulator.JE802Starter.resolveFile(manifest).toPath(), StandardCharsets.UTF_8);
            data.append(",\"catalogue\":").append(metadata.replace("<", "\\u003c"));
            Files.writeString(results.resolve("catalogue-manifest.json"), metadata, StandardCharsets.UTF_8);
            Path orbits = emulator.JE802Starter.resolveFile(manifest).toPath().resolveSibling("orbit-paths.json");
            if (Files.isRegularFile(orbits)) data.append(",\"orbits\":").append(Files.readString(orbits, StandardCharsets.UTF_8).replace("<", "\\u003c"));
        }
        data.append('}');
        Path directory = Files.createDirectories(results.resolve("animation"));
        Files.writeString(directory.resolve(name + "-orbits.json"), data, StandardCharsets.UTF_8);
        JE802EarthPlayer.write(directory, name, animation, start, end, null, data);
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
