package console;

import java.io.StringReader;
import java.util.Map;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.io.TempDir;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

import static org.junit.jupiter.api.Assertions.*;

class JE802WebConsoleSettingsTest {
    @TempDir Path base;

    private Path scenarioFile() throws Exception {
        Path dir = Files.createDirectories(base.resolve("my-simulations/scenarios/examples"));
        return Files.writeString(dir.resolve("a.xml"), """
                <?xml version="1.0" encoding="UTF-8"?>
                <!DOCTYPE JE802 SYSTEM "../Jemula802XmlScenarioFileConstraints.dtd">
                <JE802>
                  <!-- <JE802Control EmulationDuration_ms="23" /> -->
                  <JE802Control EmulationDuration_ms = '23' showGui="true">
                    <JE802StatEval seed="5" EvaluationInterval_ms="12" Path2Results="results/group/a"/>
                    <JE802Animation generateGoogleEarth="false" />
                  </JE802Control>
                  <JEWirelessChannels />
                </JE802>
                """.replace("\n", "\r\n"));
    }

    @Test void pickerRequiresResultsMatchingTheConfiguredFolderAndScenario() throws Exception {
        Path source = scenarioFile();
        assertFalse(JE802WebConsole.hasScenarioResults(base, source));
        Path folder = Files.createDirectories(base.resolve("results/group/a"));
        Files.writeString(folder.resolve("index.html"), "");
        Path data = folder.resolve("timeline.js");
        Files.writeString(data, "{\"scenario\":\"other.xml\"}");
        assertFalse(JE802WebConsole.hasScenarioResults(base, source));
        Files.writeString(data, "{\"scenario\":\"a.xml\"}");
        assertTrue(JE802WebConsole.hasScenarioResults(base, source));
        Files.writeString(source, "<invalid");
        assertFalse(JE802WebConsole.hasScenarioResults(base, source));
    }

    @Test void savesOnlySelectedAttributesPreservingFormattingAndComments() throws Exception {
        Path source = scenarioFile();
        String xml = Files.readString(source);
        JE802WebConsole.saveSettings(source, Map.of("EmulationDuration_ms","12.5", "seed","-9"));
        assertEquals(xml.replace("'23'", "'12.5'").replace("seed=\"5\"", "seed=\"-9\""), Files.readString(source));
        JE802WebConsole.saveSettings(source, Map.of("Path2Results","group/B & C", "exportTrajectory","true",
                "recordSpectrum","true", "showGui","false"));
        String changed = Files.readString(source);
        assertTrue(changed.contains("results/group/B &amp; C"));
        assertTrue(changed.contains("exportTrajectory=\"true\""));
        assertTrue(changed.contains("recordSpectrum=\"true\"") && changed.contains("receptionModel=\"power\""));
        assertTrue(changed.contains("showGui=\"false\"") && changed.contains("'12.5'"));
    }

    @Test void invalidChangesLeaveOriginalIntact() throws Exception {
        Path source = scenarioFile();
        String xml = Files.readString(source);
        for (var invalid : java.util.List.of(Map.of("seed", "1.2"), Map.of("EvaluationInterval_ms", "0"),
                Map.of("EmulationDuration_ms", "NaN"), Map.of("Path2Results", "../other"), Map.of("showGui", "yes"))) {
            assertThrows(IllegalArgumentException.class, () -> JE802WebConsole.saveSettings(source, invalid));
            assertEquals(xml, Files.readString(source));
        }
        Files.writeString(base.resolve("other.xml"), xml);
        assertThrows(IllegalArgumentException.class, () -> JE802WebConsole.selectedScenario(base, "other.xml"));
        assertEquals(source, JE802WebConsole.selectedScenario(base, "my-simulations/scenarios/examples/a.xml"));
    }

    @Test void clearOnlyRemovesTheConfirmedScenarioOutput() throws Exception {
        Path source = scenarioFile();
        Path dir = Files.createDirectories(base.resolve("results/group/a"));
        Path sibling = Files.writeString(dir.resolveSibling("other.txt"), "keep");
        Files.writeString(dir.resolve("index.html"), "viewer");
        Path data = Files.writeString(dir.resolve("timeline.js"), "{\"scenario\":\"other.xml\"}");
        assertThrows(IllegalArgumentException.class, () -> JE802WebConsole.clearResults(base, source, "group/a"));
        Files.writeString(data, "{\"scenario\":\"a.xml\"}");
        Path nested = Files.writeString(Files.createDirectory(dir.resolve("animation")).resolve("timeline.js"), "another run");
        assertThrows(IllegalArgumentException.class, () -> JE802WebConsole.clearResults(base, source, "group/a"));
        assertThrows(IllegalArgumentException.class, () -> JE802WebConsole.clearResults(base, source, "../group"));
        assertThrows(IllegalArgumentException.class, () -> JE802WebConsole.clearResults(base, source, "group/b"));
        Files.move(nested, nested.resolveSibling("earth.html"));
        JE802WebConsole.clearResults(base, source, "group/a");
        assertFalse(Files.exists(dir));
        assertTrue(Files.exists(sibling) && Files.exists(source));
    }

    private Document scenario(String radio) throws Exception {
        String xml = "<JE802><JE802Control showGui='true'><JE802Animation generateGoogleEarth='true'/>"
                + "</JE802Control><JEWirelessChannels " + radio + "/></JE802>";
        return DocumentBuilderFactory.newInstance().newDocumentBuilder()
                .parse(new InputSource(new StringReader(xml)));
    }

    @Test void eachOutputHasItsOwnSwitch() throws Exception {
        var doc = scenario("receptionModel='legacy'");
        JE802WebConsole.applySettings(doc, Map.of("showGui", "false", "generateGoogleEarth", "false",
                "recordSpectrum", "true", "exportTrajectory", "true"));
        Element animation = (Element) doc.getElementsByTagName("JE802Animation").item(0);
        Element channels = (Element) doc.getElementsByTagName("JEWirelessChannels").item(0);
        assertEquals("false", ((Element) doc.getElementsByTagName("JE802Control").item(0)).getAttribute("showGui"));
        assertEquals("false", animation.getAttribute("generateGoogleEarth"));
        assertEquals("true", animation.getAttribute("exportTrajectory"));
        assertEquals("true", channels.getAttribute("recordSpectrum"));
        assertEquals("power", channels.getAttribute("receptionModel"));
    }

    @Test void disablingSpectrumPreservesTheOriginalReceptionModel() throws Exception {
        for (String model : new String[]{"", "legacy", "power"}) {
            var doc = scenario(model.isEmpty() ? "" : "receptionModel='" + model + "'");
            JE802WebConsole.applySettings(doc, Map.of("recordSpectrum", "false"));
            Element channels = (Element) doc.getElementsByTagName("JEWirelessChannels").item(0);
            assertEquals(model, channels.getAttribute("receptionModel"));
            assertEquals("true", ((Element) doc.getElementsByTagName("JE802Animation").item(0))
                    .getAttribute("generateGoogleEarth"));
        }
    }

    @Test void geometryOnlyRunsCannotEnableSpectrum() throws Exception {
        var doc = scenario("radioEnabled='false'");
        assertThrows(IllegalArgumentException.class,
                () -> JE802WebConsole.applySettings(doc, Map.of("recordSpectrum", "true")));
    }
}
