package station;

import static org.junit.jupiter.api.Assertions.*;
import emulator.JE802Control;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.xml.parsers.DocumentBuilderFactory;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.w3c.dom.Element;

/** Real PHY delivery must reach the receiver SME without creating IP packets or ACKs. */
class JE802BeaconReceptionTest {
  @TempDir Path temporary;

  @ParameterizedTest
  @ValueSource(strings = {"legacy", "power"})
  @SuppressWarnings("unchecked")
  void receivedBroadcastBeaconsReachTheStationManagementEntity(String model) throws Exception {
    Path root = Path.of("").toAbsolutePath();
    while (root != null && !Files.exists(root.resolve("my-simulations/scenarios/examples/HelloWorld_FourStations.xml"))) {
      root = root.getParent();
    }
    assertNotNull(root);
    var doc = DocumentBuilderFactory.newInstance().newDocumentBuilder()
        .parse(root.resolve("my-simulations/scenarios/examples/HelloWorld_FourStations.xml").toFile());
    Element scenario = doc.getDocumentElement();
    var stations = doc.getElementsByTagName("JE802Station");
    while (stations.getLength() > 2) scenario.removeChild(stations.item(2));
    for (int i = 0; i < 2; i++) {
      Element station = (Element) stations.item(i);
      var traffic = station.getElementsByTagName("JE802TrafficGen");
      while (traffic.getLength() > 0) station.removeChild(traffic.item(0));
      Element mobility = (Element) station.getElementsByTagName("JE802Mobility").item(0);
      mobility.setAttribute("isMobile", "false");
      mobility.setAttribute("xLocation", String.valueOf(i * 10));
      mobility.setAttribute("yLocation", "0");
      mobility.setAttribute("zLocation", "0");
      Element radio = (Element) station.getElementsByTagName("MIB802.11abgn").item(0);
      radio.setAttribute("dot11CurrentTransmitPowerLevel_dBm", "20");
    }
    Element sme = (Element) ((Element) stations.item(0)).getElementsByTagName("JE802SME").item(0);
    sme.setAttribute("role", "ap");
    sme.setAttribute("beaconEnabled", "true");
    sme.setAttribute("beaconInterval_ms", "10");
    sme.setAttribute("beaconStop_ms", "35");
    Element control = (Element) doc.getElementsByTagName("JE802Control").item(0);
    control.setAttribute("showGui", "false");
    control.setAttribute("EmulationDuration_ms", "50");
    ((Element) doc.getElementsByTagName("JE802Animation").item(0)).setAttribute("generateGoogleEarth", "false");
    Element stats = (Element) doc.getElementsByTagName("JE802StatEval").item(0);
    stats.setAttribute("Path2Results", temporary.resolve(model).toString());
    stats.setAttribute("EvaluationInterval_ms", "10");
    ((Element) doc.getElementsByTagName("JEWirelessChannels").item(0)).setAttribute("receptionModel", model);
    var modes = doc.getElementsByTagName("aPhyMode");
    for (int i = 0; i < modes.getLength(); i++) ((Element) modes.item(i)).setAttribute("bitErrorProbabilitiesPerDb", "0,0,0,0,0,0,0,0,0,0");
    var simulation = new JE802Control(doc);
    simulation.emulate();
    // The controller has no public station inventory; inspect only the test's own simulation.
    var inventory = JE802Control.class.getDeclaredField("theListOfAllStations");
    inventory.setAccessible(true);
    var actual = (List<JE802Station>) inventory.get(simulation);
    assertEquals(4, actual.get(1).getSme().getReceivedBeaconCount());
    assertTrue(actual.get(1).getSme().getLastBeaconTime(1).getTimeMs() > 30);
    assertEquals(0, actual.get(0).getSme().getReceivedBeaconCount());
    assertTrue(actual.stream().allMatch(station -> station.getTrafficGenList().isEmpty()));
  }
}
