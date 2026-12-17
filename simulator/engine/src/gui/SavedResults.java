package gui;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/** Shared discovery for the console and the offline saved-simulation picker. */
public final class SavedResults {
    private static final Pattern RUN_TIME = Pattern.compile("\"runStartedAt\"\\s*:\\s*([0-9]+)");
    private static final String CATALOG = "jemulax-runs.js";

    private SavedResults() {}

    public record Run(Path page, long timestamp) {
        public String name() {
            return page.getParent().getFileName().toString();
        }
    }

    public static Path savedPage(Path folder) {
        Path index = folder.resolve(JE802TimelineRecorder.RESULTS_PAGE);
        return Files.isRegularFile(index, LinkOption.NOFOLLOW_LINKS) ? index : folder.resolve("timeline.html");
    }

    /** Retain the simulation's wall-clock start time when a page is refreshed. */
    public static long savedResultTime(Path folder) throws IOException {
        Path data = folder.resolve("timeline.js");
        if (!Files.isRegularFile(data, LinkOption.NOFOLLOW_LINKS)) {
            return Files.getLastModifiedTime(savedPage(folder)).toMillis();
        }
        try (var input = Files.newInputStream(data)) {
            String header = new String(input.readNBytes(4096), StandardCharsets.UTF_8);
            var match = RUN_TIME.matcher(header);
            if (match.find()) {
                try {
                    return Long.parseLong(match.group(1));
                } catch (NumberFormatException ignored) {
                    // Treat an invalid timestamp like a legacy run.
                }
            }
        }
        return Files.getLastModifiedTime(data).toMillis();
    }

    public static List<Run> list(Path parent) throws IOException {
        List<Run> runs = new ArrayList<>();
        try (var folders = Files.newDirectoryStream(parent)) {
            for (Path folder : folders) {
                if (!Files.isDirectory(folder, LinkOption.NOFOLLOW_LINKS)) continue;
                Path page = savedPage(folder);
                if (!Files.isRegularFile(page, LinkOption.NOFOLLOW_LINKS)
                        || !Files.isRegularFile(folder.resolve("timeline.js"), LinkOption.NOFOLLOW_LINKS)) continue;
                runs.add(new Run(page, savedResultTime(folder)));
            }
        }
        runs.sort(Comparator.comparingLong(Run::timestamp).reversed().thenComparing(Run::name));
        return runs;
    }

    /** A file: page can load a classic script, but cannot enumerate its sibling folders. */
    public static void updateCatalog(Path resultsRoot, Path run) throws IOException {
        Path root = resultsRoot.toAbsolutePath().normalize();
        Path folder = run.toAbsolutePath().normalize();
        if (!folder.startsWith(root) || folder.equals(root) || !folder.toRealPath().startsWith(root.toRealPath())) return;
        Path parent = folder.getParent();
        Path target = parent.resolve(CATALOG);
        Path temp = Files.createTempFile(parent, ".jemulax-runs-", ".tmp");
        try {
            try (Writer out = Files.newBufferedWriter(temp, StandardCharsets.UTF_8)) {
                out.write("window.JEMULAX_SAVED_RUNS = [");
                boolean first = true;
                for (Run item : list(parent)) {
                    if (!first) out.write(',');
                    first = false;
                    out.write("\n{\"name\":");
                    JE802TimelineRecorder.writeJsonString(out, item.name());
                    out.write(",\"timestamp\":" + item.timestamp() + ",\"page\":");
                    JE802TimelineRecorder.writeJsonString(out, item.page().getFileName().toString());
                    out.write('}');
                }
                out.write("\n];\n");
            }
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }
}
