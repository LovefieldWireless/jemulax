package emulator;

import static org.junit.jupiter.api.Assertions.*;
import java.time.Instant;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;

class JE802ScenarioTimeTest {
    private Element animation(String attributes, String legacy) throws Exception {
        String xml = "<JE802><JE802Control " + attributes + "><JE802Animation " + legacy + "/></JE802Control></JE802>";
        var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(
                new java.io.ByteArrayInputStream(xml.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        return (Element) doc.getElementsByTagName("JE802Animation").item(0);
    }

    @Test void globalStartWinsAndOffsetsNormalize() throws Exception {
        var element = animation("startDateTime='2026-12-15T13:00:00+01:00'",
                "trajectoryEpoch='2026-12-05T12:00:00Z'");
        assertEquals(Instant.parse("2026-12-15T12:00:00Z"), JE802ScenarioTime.start(element));
    }

    @Test void legacyAndAbsentStartRetainTheirDates() throws Exception {
        assertEquals(Instant.parse("2026-12-05T12:00:00Z"),
                JE802ScenarioTime.start(animation("", "trajectoryEpoch='2026-12-05T12:00:00Z'")));
        assertEquals(Instant.parse("2000-01-01T00:00:00Z"), JE802ScenarioTime.start(animation("", "")));
    }

    @Test void invalidGlobalDateFailsEvenWithoutExport() throws Exception {
        var element = animation("startDateTime='yesterday'", "");
        assertThrows(java.time.format.DateTimeParseException.class,
                () -> JE802ScenarioTime.validate(element.getOwnerDocument().getDocumentElement()));
    }
}
