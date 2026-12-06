import importlib.util
import json
import math
from pathlib import Path
import struct
import tempfile
import unittest

spec=importlib.util.spec_from_file_location('rocket',Path(__file__).resolve().parents[1]/'generate_lovefield_rocket.py')
rocket=importlib.util.module_from_spec(spec);spec.loader.exec_module(rocket)

class RocketModelTest(unittest.TestCase):
    def test_mesh_is_finite_normalized_and_uses_confirmed_business_pin(self):
        model=rocket.build()
        self.assertEqual(46.9256369,model['location']['latitude'])
        self.assertEqual(7.4151673,model['location']['longitude'])
        self.assertEqual(20,model['height_m'])
        self.assertEqual(3,model['fin_count'])
        self.assertEqual(120,model['fin_spacing_deg'])
        self.assertFalse(model['ground_pad'])
        self.assertNotIn('base',[mesh['name'] for mesh in model['meshes']])
        z=[]
        for mesh in model['meshes']:
            self.assertEqual(len(mesh['positions']),len(mesh['normals']))
            self.assertEqual(0,len(mesh['positions'])%9)
            self.assertTrue(all(math.isfinite(value) for value in mesh['positions']+mesh['normals']))
            z+=mesh['positions'][2::3]
            for i in range(0,len(mesh['normals']),3):
                self.assertAlmostEqual(1,sum(x*x for x in mesh['normals'][i:i+3]),places=10)
        self.assertEqual(0,min(z));self.assertEqual(20,max(z))

    def test_native_kml_has_fixed_height_and_no_external_models(self):
        import xml.etree.ElementTree as ET
        with tempfile.TemporaryDirectory() as temp:
            path=Path(temp)/'rocket.kml';rocket.write_kml(rocket.build(),path);tree=ET.parse(path)
        ns={'k':'http://www.opengis.net/kml/2.2'}
        self.assertEqual('46.9256369',tree.find('.//k:LookAt/k:latitude',ns).text)
        self.assertEqual('7.4151673',tree.find('.//k:LookAt/k:longitude',ns).text)
        self.assertEqual([],tree.findall('.//k:Model',ns))
        self.assertEqual([],tree.findall('.//k:Point',ns))
        heights=[]
        for polygon in tree.findall('.//k:Polygon',ns):
            self.assertEqual('relativeToGround',polygon.find('k:altitudeMode',ns).text)
            heights.extend(float(point.split(',')[2]) for point in polygon.find('.//k:coordinates',ns).text.split())
        self.assertTrue(len(heights)>1000)
        self.assertEqual(0,min(heights));self.assertEqual(20,max(heights))

    def test_glb_structure_buffers_and_up_axis(self):
        with tempfile.TemporaryDirectory() as temp:
            path=Path(temp)/'rocket.glb';rocket.write_glb(rocket.build(),path)
            data=path.read_bytes()
        magic,version,total=struct.unpack_from('<III',data)
        self.assertEqual((0x46546c67,2,len(data)),(magic,version,total))
        size,kind=struct.unpack_from('<II',data,12)
        self.assertEqual(0x4e4f534a,kind)
        model=json.loads(data[20:20+size])
        binary_size,binary_kind=struct.unpack_from('<II',data,20+size)
        self.assertEqual(0x004e4942,binary_kind)
        self.assertEqual(model['buffers'][0]['byteLength'],binary_size)
        self.assertEqual(len(data),28+size+binary_size)
        for view in model['bufferViews']:
            self.assertLessEqual(view['byteOffset']+view['byteLength'],binary_size)
        self.assertEqual(20,max(a['max'][1] for a in model['accessors'] if 'max' in a),'glTF Y is up')

if __name__=='__main__':unittest.main()
