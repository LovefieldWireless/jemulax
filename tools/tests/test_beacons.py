"""Real SME/MAC/PHY beacon checks. Run after ./gradlew :engine:installDist."""
import copy
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]


class BeaconProtocolTest(unittest.TestCase):
    def run_case(self, *, enabled=True, interval=1000, cw=0, start=0, stop=3500,
                 duration=3500, size=1000, second_ap=False, traffic_source=None,
                 model="power", rate="phymode_6Mbps", wep=False):
        root = ET.parse(ROOT / "my-simulations/scenarios/examples/HelloWorld_FourStations.xml").getroot()
        original = root.findall("JE802Station")
        template_traffic = copy.deepcopy(original[1].find("JE802TrafficGen"))
        for station in original:
            root.remove(station)
        for index in (1, 2):
            station = copy.deepcopy(original[0])
            for traffic in station.findall("JE802TrafficGen"):
                station.remove(traffic)
            station.find(".//JE802Mlme").set("NameOfAlgorithm", rate)
            station.find("JE80211MAC").set("dot11WepEncryption", str(wep).lower())
            station.set("earthName", "AP" if index == 1 else "Client")
            station.find("JE802Mobility").attrib.update(xLocation=str((index - 1) * 10),
                yLocation="0", zLocation="0", isMobile="false")
            station.find(".//MIB802.11-1999").attrib.update(dot11MACAddress=str(index), dot11RTSThreshold="0")
            station.find(".//MIB802.11abgn").set("dot11CurrentTransmitPowerLevel_dBm", "20")
            be = station.find("JE80211MAC/JE802BackoffEntity")
            be.set("AC", "2")
            be.find("MIB802.11e").attrib.update(dot11EDCACWmin="0", dot11EDCACWmax="0", dot11EDCATXOPLimit="0")
            sme = station.find("JE802SME")
            if (index == 1 or second_ap) and enabled is not None:
                sme.attrib.update(role="ap", beaconEnabled=str(enabled).lower(),
                    beaconInterval_ms=str(interval), beaconSize_byte=str(size), beaconCw=str(cw),
                    beaconStart_ms=str(start), beaconStop_ms=str(stop))
            if index == traffic_source:
                traffic = copy.deepcopy(template_traffic)
                # Exactly one 1000-byte DATA packet, generated at 1 ms.
                traffic.attrib.update(AC="2", DA=str(3-index), starttime_ms="0", stoptime_ms="1.5",
                    max_packet_size_byte="1000", mean_load_Mbps="8", type="cbr")
                station.insert(0, traffic)
                station.find(".//MIB802.11-1999").set("dot11RTSThreshold", "2346")
            root.insert(list(root).index(root.find("JEWirelessChannels")), station)
        for mode in root.find("JE802PhyModes"):
            mode.set("bitErrorProbabilitiesPerDb", ",".join(["0"] * 100))
        root.find("JEWirelessChannels").attrib.update(receptionModel=model, timeOfFlight="false")
        control = root.find("JE802Control")
        control.attrib.update(showGui="true", EmulationDuration_ms=str(duration))
        control.find("JE802Animation").attrib.update(generateGoogleEarth="false", exportTrajectory="false")
        control.find("JE802StatEval").set("EvaluationInterval_ms", "100")
        with tempfile.TemporaryDirectory(prefix="jemulax-beacon-") as temp:
            folder = Path(temp)
            control.find("JE802StatEval").set("Path2Results", str(folder / "output"))
            scenario = folder / "scenario.xml"
            schema = (ROOT / "my-simulations/scenarios/Jemula802XmlScenarioFileConstraints.dtd").as_uri()
            scenario.write_text(f'<?xml version="1.0"?>\n<!DOCTYPE JE802 SYSTEM "{schema}">\n' + ET.tostring(root, encoding="unicode"))
            java = str(Path(os.environ["JAVA_HOME"]) / "bin/java") if os.environ.get("JAVA_HOME") else shutil.which("java")
            run = subprocess.run([java, "-Djava.awt.headless=true", "-cp",
                str(ROOT / "simulator/engine/build/install/engine/lib/*"), "emulator.JE802Starter", str(scenario)],
                cwd=ROOT, timeout=30, capture_output=True, text=True)
            self.assertEqual(run.returncode, 0, run.stdout + run.stderr)
            data = json.loads((folder / "output/timeline.js").read_text().split(" = ", 1)[1].strip().removesuffix(";"))
        frames = [data["frames"][i:i+9] for i in range(0, len(data["frames"]), 9)]
        return data, frames

    def test_periodic_management_frames_have_long_airtime_and_no_ack_or_rts(self):
        for model in ("legacy", "power"):
            with self.subTest(model=model):
                data, frames = self.run_case(model=model)
                self.assertEqual([data["labels"][f[5]] for f in frames], ["beacon"] * 4)
                self.assertEqual([f[8] for f in frames], [0, 1, 2, 3])
                for i, frame in enumerate(frames):
                    self.assertAlmostEqual(frame[0], i * 1000 + .025, places=3)
                    self.assertGreater(frame[1], 1.3)  # Real 1000-byte body, not an empty marker.
                    self.assertEqual(data["labels"][frame[7]], "DA:255")
                self.assertEqual(data["txops"], [])

    def test_beacon_uses_lowest_basic_rate_and_unencrypted_management_airtime(self):
        data, frames = self.run_case(rate="phymode_54Mbps", wep=True)
        self.assertEqual(len(frames), 4)
        self.assertTrue(all(data["labels"][f[6]] == "6Mb/s" for f in frames))
        self.assertTrue(all(abs(f[1] - 1.396) < .001 for f in frames))

    def test_disabled_has_no_beacons(self):
        _, frames = self.run_case(enabled=False)
        self.assertEqual(frames, [])

    def test_explicitly_disabled_preserves_legacy_data_timing(self):
        baseline, frames = self.run_case(enabled=None, traffic_source=2, duration=15)
        disabled, disabled_frames = self.run_case(enabled=False, traffic_source=2, duration=15)
        self.assertEqual(disabled_frames, frames)
        self.assertEqual(disabled["backoffs"], baseline["backoffs"])
        self.assertEqual(disabled["navs"], baseline["navs"])

    def test_colliding_beacons_are_not_retried_and_cw_does_not_grow(self):
        data, frames = self.run_case(second_ap=True)
        self.assertEqual(len(frames), 8)
        for row in (0, 1):
            own = [f for f in frames if f[2] == row]
            self.assertEqual([f[8] for f in own], [0, 1, 2, 3])
            self.assertEqual([f[0] for f in own], [.025, 1000.025, 2000.025, 3000.025])
        self.assertTrue(all(data["labels"][f[5]] == "beacon" for f in frames))
        self.assertTrue(all(data["backoffs"][i+4] == 0 for i in range(0, len(data["backoffs"]), 7)))

    def test_nonzero_window_is_fixed_for_every_beacon(self):
        data, frames = self.run_case(cw=7)
        self.assertEqual(len(frames), 4)
        for i, frame in enumerate(frames):
            self.assertGreaterEqual(frame[0], i*1000+.025)
            self.assertLessEqual(frame[0], i*1000+.025+7*.009+.001)
        self.assertTrue(all(data["backoffs"][i+4] == 7 for i in range(0, len(data["backoffs"]), 7)))

    def test_beacon_beats_local_data_but_data_still_finishes(self):
        data, frames = self.run_case(start=1, stop=2, duration=15, traffic_source=1)
        self.assertEqual([data["labels"][f[5]] for f in frames], ["beacon", "data", "ack"])
        self.assertGreaterEqual(frames[1][0], frames[0][0] + frames[0][1])

    def test_beacon_waits_for_busy_medium_and_ack_response(self):
        data, frames = self.run_case(start=1.2, stop=2, duration=15, traffic_source=2)
        self.assertEqual([data["labels"][f[5]] for f in frames], ["data", "ack", "beacon"])
        self.assertGreaterEqual(frames[2][0], frames[1][0] + frames[1][1])

    def test_overdue_beacons_do_not_accumulate_or_overlap(self):
        data, frames = self.run_case(interval=.1, stop=3, duration=20, size=2304)
        self.assertTrue(frames)
        self.assertLess(len(frames), 30)
        self.assertTrue(all(data["labels"][f[5]] == "beacon" for f in frames))
        for previous, frame in zip(frames, frames[1:]):
            self.assertGreaterEqual(frame[0], previous[0] + previous[1])


if __name__ == "__main__":
    unittest.main()
