import importlib.util
import math
from pathlib import Path
import unittest

spec=importlib.util.spec_from_file_location('orbit_trace',Path(__file__).resolve().parents[1]/'generate_orbit_trace.py')
generator=importlib.util.module_from_spec(spec)
spec.loader.exec_module(generator)

def norm(v): return math.sqrt(sum(x*x for x in v))
def dot(a,b): return sum(x*y for x,y in zip(a,b))
def subtract(a,b): return tuple(x-y for x,y in zip(a,b))
def inertial(sample):
    t,lat,lon,alt=sample
    lat=math.radians(lat)
    lon=math.radians(lon)+generator.EARTH_ROTATION_RAD_S*t
    r=generator.EARTH_RADIUS_M+alt
    return (r*math.cos(lat)*math.cos(lon),r*math.cos(lat)*math.sin(lon),r*math.sin(lat))

class OrbitTraceTest(unittest.TestCase):
    def test_starts_above_zimmerwald_and_completes_one_inertial_revolution(self):
        points,meta=generator.orbit()
        self.assertEqual((46.8867944,7.4781694),tuple(round(x,7) for x in points[0][1:3]))
        self.assertAlmostEqual(2*math.pi*math.sqrt(meta['semi_major_axis_m']**3/generator.MU_M3_S2),meta['period_s'])
        self.assertLess(norm(subtract(inertial(points[-1]),inertial(points[0]))),4)
        advance=sum(math.acos(max(-1,min(1,dot(inertial(a),inertial(b))/meta['semi_major_axis_m']**2))) for a,b in zip(points,points[1:]))
        self.assertAlmostEqual(2*math.pi,advance,places=6)

    def test_rotating_earth_moves_ground_endpoint_west(self):
        points,meta=generator.orbit()
        expected=-math.degrees(generator.EARTH_ROTATION_RAD_S*meta['period_s'])
        self.assertAlmostEqual(expected,points[-1][2]-points[0][2],places=4)
        self.assertTrue(-25<expected<-23)

    def test_sampled_motion_satisfies_gravity_and_configured_inclination(self):
        points,meta=generator.orbit()
        a,b,c=map(inertial,points[:3])
        dt=points[1][0]-points[0][0]
        acceleration=tuple((c[i]-2*b[i]+a[i])/dt**2 for i in range(3))
        gravity=tuple(-generator.MU_M3_S2*x/norm(b)**3 for x in b)
        self.assertLess(norm(subtract(acceleration,gravity))/norm(gravity),.001)
        normal=(a[1]*b[2]-a[2]*b[1],a[2]*b[0]-a[0]*b[2],a[0]*b[1]-a[1]*b[0])
        self.assertAlmostEqual(86,math.degrees(math.acos(normal[2]/norm(normal))),places=8)
        for sample in points:
            self.assertEqual(550000,sample[3])
            self.assertLessEqual(abs(sample[1]),86.000001)
            self.assertLessEqual(abs(sample[2]),180)

    def test_coarse_samples_include_exact_simulation_endpoint(self):
        points,meta=generator.orbit()
        self.assertEqual(97,len(points))
        self.assertEqual(meta['duration_ms'],round(points[-1][0]*1000))
        self.assertTrue(all(a[0]<b[0] for a,b in zip(points,points[1:])))
        self.assertTrue(all(b[0]-a[0]==60 for a,b in zip(points[:-1],points[1:-1])))
        self.assertEqual(generator.orbit(),generator.orbit())

    def test_plane_and_phase_offsets_support_distinct_constellation_members(self):
        base,_=generator.orbit()
        plane,_=generator.orbit(plane_offset=45)
        phased,_=generator.orbit(phase=90)
        self.assertAlmostEqual(45,plane[0][2]-base[0][2])
        self.assertAlmostEqual(0,dot(inertial(base[0]),inertial(phased[0]))/norm(inertial(base[0]))**2,places=10)

    def test_adaptive_samples_are_dense_near_station_and_coarse_elsewhere(self):
        options=dict(phase=-10,plane_offset=.664512451)
        coarse,_=generator.orbit(**options)
        adaptive,meta=generator.orbit(**options,fine_window=15,fine_step=1)
        samples={row[0]:row for row in adaptive}
        for row in coarse:
            self.assertEqual(row,samples[row[0]],'Sampling must not alter the orbital solution')
        self.assertTrue(all(t in samples for t in range(100,211)))
        self.assertNotIn(1001,samples)
        self.assertIn(1020,samples)
        self.assertEqual(meta['duration_ms'],round(adaptive[-1][0]*1000))
        self.assertTrue(all(a[0]<b[0] for a,b in zip(adaptive,adaptive[1:])))
        self.assertEqual(1,meta['fine_sampling']['interval_s'])
        self.assertTrue(97<len(adaptive)<1000)
        with self.assertRaises(ValueError): generator.orbit(fine_window=15,fine_step=0)

    def test_invalid_parameters_are_rejected(self):
        for options in [dict(step=0),dict(step=.001),dict(altitude=-1),dict(inclination=20),dict(latitude=91),dict(step=float('nan'))]:
            with self.assertRaises(ValueError): generator.orbit(**options)

if __name__=='__main__': unittest.main()
