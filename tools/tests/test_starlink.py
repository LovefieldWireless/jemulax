"""Real-orbit checks. They need the packages in tools/requirements-starlink.txt.

Without them, discovery reports the tests as skipped and prints what is missing.
Running this file directly then fails, because nothing was checked.
"""
from datetime import datetime, timezone
import importlib.util
import json
from pathlib import Path
import shutil
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'tools'))
MISSING = [name for name in ('sgp4', 'numpy') if importlib.util.find_spec(name) is None]
MESSAGE = ('STARLINK CHECKS DID NOT RUN: missing Python package(s) ' + ', '.join(MISSING)
           + '. Install with: python -m pip install -r tools/requirements-starlink.txt')
if MISSING:
    print(MESSAGE, file=sys.stderr)
else:
    import numpy as np
    import generate_starlink as model


@unittest.skipIf(MISSING, MESSAGE)
class StarlinkTest(unittest.TestCase):
    def test_wgs84_conversion_at_equator_longitude_and_pole(self):
        positions = np.array([[6928137, 0, 0], [0, 6928137, 0], [0, 0, 6906752.314245]])
        np.testing.assert_allclose(model.geodetic(positions),
            [[0, 0, 550000], [0, 90, 550000], [90, 0, 550000]], atol=0.001)

    def test_complete_snapshot_is_unique_and_propagates_without_dropping_entries(self):
        rows = json.loads((ROOT / 'my-simulations/scenarios/catalogues/starlink-2026-12-16.json').read_text())
        self.assertEqual(len(rows), 11147)
        self.assertEqual(len({r['NORAD_CAT_ID'] for r in rows}), len(rows))
        epoch = datetime(2026, 12, 16, 12, tzinfo=timezone.utc)
        for row in rows:
            geo = model.propagate(row, epoch, np.array([0., 600.]))
            self.assertTrue(np.isfinite(geo).all(), row['OBJECT_NAME'])
            self.assertTrue((geo[:, 2] > 0).all(), row['OBJECT_NAME'])

    def test_invalid_propagation_window_is_reported(self):
        rows = json.loads((ROOT / 'my-simulations/scenarios/catalogues/starlink-2026-12-16.json').read_text())
        row = next(r for r in rows if r['NORAD_CAT_ID'] == 57414)
        with self.assertRaisesRegex(ValueError, 'STARLINK-30193'):
            model.propagate(row, datetime(2026, 12, 16, 14, tzinfo=timezone.utc), np.array([0.]))

    def test_generated_subset_has_unique_addresses_no_radio_and_real_traces(self):
        with tempfile.TemporaryDirectory(prefix='jemulax-starlink-test-') as temporary:
            root = Path(temporary)
            examples = root / 'my-simulations/scenarios/examples'
            examples.mkdir(parents=True)
            shutil.copyfile(ROOT / 'my-simulations/scenarios/examples/JemulaX_Bern_Satellite_Pass.xml',
                            examples / 'JemulaX_Bern_Satellite_Pass.xml')
            xml, report = model.generate(root, ROOT / 'my-simulations/scenarios/catalogues/starlink-2026-12-16.json',
                datetime(2026, 12, 16, 12, tzinfo=timezone.utc), duration=10, step=10, limit=2)
            scenario = ET.parse(xml).getroot()
            self.assertEqual(report['simulatedSatellites'], 2)
            self.assertEqual(scenario.find('JEWirelessChannels').get('radioEnabled'), 'false')
            addresses = [s.find('.//MIB802.11-1999').get('dot11MACAddress') for s in scenario.findall('JE802Station')]
            self.assertEqual(len(addresses), len(set(addresses)))
            self.assertFalse(scenario.findall('.//JE802TrafficGen'))


if __name__ == '__main__':
    if MISSING:
        sys.exit(1)  # The message above names the packages; an all-skipped run is not a pass.
    unittest.main()
