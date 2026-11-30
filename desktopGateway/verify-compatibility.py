"""Run the same v1 grant fixture with old CLI/new desktop and new CLI/old desktop."""
import argparse
import os
from pathlib import Path
import subprocess

def verify(tests, previous, current, work, java):
    work.mkdir()
    def binary(app):
        return str(app/'resources/credential-gateway'/('monica-pass.exe' if os.name=='nt' else 'monica-pass'))
    for name, cli, server in [('new-server', previous, current), ('previous-server', current, previous)]:
        profile=work/(name+'-profile')
        profile.mkdir()
        cp=os.pathsep.join([str(tests),str(server/'*')])
        subprocess.run([java,'-Djava.awt.headless=true','-cp',cp,
            'com.monicapass.kmp.platform.DesktopProtocolPairProbeKt',binary(cli),str(work/name),name],
            env={**os.environ, 'LOCALAPPDATA':str(profile),'HOME':str(profile),'XDG_STATE_HOME':str(profile)},check=True,timeout=40)

if __name__=='__main__':
    p=argparse.ArgumentParser(description=__doc__)
    for name in ('tests','previous','current','work'):
        p.add_argument('--'+name,type=Path,required=True)
    p.add_argument('--java',default='java')
    a=p.parse_args();verify(a.tests.resolve(),a.previous.resolve(),a.current.resolve(),a.work.resolve(),a.java)
