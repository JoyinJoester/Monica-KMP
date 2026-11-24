#!/usr/bin/env python3
"""Explicit per-user Chromium host registration. Never writes autostart or browser preferences."""
import argparse
import json
import os
import platform
import tempfile
from pathlib import Path

HOST = 'com.monicapass.kmp.credentials.native_v2'
ORIGIN = 'chrome-extension://ocblbekhljjegadaehklnpblapjnpeho/'


def browser_directories(system, home, config_home=None):
    if system == 'Linux':
        config = Path(config_home or os.environ.get('XDG_CONFIG_HOME') or home / '.config')
        if not config.is_absolute():
            config = home / '.config'
        return [config / name / 'NativeMessagingHosts' for name in ['google-chrome', 'chromium', 'microsoft-edge', 'BraveSoftware/Brave-Browser']]
    if system == 'Darwin':
        config = Path(config_home) if config_home else home / 'Library/Application Support'
        return [config / name / 'NativeMessagingHosts' for name in ['Google/Chrome', 'Chromium', 'Microsoft Edge', 'BraveSoftware/Brave-Browser']]
    raise ValueError('Use install-windows.ps1 on Windows')


def registration(app, system):
    relative = 'bin/MonicaBrowserNative' if system == 'Linux' else 'Contents/MacOS/MonicaBrowserNative'
    launcher = app / relative
    return launcher, {'name': HOST, 'description': 'Monica KMP browser credentials', 'path': str(launcher),
                      'type': 'stdio', 'allowed_origins': [ORIGIN]}


def manage(action, app, system, home, config_home=None):
    launcher, expected = registration(app.resolve(), system)
    if action == 'install' and (not launcher.is_file() or not os.access(launcher, os.X_OK)):
        raise ValueError('The packaged native launcher is missing or not executable')
    changed = []
    preserved = []
    for directory in browser_directories(system, home, config_home):
        target = directory / (HOST + '.json')
        if target.is_symlink():
            preserved.append(str(target)); continue
        if target.exists():
            try:
                matches = json.loads(target.read_text()) == expected
            except (ValueError, OSError):
                matches = False
            if not matches:
                preserved.append(str(target)); continue
            if action == 'uninstall':
                target.unlink(); changed.append(str(target))
            continue
        if action == 'uninstall':
            continue
        directory.mkdir(parents=True, exist_ok=True)
        # link() publishes only if another installer has not created the destination.
        descriptor, temporary = tempfile.mkstemp(prefix='.monica-host-', dir=directory)
        try:
            with os.fdopen(descriptor, 'w', encoding='utf-8') as stream:
                json.dump(expected, stream, indent=2); stream.write('\n')
            os.link(temporary, target)
            changed.append(str(target))
        finally:
            Path(temporary).unlink(missing_ok=True)
    return {'changed': changed, 'preserved': preserved, 'autostartModified': False}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action', choices=['install', 'uninstall'])
    parser.add_argument('--app', type=Path, required=True, help='Linux app image root or macOS .app directory')
    args = parser.parse_args()
    print(json.dumps(manage(args.action, args.app, platform.system(), Path.home()), indent=2))


if __name__ == '__main__':
    main()
