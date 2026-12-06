import importlib.util
from pathlib import Path
import unittest

spec=importlib.util.spec_from_file_location('antenna_trace',Path(__file__).resolve().parents[1]/'generate_antenna_trace.py')
generator=importlib.util.module_from_spec(spec);spec.loader.exec_module(generator)

class AntennaTraceGeneratorTest(unittest.TestCase):
    def test_example_tracks_only_inside_steering_window_and_with_line_of_sight(self):
        root=Path(__file__).resolve().parents[2]
        rows=generator.read_mobility(root/'my-simulations/scenarios/traces/JemulaX_Bern_Satellite_Pass.txt')
        result=generator.commands(rows)
        self.assertEqual(['enu','target','enu','enu'],[row[1] for row in result])
        target=tuple(x*generator.EARTH_RADIUS_M for x in generator.surface(46.8867944,7.4781694))
        for time in range(int(rows[-1][0])+1):
            mode=next(row[1] for row in reversed(result) if row[0]<=time)
            allowed=generator.tracking_allowed(generator.position(rows,time),target,30)
            self.assertEqual(allowed,mode=='target',time)
        self.assertFalse(generator.tracking_allowed(tuple(-x*1.1 for x in target),target,30),'Earth blocks the opposite-side satellite')
        self.assertEqual(result[-1][0],rows[-1][0])

    def test_sixty_degree_steering_starts_earlier_and_retains_horizon_limit(self):
        rows=[(0,-15,0,550000),(300,0,0,550000),(600,15,0,550000)]
        narrow=generator.commands(rows,lat=0,lon=0,max_steering=30)
        wide=generator.commands(rows,lat=0,lon=0,max_steering=60)
        narrow_start=next(row[0] for row in narrow if row[1]=='target')
        wide_start=next(row[0] for row in wide if row[1]=='target')
        self.assertLess(wide_start,narrow_start)
        target=tuple(x*generator.EARTH_RADIUS_M for x in generator.surface(0,0))
        origin=tuple(x*(generator.EARTH_RADIUS_M+550000) for x in generator.surface(10,0))
        self.assertFalse(generator.tracking_allowed(origin,target,30))
        self.assertTrue(generator.tracking_allowed(origin,target,60))
        blocked=tuple(x*(generator.EARTH_RADIUS_M+550000) for x in generator.surface(25,0))
        self.assertFalse(generator.tracking_allowed(blocked,target,60))

    def test_multiple_stations_handoff_to_the_closest_eligible_target(self):
        rows=[(0,0,-8,550000),(100,0,8,550000)]
        targets=[dict(latitude=0,longitude=-3),dict(latitude=0,longitude=3)]
        result=generator.commands_multi(rows,targets,max_steering=60)
        self.assertTrue(all(row[1]=='target' for row in result))
        self.assertEqual(-3,result[0][2])
        self.assertEqual(3,result[-1][2])
        self.assertEqual(1,sum(a[2]!=b[2] for a,b in zip(result,result[1:])))
        for time in range(101):
            current=next(row for row in reversed(result) if row[0]<=time)
            origin=generator.position(rows,time)
            chosen=tuple(x*generator.EARTH_RADIUS_M for x in generator.surface(current[3],current[2]))
            self.assertTrue(generator.tracking_allowed(origin,chosen,60))
            distances=[generator.length(tuple(x*generator.EARTH_RADIUS_M-origin[k] for k,x in enumerate(generator.surface(0,lon)))) for lon in [-3,3]]
            self.assertAlmostEqual(min(distances),generator.length(tuple(chosen[k]-origin[k] for k in range(3))),places=6)

    def test_multiple_stations_still_fall_back_to_nadir_without_a_visible_target(self):
        rows=[(0,0,0,550000),(10,0,1,550000)]
        result=generator.commands_multi(rows,[dict(latitude=0,longitude=180)],max_steering=60)
        self.assertEqual(['enu','enu'],[row[1] for row in result])
        with self.assertRaises(ValueError): generator.commands_multi(rows,[])

if __name__=='__main__': unittest.main()
