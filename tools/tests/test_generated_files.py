"""The shipped satellite files must be what the generators write today.

Text must match exactly. Decimal numbers may differ in the last printed digit,
because the C maths library rounds sine and cosine differently on each platform.
"""
import contextlib
import io
import json
from pathlib import Path
import re
import shutil
import sys
import tempfile
import unittest
from unittest import mock

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'tools'))
import generate_antenna_trace
import generate_constellation
import generate_orbit_trace

SCENARIOS = Path('my-simulations/scenarios')
TRACES = SCENARIOS / 'traces' / generate_constellation.NAME
NUMBER = re.compile(r'-?\d+\.\d+(?:e[-+]?\d+)?')


class GeneratedFilesTest(unittest.TestCase):
    def compare(self, produced, shipped, tolerance=2e-10):
        fresh = produced.read_bytes()
        self.assertNotIn(b'\r', fresh, produced.name + ' must use LF line endings on every platform')
        a, b = fresh.decode('utf-8'), shipped.read_text(encoding='utf-8')
        if a == b:
            return
        for number, (left, right) in enumerate(zip(a.split('\n'), b.split('\n')), 1):
            if left == right:
                continue
            where = f'{shipped.name}:{number}'
            self.assertEqual(NUMBER.sub('#', left), NUMBER.sub('#', right), where)
            for x, y in zip(NUMBER.findall(left), NUMBER.findall(right)):
                self.assertAlmostEqual(float(x), float(y), delta=tolerance, msg=where)
        self.assertEqual(a.count('\n'), b.count('\n'), shipped.name)

    def test_constellation_scenario_positions_and_metadata_match_the_generator(self):
        with tempfile.TemporaryDirectory(prefix='jemulax-generated-') as temporary:
            root = Path(temporary)
            source = SCENARIOS / 'examples/JemulaX_Bern_Satellite_Pass.xml'
            (root / source).parent.mkdir(parents=True)
            shutil.copyfile(ROOT / source, root / source)
            # The pointing schedule takes a minute; the next test samples it.
            with mock.patch.object(generate_constellation, 'commands_multi', return_value=[]), \
                    contextlib.redirect_stdout(io.StringIO()):
                generate_constellation.generate(root)
            produced = sorted((root / TRACES).glob('Sat??.txt'))
            self.assertEqual(len(produced), 64)
            for path in produced:
                self.compare(path, ROOT / TRACES / path.name)
            self.compare(root / TRACES / 'constellation.json', ROOT / TRACES / 'constellation.json')
            example = SCENARIOS / 'examples' / (generate_constellation.NAME + '.xml')
            self.compare(root / example, ROOT / example)

    def test_sampled_pointing_schedules_match_the_generator(self):
        for name in ('Sat01', 'Sat40', 'Sat64'):
            rows = generate_antenna_trace.read_mobility(ROOT / TRACES / (name + '.txt'))
            fresh = generate_antenna_trace.commands_multi(rows, generate_constellation.GROUND_STATIONS, max_steering=60)
            shipped = [line.split() for line in (ROOT / TRACES / (name + '_antenna.txt')).read_text().splitlines()
                       if not line.startswith('#')]
            self.assertEqual([['{:.9f}'.format(r[0]), r[1], *map('{:.10f}'.format, r[2:4]), *map('{:.3f}'.format, r[4:])]
                              for r in fresh], shipped, name)

    def test_bern_pass_matches_the_documented_command(self):
        with tempfile.TemporaryDirectory(prefix='jemulax-generated-') as temporary:
            folder, traces = Path(temporary), ROOT / SCENARIOS / 'traces'
            mobility = folder / 'JemulaX_Bern_Satellite_Pass.txt'
            runs = ((generate_orbit_trace, ['--output', mobility, '--metadata', folder / 'pass.json', '--phase-deg', '-10',
                                            '--plane-offset-deg', '0.664512451000', '--sample-count', '1000']),
                    (generate_antenna_trace, ['--mobility', mobility, '--output', folder / 'antenna.txt',
                                              '--max-steering-deg', '60', '--gain-dbi', '20']))
            for module, arguments in runs:
                with mock.patch.object(sys, 'argv', [module.__name__, *map(str, arguments)]), \
                        contextlib.redirect_stdout(io.StringIO()):
                    module.main()
            self.compare(mobility, traces / mobility.name)
            self.compare(folder / 'pass.json', traces / 'JemulaX_Bern_Satellite_Pass.orbit.json')
            self.compare(folder / 'antenna.txt', traces / 'JemulaX_Bern_Satellite_Antenna.txt')

    def test_metadata_epoch_is_the_scenario_epoch(self):
        epoch = json.loads((ROOT / TRACES / 'constellation.json').read_text(encoding='utf-8'))['epoch']
        scenario = (ROOT / SCENARIOS / 'examples' / (generate_constellation.NAME + '.xml')).read_text(encoding='utf-8')
        self.assertIn(f'startDateTime="{epoch}"', scenario)


if __name__ == '__main__':
    unittest.main()
