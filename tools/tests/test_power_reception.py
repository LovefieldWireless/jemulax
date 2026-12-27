"""End-to-end power reception tests using the installed Java engine.

Run after gradlew :engine:installDist with python -m unittest discover -s tools/tests -p test_power_reception.py.
Senders cannot carrier-sense each other until their frames are already on air.
Each is about 100 km from the receiver. This creates genuine overlapping arrivals.
"""
import copy
import itertools
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]


class PowerReceptionTest(unittest.TestCase):
    def run_case(self, powers, offsets, window="0.016", model="power", flight="true", settings=None,
                 order=None, zero_ber=False, spectrum=False):
        xml = ET.parse(ROOT / "my-simulations/scenarios/examples/JemulaX_Sat01_Bern_RTS_CTS_ToF.xml")
        root = xml.getroot()
        stations = root.findall("JE802Station")
        receiver = copy.deepcopy(stations[0])
        sender = copy.deepcopy(next(s for s in stations if s.get("earthName") == "Sat01"))
        for station in stations:
            root.remove(station)
        receiver.set("earthName", "Receiver")
        nodes = [receiver]
        for index, (power, offset) in enumerate(zip(powers, offsets), 2):
            node = copy.deepcopy(sender)
            node.set("earthName", f"Sender{index}")
            node.find(".//MIB802.11-1999").set("dot11MACAddress", str(index))
            traffic = node.find("JE802TrafficGen")
            traffic.set("starttime_ms", str(offset))
            traffic.set("stoptime_ms", str(10 + offset + 0.001))
            node.find(".//MIB802.11abgn").set("dot11CurrentTransmitPowerLevel_dBm", str(power))
            node.find("JE802Mobility").clear()
            node.find("JE802Mobility").attrib.update(isMobile="false", xLocation=str(100000 if index == 2 else -100000 if index == 3 else 0),
                                                       yLocation=str(100000 if index > 3 else 0), zLocation="0", interpolationInterval_ms="1000")
            nodes.append(node)
        for node in nodes:
            phy = node.find("JE80211PHY")
            phy.set("captureWindow_ms", window)
            phy.attrib.update(settings or {})
            antenna = phy.find("JEAntenna")
            antenna.clear()
            antenna.attrib.update(xDirection="1", yDirection="0", zDirection="0", angle_degrees="180", gain_dBi="0")
            node.find(".//MIB802.11-1999").set("dot11RTSThreshold", "2346")
            edca = node.find(".//MIB802.11e")
            edca.set("dot11EDCATXOPLimit", "0")
            edca.set("dot11EDCACWmin", "0")
            edca.set("dot11EDCACWmax", "0")
            # One attempt makes capture outcomes unambiguous.
            node.find(".//MIB802.11-1999").set("dot11ShortRetryLimit", "0")
        for index in (order if order is not None else range(len(nodes))):
            root.insert(list(root).index(root.find("JEWirelessChannels")), nodes[index])
        if zero_ber:
            # Isolate acquisition decisions from the stochastic payload-error draw.
            for mode in root.find("JE802PhyModes"):
                mode.set("bitErrorProbabilitiesPerDb", ",".join(["0"] * 100))
        channels = root.find("JEWirelessChannels")
        channels.set("recordSpectrum", str(spectrum).lower())
        channels.set("receptionModel", model)
        channels.set("timeOfFlight", flight)
        control = root.find("JE802Control")
        control.set("EmulationDuration_ms", "30")
        control.set("showGui", "true")
        control.find("JE802Animation").set("generateGoogleEarth", "false")
        control.find("JE802Animation").set("exportTrajectory", "false")
        control.find("JE802StatEval").set("EvaluationInterval_ms", "10")
        temporary = tempfile.TemporaryDirectory(prefix="jemulax-power-reception-")
        self.addCleanup(temporary.cleanup)
        workspace = Path(temporary.name)
        control.find("JE802StatEval").set("Path2Results", str(workspace / "output"))
        scenario = workspace / "scenario.xml"
        schema = (ROOT / "my-simulations/scenarios/Jemula802XmlScenarioFileConstraints.dtd").as_uri()
        scenario.write_text(f'<?xml version="1.0"?>\n<!DOCTYPE JE802 SYSTEM "{schema}">\n' + ET.tostring(root, encoding="unicode"), encoding="utf-8")
        java = str(Path(os.environ["JAVA_HOME"]) / "bin/java") if os.environ.get("JAVA_HOME") else shutil.which("java")
        run = subprocess.run([java, "-Djava.awt.headless=true", "-cp", str(ROOT / "simulator/engine/build/install/engine/lib/*"),
                              "emulator.JE802Starter", str(scenario)], cwd=ROOT, timeout=30, text=True, capture_output=True,
                             env=dict(os.environ, JEMULA_OPEN_BROWSER="0"))
        (workspace / "run.log").write_text(run.stdout + run.stderr, encoding="utf-8")
        self.assertEqual(run.returncode, 0, run.stdout + run.stderr)
        payload = (workspace / "output/timeline.js").read_text(encoding="utf-8").split(" = ", 1)[1].strip().removesuffix(";")
        data = json.loads(payload)
        frames = [data["frames"][i:i+9] for i in range(0, len(data["frames"]), 9)]
        data_frames = [f for f in frames if data["labels"][f[5]] == "data"]
        self.assertEqual(len(data_frames), len(powers), "Every sender must actually transmit once")
        if len(powers) > 1:
            # Sender ranges and airtimes match, so TX overlap implies RX overlap.
            self.assertLess(max(f[0] for f in data_frames), min(f[0] + f[1] for f in data_frames))
        ack = [f for f in frames if data["labels"][f[5]] == "ack"]
        # Count successfully delivered application packets separately from MAC ACKs.
        csv = (workspace / "output/total_thrp.csv").read_text().splitlines()
        delivered = int(csv[-1].split(",")[2])
        return data, frames, ack, delivered

    def test_weak_first_does_not_block_strong_second(self):
        _, _, ack, delivered = self.run_case([-20, 80], [0, 0.002])
        self.assertEqual(delivered, 1)
        self.assertEqual(len(ack), 1)

    def test_stronger_second_captures_within_window(self):
        data, _, ack, delivered = self.run_case([70, 80], [0, 0.002])
        self.assertEqual(delivered, 1)
        self.assertEqual(data["labels"][ack[0][7]], "DA:3")

    def test_equal_power_overlap_decodes_neither(self):
        _, _, ack, delivered = self.run_case([80, 80], [0, 0.002])
        self.assertEqual((len(ack), delivered), (0, 0))

    def test_late_strong_frame_is_not_acquired_mid_packet(self):
        _, _, ack, delivered = self.run_case([70, 80], [0, 0.050])
        self.assertEqual((len(ack), delivered), (0, 0))

    def test_zero_capture_window_prevents_replacement(self):
        _, _, ack, delivered = self.run_case([70, 80], [0, 0.002], window="0")
        self.assertEqual((len(ack), delivered), (0, 0))

    def test_first_strong_survives_weaker_interference(self):
        data, _, ack, delivered = self.run_case([80, 60], [0, 0.002])
        self.assertEqual(delivered, 1)
        self.assertEqual(data["labels"][ack[0][7]], "DA:2")

    def test_summed_interference_from_three_senders_prevents_acquisition(self):
        _, _, ack, delivered = self.run_case([80, 74, 74], [0, 0.002, 0.003])
        self.assertEqual((len(ack), delivered), (0, 0))

    def test_dominant_signal_wins_for_same_tick_arrivals_in_either_order(self):
        for powers, destination in [([70, 80], "DA:3"), ([80, 70], "DA:2")]:
            with self.subTest(powers=powers):
                data, _, ack, delivered = self.run_case(powers, [0, 0])
                self.assertEqual(delivered, 1)
                self.assertEqual(data["labels"][ack[0][7]], destination)

    def test_power_model_also_runs_without_time_of_flight(self):
        _, _, ack, delivered = self.run_case([140], [0], flight="false")
        self.assertEqual((len(ack), delivered), (1, 1))

    def test_legacy_receiver_still_rejects_weak_overlap(self):
        _, _, ack, delivered = self.run_case([-20, 80], [0, 0.002], model="legacy")
        self.assertEqual((len(ack), delivered), (0, 0))

    def test_configured_detection_threshold_rejects_an_otherwise_good_frame(self):
        _, _, ack, delivered = self.run_case([80], [0], settings={"rxDetectionThreshold_dBm": "-50"})
        self.assertEqual((len(ack), delivered), (0, 0))

    def test_configured_sync_threshold_rejects_insufficient_sinr(self):
        _, _, ack, delivered = self.run_case([80], [0], settings={"rxSyncThreshold_dB": "60"})
        self.assertEqual((len(ack), delivered), (0, 0))

    def test_configured_margin_prevents_an_otherwise_successful_capture(self):
        _, _, ack, delivered = self.run_case([70, 80], [0, 0.002], settings={"captureMargin_dB": "15"})
        self.assertEqual((len(ack), delivered), (0, 0))

    def test_same_tick_near_margin_selection_ignores_insertion_order_and_capture_window(self):
        for order in itertools.permutations(range(3)):
            with self.subTest(order=order):
                data, _, ack, delivered = self.run_case([75.5, 80], [0, 0], window="0",
                                                       order=order, zero_ber=True)
                self.assertEqual(delivered, 1)
                self.assertEqual(data["labels"][ack[0][7]], "DA:3")

    def test_three_simultaneous_senders_have_identical_outcomes_for_every_sender_order(self):
        expected = None
        for senders in itertools.permutations([1, 2, 3]):
            with self.subTest(senders=senders):
                data, frames, ack, delivered = self.run_case([80, 66, 66], [0, 0, 0],
                                                            order=[0, *senders])
                canonical = sorted((data["stations"][f[2]], data["labels"][f[5]], data["labels"][f[7]],
                                    f[0], f[1]) for f in frames)
                outcome = delivered, canonical
                if expected is None:
                    expected = outcome
                self.assertEqual(outcome, expected)
                self.assertEqual(delivered, 1)
                self.assertEqual(data["labels"][ack[0][7]], "DA:2")

    def test_spectrum_recording_preserves_reception_and_records_receiver_energy(self):
        plain, frames, ack, delivered = self.run_case([70, 80], [0, .002])
        recorded, other_frames, other_ack, other_delivered = self.run_case([70, 80], [0, .002], spectrum=True)
        self.assertEqual((frames, ack, delivered), (other_frames, other_ack, other_delivered))
        self.assertNotIn("spectrumEnabled", plain)
        self.assertTrue(recorded["spectrumEnabled"])
        width = len(recorded["spectrumFields"])
        rows = [recorded["spectrum"][i:i+width] for i in range(0, len(recorded["spectrum"]), width)]
        arrivals = [r for r in rows if r[2] == 1 and recorded["labels"][int(r[5])] == "data"]
        self.assertEqual(len(arrivals), 2)
        self.assertAlmostEqual(arrivals[1][0]-arrivals[0][0], .002)
        self.assertAlmostEqual(arrivals[1][7]/arrivals[0][7], 10)
        self.assertTrue(all(r[8] > 0 for r in arrivals))

    def test_equal_power_ties_never_select_an_arbitrary_frame_even_with_permissive_threshold(self):
        for order in [[0, 1, 2], [2, 1, 0]]:
            data, _, ack, delivered = self.run_case([80, 80], [0, 0], order=order, zero_ber=True,
                                                   settings={"rxSyncThreshold_dB": "-10"})
            self.assertEqual((len(ack), delivered), (0, 0))


if __name__ == "__main__":
    unittest.main()
