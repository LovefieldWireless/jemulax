package visualization;

import emulator.JE802ScenarioTime;
import emulator.JE802Starter;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Base64;
import java.util.zip.GZIPInputStream;
import org.w3c.dom.Element;

/** Bundle the shared WebGL player and its data for both file and HTTP playback. */
final class JE802EarthPlayer {
    static final String SUFFIX = "-earth.html";

    private JE802EarthPlayer() {}

    private static byte[] resource(String name) throws IOException {
        try (var stream = JE802EarthPlayer.class.getResourceAsStream("/" + name)) {
            if (stream == null) throw new IOException("Missing Earth player resource " + name);
            return stream.readAllBytes();
        }
    }

    private static String text(String name) throws IOException {
        return new String(resource(name), StandardCharsets.UTF_8);
    }

    private static boolean campus(Element animation) {
        return "true".equals(animation.getAttribute("showBuildings"))
                && Math.abs(JE802EarthWebKml.number(animation,"baseLongitude",0)-8.5482) < .003
                && Math.abs(JE802EarthWebKml.number(animation,"baseLatitude",0)-47.3764) < .002;
    }

    private static String buildings(Element animation) throws IOException {
        if (!"true".equals(animation.getAttribute("showBuildings"))) return "";
        String file = animation.getAttribute("buildingMesh");
        if (!file.isBlank()) {
            // Only package a local JemulaX mesh. A missing or mismatched
            // optional layer should not prevent the rest of the export.
            Path path = JE802Starter.resolveFile(file).toPath();
            try (var input = Files.newInputStream(path);
                    var header = new DataInputStream(new GZIPInputStream(input))) {
                if (header.readInt() != 0x4a584231) throw new IOException("Expected JXB1");
                return Base64.getEncoder().encodeToString(Files.readAllBytes(path));
            } catch (IOException problem) {
                System.err.println("Skipping building mesh " + file + " (" + problem.getMessage() + ")");
                return "";
            }
        }
        // The bundled campus extract covers the ETH example. Never transplant
        // it into an unrelated scene.
        if (campus(animation)) {
            return Base64.getEncoder().encodeToString(resource("eth-zurich.gz"));
        }
        return "";
    }

    static void write(Path directory, String name, Element animation, double startMs, double endMs,
            byte[] track, CharSequence constellation) throws Exception {
        Instant epoch = JE802ScenarioTime.start(animation);
        String template = text("earth/player.html")
                .replace("__ICON__", Base64.getEncoder().encodeToString(resource("earth/favicon.ico")))
                .replace("__GEOMETRY__", text("earth/geometry.js"))
                .replace("__MODELS__", text("earth/models.js"))
                .replace("__TERRAIN__", text("earth/terrain.js"))
                .replace("__TILE_CACHE__", text("earth/tile-cache.js"))
                .replace("__TILES__", text("earth/tiles.js"))
                .replace("__BUILDING_DECODER__", text("earth/building-decoder.js"))
                .replace("__DRACO_LICENSE__", text("earth/draco-LICENSE.txt"))
                .replace("__DRACO_DECODER__", text("earth/draco_decoder_nodejs.js"))
                .replace("__SWISS_WORKER__", text("earth/swiss-worker.js"))
                .replace("__SWISS_BUILDINGS__", text("earth/swiss-buildings.js"))
                .replace("__SWISS_LAYERS__", text("earth/swiss-layers.js"))
                .replace("__DRACO_WASM__", Base64.getEncoder().encodeToString(resource("earth/draco_decoder.wasm")))
                .replace("__ONLINE_BUILDINGS__", text("earth/buildings.js"))
                .replace("__RENDERER__", text("earth/renderer.js"))
                .replace("__PLAYER__", text("earth/player.js"))
                .replace("__SWISS_LAYER_INDEX__", Base64.getEncoder().encodeToString(resource("earth/swiss-layers.gz")))
                .replace("__SWISS_INDEX__", Base64.getEncoder().encodeToString(resource("earth/swiss-buildings.gz")))
                .replace("__SIMULATION_EPOCH__", epoch.toString())
                .replace("__SIMULATION_START__", epoch.plusNanos(Math.round(startMs * 1_000_000)).toString())
                .replace("__SIMULATION_END__", epoch.plusNanos(Math.round(endMs * 1_000_000)).toString())
                .replace("__PERSON_MESH_JSON__", track == null ? "[]" : JE802PersonMesh.json())
                .replace("__TOWER_MESH_JSON__", track == null ? "[]" : JE802CellTowerMesh.json())
                .replace("__BUILDINGS_ENABLED__", String.valueOf("true".equals(animation.getAttribute("showBuildings"))))
                .replace("__BUILDING_MESH__", buildings(animation))
                .replace("__HEIGHT_GRID__", Base64.getEncoder().encodeToString(resource("earth/terrain.gz")))
                .replace("__SWISS_TEXTURE__", Base64.getEncoder().encodeToString(resource("earth/swiss.jpg")))
                .replace("__ALPS_TEXTURE__", Base64.getEncoder().encodeToString(resource("earth/jungfrau.jpg")))
                .replace("__CAMPUS_PHOTO__", campus(animation)
                        ? Base64.getEncoder().encodeToString(resource("earth/eth-swissimage.jpg")) : "")
                .replace("__EARTH_TEXTURE__", Base64.getEncoder().encodeToString(resource("earth/blue-marble.jpg")))
                .replace("__NIGHT_TEXTURE__", Base64.getEncoder().encodeToString(resource("earth/black-marble.jpg")))
                .replace("__KML_BASE64__", track == null ? "" : Base64.getEncoder().encodeToString(track))
                .replace("__CONSTELLATION_DATA__", constellation == null ? "" : constellation);
        Files.writeString(directory.resolve(name + SUFFIX), template, StandardCharsets.UTF_8);
    }
}
