import importlib.util
import math
from pathlib import Path
import sys
import unittest
import xml.etree.ElementTree as ET

TOOLS=Path(__file__).resolve().parents[1]
sys.path.insert(0,str(TOOLS))
from generate_constellation import specifications, visibility_report, GROUND_STATIONS
from generate_orbit_trace import orbit, EARTH_ROTATION_RAD_S

class ConstellationTest(unittest.TestCase):
    def test_64_distinct_planes_with_even_nodes_and_staggered_phase(self):
        specs=specifications()
        self.assertEqual(64,len(specs))
        self.assertEqual(64,len({s['name'] for s in specs}))
        self.assertEqual(64,len({round(s['plane_offset_deg']%360,6) for s in specs}))
        self.assertEqual(64,len({round(s['phase_deg']%360,6) for s in specs}))
        self.assertEqual(48,sum(s['inclination_deg']==53 for s in specs))
        self.assertEqual(16,sum(s['inclination_deg']==72 for s in specs))
        for inclination,count,phasing in [(53,48,13),(72,16,5)]:
            group=[s for s in specs if s['inclination_deg']==inclination]
            for a,b in zip(group,group[1:]):
                self.assertAlmostEqual(360/count,b['plane_offset_deg']-a['plane_offset_deg'])
                self.assertAlmostEqual(phasing*360/count,b['phase_deg']-a['phase_deg'])

    def test_nonpolar_traces_keep_altitude_and_close_one_inertial_orbit(self):
        for spec in specifications():
            rows,meta=orbit(inclination=spec['inclination_deg'],plane_offset=spec['plane_offset_deg'],phase=spec['phase_deg'],sample_count=1000)
            self.assertEqual(1000,len(rows))
            self.assertTrue(all(abs(row[1])<=spec['inclination_deg']+.000001 and row[3]==550000 for row in rows))
            def inertial(row):
                t,lat,lon,alt=row
                lat=math.radians(lat);lon=math.radians(lon)+EARTH_ROTATION_RAD_S*t
                return (math.cos(lat)*math.cos(lon),math.cos(lat)*math.sin(lon),math.sin(lat))
            a,b=inertial(rows[0]),inertial(rows[-1])
            self.assertLess(math.sqrt(sum((x-y)**2 for x,y in zip(a,b))),1e-6)

    def test_generated_scenario_uses_64_separate_traces_and_unique_radio_addresses(self):
        root=TOOLS.parent
        tree=ET.parse(root/'my-simulations/scenarios/examples/JemulaX_Constellation_64.xml')
        satellites=[s for s in tree.findall('JE802Station') if s.get('earthModel')=='satellite']
        self.assertEqual(64,len(satellites))
        addresses={s.find('.//MIB802.11-1999').get('dot11MACAddress') for s in tree.findall('JE802Station')}
        self.assertEqual(77,len(addresses))
        grounds=[s for s in tree.findall('JE802Station') if s.get('earthModel')=='groundStation']
        self.assertEqual(13,len(grounds))
        expected={f"Ground Station {site['name']}":site for site in GROUND_STATIONS}
        base=tree.find('.//JE802Animation')
        base_lat=float(base.get('baseLatitude'));base_lon=float(base.get('baseLongitude'))
        for station in grounds:
            site=expected[station.get('earthName')];mobility=station.find('JE802Mobility')
            self.assertEqual('false',mobility.get('isMobile'))
            latitude=base_lat+math.degrees(float(mobility.get('yLocation'))/6367444.25)
            longitude=base_lon+math.degrees(float(mobility.get('xLocation'))/(6367444.25*math.cos(math.radians(base_lat))))
            self.assertAlmostEqual(site['latitude'],latitude,places=7)
            self.assertAlmostEqual(site['longitude'],longitude,places=7)
            self.assertEqual('7',station.find('.//JEAntenna').get('gain_dBi'))
        files={s.find('JE802Mobility').get('traceFile') for s in satellites}
        self.assertEqual(64,len(files))
        inclination_by_file={s.find('JE802Mobility').get('traceFile'):spec['inclination_deg'] for s,spec in zip(satellites,specifications())}
        for name in files:
            rows=[line for line in (root/name).read_text().splitlines() if line and not line.startswith('#')]
            self.assertEqual(1000,len(rows))
            latitudes=[float(row.split()[1]) for row in rows]
            self.assertGreater(max(latitudes),inclination_by_file[name]-.1)
            self.assertLess(min(latitudes),-inclination_by_file[name]+.1)
            self.assertLessEqual(max(map(abs,latitudes)),inclination_by_file[name]+.000001)
        self.assertTrue(all(s.find('JE802TrafficGen').get('type')=='disabled' for s in satellites))

    def test_higher_minimum_elevation_reduces_geometric_visibility(self):
        traces=[orbit(inclination=s['inclination_deg'],sample_count=32,plane_offset=s['plane_offset_deg'],phase=s['phase_deg'])[0] for s in specifications()]
        report=visibility_report(traces,grid_size=128,time_steps=4)
        fractions=[r['mean_global_fraction'] for r in report['by_minimum_elevation']]
        self.assertGreater(fractions[0],.85)
        self.assertGreater(fractions[0],fractions[1])
        self.assertGreater(fractions[1],fractions[2])

if __name__=='__main__': unittest.main()
