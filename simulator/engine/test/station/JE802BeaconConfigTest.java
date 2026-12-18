package station;

import static org.junit.jupiter.api.Assertions.*;
import java.io.StringReader;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.xml.sax.InputSource;

class JE802BeaconConfigTest {
  static Element element(String attributes) throws Exception {
    return DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(new InputSource(new StringReader("<JE802SME " + attributes + "/>"))).getDocumentElement();
  }

  @Test void omittedSettingsAreDisabled() throws Exception {
    assertFalse(JE802BeaconConfig.read(element("")).enabled());
    assertFalse(JE802BeaconConfig.read(element("role='ap' beaconEnabled='false'")).enabled());
  }

  @Test void enabledDefaultsAreOneSecondLongPayloadAndZeroFixedCw() throws Exception {
    var config = JE802BeaconConfig.read(element("role='ap' beaconEnabled='true'"));
    assertTrue(config.enabled());
    assertEquals(1000, config.intervalMs());
    assertEquals(1000, config.sizeBytes());
    assertEquals(0, config.contentionWindow());
    assertEquals(0, config.startMs());
  }

  @Test void invalidOrNonApBeaconRequestsFail() {
    for (String attributes : new String[] {"beaconEnabled='true'", "role='router'",
        "beaconEnabled='yes'", "beaconInterval_ms='0'", "beaconInterval_ms='0.0001'",
        "beaconInterval_ms='NaN'", "beaconSize_byte='2305'", "beaconSize_byte='1.5'",
        "beaconCw='-1'", "beaconCw='1.5'", "beaconStart_ms='-1'", "beaconStop_ms='0'"}) {
      assertThrows(IllegalArgumentException.class, () -> JE802BeaconConfig.read(element(attributes)), attributes);
    }
  }
}
