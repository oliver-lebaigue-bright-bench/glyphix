import hashlib
import importlib.util
import pathlib
import tempfile
import unittest
from unittest.mock import patch

source = pathlib.Path(__file__).resolve().parents[2] / 'simpmusic-integration' / 'pipepipe_tls_patch.py'
spec = importlib.util.spec_from_file_location('locked_patch', source)
mod = importlib.util.module_from_spec(spec)
spec.loader.exec_module(mod)

class CacheTests(unittest.TestCase):
    def test_verified_input_cached_and_reused(self):
        expected = hashlib.sha256(b'fixture').hexdigest()
        with tempfile.TemporaryDirectory() as temp, patch.object(mod.shutil, 'which', return_value='/usr/bin/curl'), patch.object(mod.subprocess, 'check_output', return_value=b'fixture') as request:
            with patch.object(mod.Path, 'home', return_value=pathlib.Path(temp)/'empty-home'), patch.dict(mod.os.environ, {'GRADLE_USER_HOME':str(pathlib.Path(temp)/'empty-gradle')}):
                args = ('a.jar','example.group','module','1','https://example.invalid/a.jar',expected,temp)
                self.assertEqual(mod.read_locked(*args), b'fixture')
                call=request.call_args.args[0]
                self.assertIn('--retry', call); self.assertIn('--retry-max-time', call); self.assertIn('--proto', call)
                self.assertEqual(mod.read_locked(*args), b'fixture')
                request.assert_called_once()
                self.assertTrue((pathlib.Path(temp)/'example.group/module/1'/expected/'a.jar').is_file())
    def test_invalid_input_never_cached(self):
        expected=hashlib.sha256(b'right').hexdigest()
        with tempfile.TemporaryDirectory() as temp, patch.object(mod.shutil,'which',return_value='/usr/bin/curl'), patch.object(mod.subprocess,'check_output',return_value=b'wrong'):
            with patch.object(mod.Path, 'home', return_value=pathlib.Path(temp)/'empty-home'), patch.dict(mod.os.environ, {'GRADLE_USER_HOME': str(pathlib.Path(temp)/'empty-gradle')}):
                with self.assertRaises(RuntimeError):mod.read_locked('a.jar','g','m','1','https://example.invalid/a.jar',expected,temp)
                self.assertEqual(list(pathlib.Path(temp).rglob('a.jar')),[])
if __name__ == '__main__':unittest.main()
