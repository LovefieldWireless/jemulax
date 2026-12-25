package console;

import static org.junit.jupiter.api.Assertions.*;
import gui.SavedResults;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JE802WebConsoleSavedTimeTest {
    @TempDir Path folder;

    @Test void selected_scenario_uses_its_configured_folder_and_recorded_xml() throws Exception {
        Path source = folder.resolve("my-simulations/scenarios/examples/Sample.xml");
        String output = "group/Run #2";
        Path dir = Files.createDirectories(folder.resolve("results").resolve(output));
        Files.writeString(dir.resolve("timeline.html"), "legacy");
        assertEquals("", JE802WebConsole.savedViewerUrl(folder, output, source));
        Path data = Files.writeString(dir.resolve("timeline.js"),
                "window.JEMULA_TIMELINE={\"scenario\":\"file:/tmp/my-simulations/scenarios/examples/Sample.xml\"};");
        assertEquals("/saved/group/Run%20%232/timeline.html", JE802WebConsole.savedViewerUrl(folder, output, source));
        assertEquals("", JE802WebConsole.savedViewerUrl(folder, output, folder.resolve("my-simulations/scenarios/other/Sample.xml")));
        Files.writeString(dir.resolve("index.html"), "viewer");
        Files.writeString(data, "window.JEMULA_TIMELINE={\"scenario\":\"file:/tmp/console-runs/run-1/Sample.xml\"};");
        assertEquals("/saved/group/Run%20%232/index.html", JE802WebConsole.savedViewerUrl(folder, output, source));
        assertEquals("", JE802WebConsole.savedViewerUrl(folder, output, source.resolveSibling("Other.xml")));
        assertEquals("", JE802WebConsole.savedViewerUrl(folder, "../results/" + output, source));
    }

    @Test void saved_runs_prefer_index_and_still_support_older_folders() throws Exception {
        Path legacy = Files.writeString(folder.resolve("timeline.html"), "old viewer");
        assertEquals(legacy, SavedResults.savedPage(folder));
        Path index = Files.writeString(folder.resolve("index.html"), "results");
        Files.setLastModifiedTime(index, FileTime.fromMillis(1760000000000L));
        assertEquals(index, SavedResults.savedPage(folder));
        assertEquals(1760000000000L, SavedResults.savedResultTime(folder));
    }
    @Test void explicit_run_time_survives_later_viewer_edits() throws Exception {
        Files.writeString(folder.resolve("timeline.js"), "window.JEMULA_TIMELINE={\"runStartedAt\":1760000000123};");
        Files.setLastModifiedTime(folder.resolve("timeline.js"), FileTime.fromMillis(1800000000000L));
        assertEquals(1760000000123L, SavedResults.savedResultTime(folder));
    }
    @Test void older_runs_use_data_file_time_instead_of_refreshed_html() throws Exception {
        Files.writeString(folder.resolve("timeline.js"), "window.JEMULA_TIMELINE={};");
        Files.writeString(folder.resolve("timeline.html"), "viewer");
        Files.setLastModifiedTime(folder.resolve("timeline.js"), FileTime.fromMillis(1760000000000L));
        Files.setLastModifiedTime(folder.resolve("timeline.html"), FileTime.fromMillis(1800000000000L));
        assertEquals(1760000000000L, SavedResults.savedResultTime(folder));
    }

    @Test void offline_catalog_follows_siblings_and_skips_unrelated_folders() throws Exception {
        Path parent = Files.createDirectories(folder.resolve("results/group"));
        Path a = Files.createDirectory(parent.resolve("First run"));
        Path b = Files.createDirectory(parent.resolve("Second #1"));
        Files.writeString(a.resolve("timeline.html"), "old viewer");
        Files.writeString(a.resolve("timeline.js"), "window.JEMULA_TIMELINE={\"runStartedAt\":100};");
        Files.writeString(b.resolve("index.html"), "viewer");
        Files.writeString(b.resolve("timeline.js"), "window.JEMULA_TIMELINE={\"runStartedAt\":200};");
        Files.writeString(Files.createDirectory(parent.resolve("unrelated")).resolve("index.html"), "other");
        Path catalog = parent.resolve("jemulax-runs.js");
        SavedResults.updateCatalog(folder.resolve("another-root"), b);
        assertFalse(Files.exists(catalog));
        SavedResults.updateCatalog(folder.resolve("results"), b);
        String js = Files.readString(catalog);
        assertTrue(js.contains("Second #1") && js.contains("First run"));
        assertTrue(js.indexOf("Second #1") < js.indexOf("First run"));
        assertTrue(js.contains("timeline.html") && js.contains("index.html"));
        assertFalse(js.contains("unrelated"));
        Files.delete(a.resolve("timeline.html"));
        SavedResults.updateCatalog(folder.resolve("results"), b);
        assertFalse(Files.readString(catalog).contains("First run"));
    }
}
