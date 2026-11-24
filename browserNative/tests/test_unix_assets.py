import importlib.util
import json
import os
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SPEC = importlib.util.spec_from_file_location('unix_installer', ROOT / 'install-unix.py')
installer = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(installer)


class UnixAssetsTest(unittest.TestCase):
    def test_install_and_uninstall_preserve_changed_and_foreign_registrations(self):
        with tempfile.TemporaryDirectory(prefix='monica-native-install-') as temporary:
            root = Path(temporary)
            app, config = root / 'app with spaces', root / 'config'
            launcher, _ = installer.registration(app.resolve(), 'Linux')
            launcher.parent.mkdir(parents=True)
            launcher.write_text('#!/bin/sh\nexit 0\n')
            launcher.chmod(0o755)
            directories = installer.browser_directories('Linux', root, config)
            directories[0].mkdir(parents=True)
            foreign = directories[0] / (installer.HOST + '.json')
            foreign.write_text('{"foreign": true}')
            installed = installer.manage('install', app, 'Linux', root, config)
            self.assertEqual(3, len(installed['changed']))
            self.assertEqual([str(foreign)], installed['preserved'])
            changed = Path(installed['changed'][0])
            value = json.loads(changed.read_text()); value['path'] = '/other/launcher'
            changed.write_text(json.dumps(value))
            removed = installer.manage('uninstall', app, 'Linux', root, config)
            self.assertEqual(2, len(removed['changed']))
            self.assertTrue(changed.exists()); self.assertEqual('{"foreign": true}', foreign.read_text())
            self.assertFalse(removed['autostartModified'])



if __name__ == '__main__':
    unittest.main()
