"""Shared ADB regression helpers. Mutating tests must run inside exclusive().

Uses OG_ADB/OG_DEVICE when supplied. Records an exact new-media inventory for
later reversible cleanup; never deletes existing videos or changes system rotation.
"""
from contextlib import contextmanager
from pathlib import Path
import fcntl, json, os, re, subprocess, time, uuid
import xml.etree.ElementTree as ET

PROJECT=Path(__file__).resolve().parents[1]
ROOT=PROJECT.parent.parent
ADB=os.environ.get('OG_ADB',str(Path.home()/'Library/Android/sdk/platform-tools/adb'))
DEVICE=os.environ.get('OG_DEVICE','a62bfd13')
PACKAGE='cn.opengatelab.camera'
BASE=f'/sdcard/Android/data/{PACKAGE}/files'
MEDIA=('/sdcard/Movies/OpenGateLab','/sdcard/Download/OpenGateLab')
VERSION=ET.parse(PROJECT/'AndroidManifest.xml').getroot().get('{http://schemas.android.com/apk/res/android}versionName')

def adb(*args, raw=False, timeout=35):
    p=subprocess.run([ADB,'-s',DEVICE,*map(str,args)],capture_output=True,timeout=timeout)
    if p.returncode:raise RuntimeError((p.stdout+p.stderr).decode(errors='replace'))
    return p.stdout if raw else p.stdout.decode(errors='replace')

def foreground(launcher=False):
    lines=adb('shell','dumpsys','activity','activities').splitlines()
    # Xiaomi can list the rear display first when it has focus.
    primary = False
    top = ''
    for line in lines:
        if line.startswith('Display #'):
            primary = line.startswith('Display #0 ')
        elif primary and 'topResumedActivity=' in line:
            top = line.strip()
            break
    if f'{PACKAGE}/.MainActivity' not in top and not (launcher and 'com.miui.home/.launcher.Launcher' in top):
        raise RuntimeError('Phone is in another page: '+top)
    return top

def broadcast(*args):return adb('shell','am','broadcast','-n',PACKAGE+'/.DiagnosticReceiver',*args)

def state(timeout=4):
    token='regression-'+uuid.uuid4().hex[:12]
    broadcast('--es','refreshState',token)
    deadline=time.monotonic()+timeout
    while time.monotonic()<deadline:
        s=json.loads(adb('shell','cat',BASE+'/state.json'))
        if s.get('diagnosticToken')==token:return s
        time.sleep(.08)
    raise RuntimeError('No fresh app state; stale files are not proof the camera is idle')

def wait(predicate,timeout=15):
    end=time.monotonic()+timeout;s={}
    while time.monotonic()<end:
        s=state()
        if predicate(s):return s
        time.sleep(.12)
    raise RuntimeError('State timed out: '+json.dumps(s,ensure_ascii=False))

@contextmanager
def exclusive():
    with open(ROOT/'work/v088-noise/phone-test.lock','a+') as lock:
        fcntl.flock(lock,fcntl.LOCK_EX|fcntl.LOCK_NB)
        foreground(True)
        # A fresh diagnostic response or absence of the app process is required.
        pid=adb('shell','pidof',PACKAGE).strip() if adb('shell','ps','-A').find(PACKAGE)>=0 else ''
        if pid:
            try:s=state()
            except RuntimeError:
                # A diagnostic broadcast can create a process without an Activity.
                # Open that existing app first; never install based on stale JSON.
                clients=adb('shell','dumpsys','media.camera')
                if not re.search(r'Active Camera Clients:\s*\[\]',clients):raise
                s=launch()
            assert not s['recording'] and not s['busy'], 'The app is recording or saving'
        yield

def launch():
    foreground(True);adb('shell','am','start','-n',PACKAGE+'/.MainActivity')
    wait(lambda s:s['previewReady'] and not s['busy'] and not s['recording'],25)
    # Camera state can be ready before the system's task-opening animation ends.
    time.sleep(.6);foreground()
    return wait(lambda s:s['previewReady'] and not s['busy'] and not s['recording'],10)

def install():
    foreground(True);adb('install','-r',ROOT/f'outputs/OpenGate-{VERSION}.apk')

def tap(x,y):
    foreground();return adb('shell','input','-d','0','tap',round(x),round(y))

def listing(folder):
    try:return set(adb('shell','ls','-1',folder).splitlines())
    except RuntimeError as e:
        if 'No such file or directory' in str(e):return set()
        raise

def inventory():return {p:sorted(listing(p)) for p in MEDIA}

def ui():
    text=adb('exec-out','uiautomator','dump','/dev/stdout')
    return list(ET.fromstring(text[text.index('<?xml'):text.index('</hierarchy>')+12]).iter('node'))

def click(label):
    for node in ui():
        if node.get('clickable')=='true' and label in (node.get('text'),node.get('content-desc')):
            l,t,r,b=map(int,re.findall(r'\d+',node.get('bounds')))
            tap((l+r)/2,(t+b)/2);return
    raise RuntimeError('No clickable label '+label)

def stop_owned_recording():
    s=state()
    if s['recording']:
        foreground();tap(*s['dockGeometry'][4:6])
    return wait(lambda s:not s['recording'] and not s['busy'],30)

@contextmanager
def recording(out,label):
    """Start owned test, always attempt a stop, persist before/after inventory.

    Keep the caller's recording section short: do not wait for previewReady,
    inspect slow UI trees, or perform network requests inside it.
    """
    out=Path(out);out.mkdir(parents=True,exist_ok=True)
    before=inventory();(out/(label+'-before.json')).write_text(json.dumps(before,indent=2))
    s=state();assert s['previewReady'] and not s['recording'] and not s['busy']
    attempted=False
    try:
        attempted=True;tap(*s['dockGeometry'][4:6])
        live=wait(lambda s:s['recording'],12)
        yield live
    finally:
        try:
            if attempted:stop_owned_recording()
        finally:
            after=inventory()
            new={p:sorted(set(after[p])-set(before[p])) for p in MEDIA}
            (out/(label+'-new-media.json')).write_text(json.dumps(new,indent=2))
