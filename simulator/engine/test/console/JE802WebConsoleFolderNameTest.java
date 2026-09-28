package console;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The console's "Results folder" field: a folder under results/, sub-folders
 * included, and never a path that leaves it.
 */
class JE802WebConsoleFolderNameTest {

    @Test
    void plainNamesAndSubFolders_areFine() {
        assertNull(JE802WebConsole.folderNameProblem("Moving_Stations"));
        assertNull(JE802WebConsole.folderNameProblem("WiFi_Multistation/Base"));
        assertNull(JE802WebConsole.folderNameProblem("WiFi_Multistation\\Base"));
        assertEquals("results/WiFi_Multistation/Base", JE802WebConsole.resultsPathFor("WiFi_Multistation\\Base"));
        assertEquals("results/Moving_Stations", JE802WebConsole.resultsPathFor(" Moving_Stations "));
    }

    @Test
    void pathsThatLeaveResults_areRefused_andRunUnderResultsRun() {
        for (String bad : new String[] { "../elsewhere", "a/../../b", "/abs", "\\abs", "a/", "a//b", "./a",
                "C:\\Users\\me\\Desktop\\out", "C:out" }) {
            assertNotNull(JE802WebConsole.folderNameProblem(bad), bad);
            assertEquals("results/run", JE802WebConsole.resultsPathFor(bad), bad);
        }
        assertNotNull(JE802WebConsole.folderNameProblem("  "));
    }
}
