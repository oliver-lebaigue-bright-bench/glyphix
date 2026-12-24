import importlib.util
import pathlib
import sys
import unittest

root = pathlib.Path(__file__).resolve().parents[2]
spec = importlib.util.spec_from_file_location('mesh_frame', root / 'desktop-companion' / 'mesh_frame.py')
module = importlib.util.module_from_spec(spec)
sys.modules[spec.name] = module
spec.loader.exec_module(module)
SpectrumFrame = module.SpectrumFrame
fixture = bytes.fromhex(sys.argv.pop(1))

class InteropTest(unittest.TestCase):
    def test_java_fixture(self):
        frame = SpectrumFrame.decode(fixture)
        self.assertEqual(frame.sequence, 12)
        self.assertEqual(frame.presentation_micros, 34000)
        self.assertEqual(frame.encode(), fixture)
        for actual, expected in zip(frame.bands, (0,.1,.2,.3,.4,.5,.75,1)):
            self.assertLessEqual(abs(actual-expected), 1/65535)

    def test_reject_invalid(self):
        for raw in (fixture[:-1],fixture+b'\x00',b'BAD!'+fixture[4:]):
            with self.assertRaises(ValueError):
                SpectrumFrame.decode(raw)
        for bands in ((0,)*7,(float('nan'),)*8,(-1,)*8,(2,)*8):
            with self.assertRaises(ValueError):
                SpectrumFrame(0,0,bands)
        with self.assertRaises(ValueError): SpectrumFrame(-1,0,(0,)*8)

if __name__ == '__main__': unittest.main()
