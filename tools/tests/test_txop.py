"""TXOP integration checks against real RTS/CTS/DATA/ACK timeline output.
Run after gradlew test :engine:installDist: py -3 -m unittest discover -s tools/tests -p test_txop.py
"""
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


class TxopTest(unittest.TestCase):
    def run_case(self, limit=3008, rts=False, distance=10, flight=False,
                 ac=2, load=20, duration=30, receiver_power=10, observer=False, traffic_type="cbr"):
        root = ET.parse(ROOT / "my-simulations/scenarios/examples/JemulaX_ETH_Zurich_Mobile.xml").getroot()
        stations = root.findall("JE802Station")
        receiver, sender = copy.deepcopy(stations[0]), copy.deepcopy(stations[1])
        for node in stations:
            root.remove(node)
        nodes = [receiver, sender]
        if observer:
            nodes.append(copy.deepcopy(sender))
        for index, node in enumerate(nodes, 1):
            for traffic in node.findall("JE802TrafficGen"):
                node.remove(traffic)
            node.set("earthName", f"Station {index}")
            node.find("JE802Mobility").clear()
            node.find("JE802Mobility").attrib.update(isMobile="false", xLocation=str(0 if index == 1 else distance),
                yLocation="0", zLocation="0", interpolationInterval_ms="1000")
            mib = node.find(".//MIB802.11-1999")
            mib.set("dot11MACAddress", str(index))
            mib.set("dot11RTSThreshold", "0" if rts else "2346")
            phy = node.find(".//MIB802.11abgn")
            phy.set("dot11CurrentTransmitPowerLevel_dBm", str(receiver_power if index == 1 else 80))
            node.find("JE80211PHY").set("channelBusyThreshold_dBm", "-82")
            be = node.find(".//JE802BackoffEntity")
            be.set("AC", str(ac))
            be.set("queuesize", "1000")
            edca = be.find("MIB802.11e")
            edca.set("dot11EDCACWmin", "0")
            edca.set("dot11EDCACWmax", "0")
            if limit is None:
                edca.attrib.pop("dot11EDCATXOPLimit", None)
            else:
                edca.set("dot11EDCATXOPLimit", str(limit))
            if index == 2:
                traffic = copy.deepcopy(stations[1].find("JE802TrafficGen"))
                traffic.attrib.update(AC=str(ac), DA="1", starttime_ms="1", stoptime_ms=str(duration - 2),
                    max_packet_size_byte="200", mean_load_Mbps=str(load), type=traffic_type)
                if traffic_type == "saturation":
                    traffic.set("min_packet_size_byte", "100")
                node.insert(0, traffic)
            root.insert(list(root).index(root.find("JEWirelessChannels")), node)
        channels = root.find("JEWirelessChannels")
        channels.set("timeOfFlight", str(flight).lower())
        channels.set("receptionModel", "power")
        for mode in root.find("JE802PhyModes"):
            mode.set("bitErrorProbabilitiesPerDb", ",".join(["0"] * 100))
        control = root.find("JE802Control")
        control.set("EmulationDuration_ms", str(duration))
        control.set("showGui", "true")
        control.find("JE802Animation").set("generateGoogleEarth", "false")
        control.find("JE802Animation").set("exportTrajectory", "false")
        control.find("JE802StatEval").set("EvaluationInterval_ms", "5")
        with tempfile.TemporaryDirectory(prefix="jemulax-txop-") as temporary:
            folder = Path(temporary)
            control.find("JE802StatEval").set("Path2Results", str(folder / "output"))
            scenario = folder / "scenario.xml"
            schema = (ROOT / "my-simulations/scenarios/Jemula802XmlScenarioFileConstraints.dtd").as_uri()
            scenario.write_text(f'<?xml version="1.0"?>\n<!DOCTYPE JE802 SYSTEM "{schema}">\n' + ET.tostring(root, encoding="unicode"), encoding="utf-8")
            java = str(Path(os.environ["JAVA_HOME"]) / "bin/java.exe") if os.name == "nt" else shutil.which("java")
            run = subprocess.run([java, "-Djava.awt.headless=true", "-cp", str(ROOT / "simulator/engine/build/install/engine/lib/*"),
                "emulator.JE802Starter", str(scenario)], cwd=ROOT, timeout=30, text=True, capture_output=True,
                env=dict(os.environ, JEMULA_OPEN_BROWSER="0"))
            self.assertEqual(run.returncode, 0, run.stdout + run.stderr)
            payload = (folder / "output/timeline.js").read_text(encoding="utf-8").split(" = ", 1)[1].strip().removesuffix(";")
            data = json.loads(payload)
            return data, [data["frames"][i:i+9] for i in range(0, len(data["frames"]), 9)]

    def exchanges(self, data, frames, rts=False):
        # Receiver responses and transmissions in this two-station fixture alternate.
        starts = [f for f in frames if data["labels"][f[5]] == ("rts" if rts else "data")]
        acks = [f for f in frames if data["labels"][f[5]] == "ack"]
        self.assertGreater(len(starts), 10)
        self.assertGreater(len(acks), 10)
        return starts, acks

    def test_burst_uses_sifs_and_returns_to_contention_at_limit(self):
        data, frames = self.run_case()
        starts, acks = self.exchanges(data, frames)
        gaps = [round(starts[i+1][0] - acks[i][0] - acks[i][1], 6) for i in range(min(len(starts)-1, len(acks)))]
        self.assertIn(0.016, gaps)
        self.assertIn(0.034, gaps)
        burst_start = starts[0][0]
        for i, ack in enumerate(acks[:len(starts)]):
            self.assertLessEqual(round(ack[0] + ack[1] - burst_start, 6), 3.008)
            if i < len(gaps) and gaps[i] > 0.016:
                burst_start = starts[i+1][0]

    def test_recorded_txops_enclose_real_exchanges_without_changing_the_budget(self):
        data, frames = self.run_case()
        starts, acks = self.exchanges(data, frames)
        txops = [data["txops"][i:i+6] for i in range(0, len(data["txops"]), 6)]
        self.assertGreater(len(txops), 1)
        first = txops[0]
        self.assertAlmostEqual(first[0], starts[0][0], places=6)
        self.assertLessEqual(first[1], 3.008)
        enclosed = [ack for ack in acks if first[0] <= ack[0] < first[0] + first[1]]
        self.assertGreater(len(enclosed), 1)
        self.assertAlmostEqual(first[0] + first[1], enclosed[-1][0] + enclosed[-1][1], places=6)
        self.assertNotEqual(first[2], first[3])

    def test_uniform_saturation_has_queued_successors_for_bursting(self):
        data, frames = self.run_case(traffic_type="saturation")
        starts, _ = self.exchanges(data, frames)
        self.assertGreater(len(set(f[1] for f in starts)), 5)
        # At 6 Mb/s each 4 us symbol carries 24 bits. Include SERVICE and TAIL
        # before rounding, plus the fixed 20 us preamble and signal header.
        durations_us = {
            20 + 4 * ((16 + 8 * (size + 20 + 24 + 4) + 6 + 23) // 24)
            for size in range(100, 200)
        }
        for frame in starts:
            self.assertIn(frame[1], {us / 1000 for us in durations_us})
        txops = [data["txops"][i:i+6] for i in range(0, len(data["txops"]), 6)]
        self.assertTrue(any(sum(t[0] <= f[0] < t[0] + t[1] for f in starts) > 1 for t in txops))

    def test_zero_always_contends_again(self):
        data, frames = self.run_case(limit=0)
        starts, acks = self.exchanges(data, frames)
        self.assertEqual(data["txops"], [])
        for i in range(min(len(starts)-1, len(acks))):
            self.assertAlmostEqual(starts[i+1][0] - acks[i][0] - acks[i][1], 0.034, places=6)

    def test_rts_cts_can_repeat_inside_burst(self):
        data, frames = self.run_case(rts=True)
        starts, acks = self.exchanges(data, frames, rts=True)
        self.assertTrue(any(abs(starts[i+1][0] - acks[i][0] - acks[i][1] - 0.016) < 1e-6
            for i in range(min(len(starts)-1, len(acks)))))
        kinds = [data["labels"][f[5]] for f in frames[:8]]
        self.assertEqual(kinds, ["rts", "cts", "data", "ack"] * 2)

    def test_exchange_finishing_exactly_at_deadline_is_admitted(self):
        data, frames = self.run_case()
        starts, acks = self.exchanges(data, frames)
        exact = round((acks[1][0] + acks[1][1] - starts[0][0]) * 1000)
        for limit, expected_gap in [(exact, 0.016), (exact - 1, 0.034)]:
            with self.subTest(limit=limit):
                data, frames = self.run_case(limit=limit)
                starts, acks = self.exchanges(data, frames)
                self.assertAlmostEqual(starts[1][0] - acks[0][0] - acks[0][1], expected_gap, places=6)

    def test_tiny_limit_allows_one_exchange_but_no_burst(self):
        # An initial unfragmented exchange may exceed a nonzero limit.
        data, frames = self.run_case(limit=1)
        starts, acks = self.exchanges(data, frames)
        for i in range(min(len(starts)-1, len(acks))):
            self.assertAlmostEqual(starts[i+1][0] - acks[i][0] - acks[i][1], 0.034, places=6)

    def test_empty_queue_does_not_wait_for_or_reserve_unused_limit(self):
        zero, zero_frames = self.run_case(limit=0, load=0.1)
        burst, burst_frames = self.run_case(limit=3008, load=0.1)
        self.assertGreater(len(zero_frames), 0)
        self.assertEqual(zero_frames, burst_frames)
        self.assertEqual(zero["navs"], burst["navs"])

    def test_missing_ack_ends_burst_and_retries_after_contention(self):
        data, frames = self.run_case(receiver_power=-100)
        self.assertEqual(data["txops"], [], "Unacknowledged attempts must not be shaded as valid TXOPs")
        starts = [f for f in frames if data["labels"][f[5]] == "data"]
        self.assertGreater(len(starts), 10)
        # ACKs are transmitted at the receiver but too weak to be decoded at the sender.
        self.assertEqual(starts[0][8], starts[1][8])
        for first, second in zip(starts, starts[1:]):
            # Includes the response timeout and AIFS, never a SIFS continuation.
            self.assertGreaterEqual(round(second[0] - first[0] - first[1], 6), 0.034 + 0.016 + 0.009)

    def test_missing_cts_does_not_create_a_short_txop(self):
        data, frames = self.run_case(rts=True, receiver_power=-100)
        self.assertTrue(any(data["labels"][f[5]] == "rts" for f in frames))
        self.assertFalse(any(data["labels"][f[5]] == "data" for f in frames))
        self.assertEqual(data["txops"], [])

    def test_overhearing_station_reserves_the_following_exchange(self):
        zero, _ = self.run_case(limit=0, observer=True)
        burst, frames = self.run_case(limit=3008, observer=True)
        _, acks = self.exchanges(burst, frames)
        zero_navs = [zero["navs"][i:i+5] for i in range(0, len(zero["navs"]), 5)]
        burst_navs = [burst["navs"][i:i+5] for i in range(0, len(burst["navs"]), 5)]
        self.assertTrue(zero_navs)
        self.assertGreater(max(n[1] for n in burst_navs), max(n[1] for n in zero_navs))
        # Once the queue fills, DATA reserves the following DATA/ACK too.
        first_ack_end = acks[1][0] + acks[1][1]
        self.assertTrue(any(n[0] < first_ack_end < n[0] + n[1] for n in burst_navs))

    def test_omitted_limit_matches_category_default(self):
        for ac, default in [(1, 1504), (2, 3008), (3, 0), (4, 0)]:
            with self.subTest(ac=ac):
                _, omitted = self.run_case(limit=None, ac=ac)
                _, explicit = self.run_case(limit=default, ac=ac)
                self.assertEqual(omitted, explicit)

    def test_propagation_is_included_in_burst_budget(self):
        for limit in (3008, 5000):
            with self.subTest(limit=limit):
                data, frames = self.run_case(limit=limit, rts=True, distance=100000, flight=True, receiver_power=80)
                starts, acks = self.exchanges(data, frames, rts=True)
                flight_ms = 0.334
                burst_start = starts[0][0]
                continued = False
                for i, ack in enumerate(acks[:len(starts)]):
                    self.assertLessEqual(round(ack[0] + ack[1] + flight_ms - burst_start, 6), limit / 1000)
                    if i + 1 < len(starts):
                        gap = round(starts[i+1][0] - ack[0] - ack[1] - flight_ms, 6)
                        if gap > 0.016:
                            burst_start = starts[i+1][0]
                        else:
                            self.assertEqual(gap, 0.016)
                            continued = True
                if limit == 5000:
                    self.assertTrue(continued, "Must exercise an actual TXOP burst with propagation")


if __name__ == "__main__":
    unittest.main()
