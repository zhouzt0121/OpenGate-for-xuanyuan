#!/usr/bin/env python3
"""Build without Gradle. Requires Android API 35/build-tools 35 and JDK 17.

Set OG_JAVA (JDK home), OG_BUILD_TOOLS and OG_ANDROID_JAR, or use this workspace's
work/opengate-tools layout. Signing key stays outside the deliverable source.
"""
import os
import argparse
import shutil
import subprocess
import zipfile
import xml.etree.ElementTree as ET
from pathlib import Path

parser=argparse.ArgumentParser()
parser.add_argument('--experiments', action='store_true', help='Include development probes and tracking dependencies')
args=parser.parse_args()
project = Path(__file__).resolve().parent
workspace = project.parent.parent
tools = workspace / 'work/opengate-tools'
key = tools/'opengatelab-debug.jks'
if not key.exists():
    raise SystemExit('Signing key missing: restore the existing OpenGate key; refusing to create a different app identity.')
java_home = Path(os.environ['OG_JAVA']) if 'OG_JAVA' in os.environ else next(tools.glob('zulu*/Contents/Home'))
bt = Path(os.environ.get('OG_BUILD_TOOLS', str(tools / 'android-15')))
signer = bt / ('apksigner.bat' if os.name == 'nt' else 'apksigner')
android = Path(os.environ.get('OG_ANDROID_JAR', str(tools / 'android-35/android.jar')))
build = workspace / ('work/opengate-build-experiments' if args.experiments else 'work/opengate-build')
build.mkdir(parents=True, exist_ok=True)
for folder in ('classes', 'dex'):
    path = build / folder
    if path.exists():
        shutil.rmtree(path)
    path.mkdir()
env = dict(os.environ, JAVA_HOME=str(java_home), PATH=str(java_home/'bin')+os.pathsep+os.environ['PATH'])

def run(*args):
    subprocess.run([str(x) for x in args], check=True, env=env)

experiment=project/'experiments'
libraries=sorted((experiment/'libs').glob('*.jar')) if args.experiments else []
sources=sorted((project/'src').rglob('*.java'))
manifest=project/'AndroidManifest.xml'
assets=[]
if args.experiments:
    sources+=sorted((experiment/'src').rglob('*.java'))
    text=manifest.read_text().replace('</application>',(experiment/'manifest-activities.xml').read_text()+'</application>')
    manifest=build/'AndroidManifest.xml'
    manifest.write_text(text)
    assets=['-A',experiment/'assets']
resources=[]
if (project/'res').exists():
    run(bt/'aapt2', 'compile', '--dir', project/'res', '-o', build/'resources.zip')
    resources=[build/'resources.zip']
run(bt/'aapt2', 'link', '-o', build/'unsigned.apk', '--manifest', manifest, '-I', android, *resources, *assets)
run(java_home/'bin/javac', '-encoding', 'UTF-8', '--release', '8', '-classpath', os.pathsep.join(map(str,[android,*libraries])), '-d', build/'classes', *sources)
with zipfile.ZipFile(build/'classes.jar', 'w') as z:
    for p in (build/'classes').rglob('*.class'):
        z.write(p, p.relative_to(build/'classes'))
run(bt/('d8.bat' if os.name=='nt' else 'd8'), '--min-api', '34', '--lib', android, '--output', build/'dex', build/'classes.jar', *libraries)
with zipfile.ZipFile(build/'unsigned.apk', 'a', zipfile.ZIP_DEFLATED) as z:
    for p in (build/'dex').glob('classes*.dex'):
        z.write(p, p.name)
    for p in ((experiment/'jniLibs').rglob('*.so') if args.experiments else []):
        z.write(p, 'lib/'+str(p.relative_to(experiment/'jniLibs')))
    for p in (project/'licenses').glob('*'):
        if p.is_file() and (args.experiments or p.name.startswith(('Material-Symbols','Clean-Your-TV'))): z.write(p, 'assets/licenses/'+p.name)
run(bt/'zipalign', '-f', '4', build/'unsigned.apk', build/'aligned.apk')

version = ET.parse(project/'AndroidManifest.xml').getroot().attrib['{http://schemas.android.com/apk/res/android}versionName']
suffix='-experiments' if args.experiments else ''
apk = project.parent/f'OpenGate-{version}{suffix}.apk'
run(signer, 'sign', '--ks', key, '--ks-pass', 'pass:android', '--key-pass', 'pass:android', '--ks-key-alias', 'opengatelab', '--out', apk, build/'aligned.apk')
run(signer, 'verify', '--verbose', apk)
run(bt/'aapt2', 'dump', 'badging', apk)
print(apk)
