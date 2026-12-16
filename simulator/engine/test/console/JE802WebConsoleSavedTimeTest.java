package console;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JE802WebConsoleSavedTimeTest {
    @TempDir Path folder;
    @Test void explicit_run_time_survives_later_viewer_edits() throws Exception {
        Files.writeString(folder.resolve("timeline.js"), "window.JEMULA_TIMELINE={\"runStartedAt\":1760000000123};");
        Files.setLastModifiedTime(folder.resolve("timeline.js"), FileTime.fromMillis(1800000000000L));
        assertEquals(1760000000123L, JE802WebConsole.savedResultTime(folder));
    }
    @Test void older_runs_use_data_file_time_instead_of_refreshed_html() throws Exception {
        Files.writeString(folder.resolve("timeline.js"), "window.JEMULA_TIMELINE={};");
        Files.writeString(folder.resolve("timeline.html"), "viewer");
        Files.setLastModifiedTime(folder.resolve("timeline.js"), FileTime.fromMillis(1760000000000L));
        Files.setLastModifiedTime(folder.resolve("timeline.html"), FileTime.fromMillis(1800000000000L));
        assertEquals(1760000000000L, JE802WebConsole.savedResultTime(folder));
    }
}
