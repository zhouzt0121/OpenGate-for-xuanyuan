"""Host regressions: missing-key guard and exception-safe independent release."""
from pathlib import Path
import os, shutil, subprocess, tempfile, unittest

PROJECT=Path(__file__).resolve().parents[1]
ROOT=PROJECT.parent.parent
class HostTests(unittest.TestCase):
    def test_missing_signing_key_fails_before_build(self):
        with tempfile.TemporaryDirectory(prefix='missing-key-') as d:
            root=Path(d);p=root/'outputs/OpenGateLab';p.mkdir(parents=True)
            shutil.copy2(PROJECT/'build.py',p/'build.py')
            result=subprocess.run(['python3',str(p/'build.py')],text=True,capture_output=True)
            self.assertNotEqual(result.returncode,0)
            self.assertIn('Signing key missing',result.stderr)
            self.assertFalse((root/'work').exists())
    def test_failed_stop_does_not_skip_other_releases(self):
        java=next((ROOT/'work/opengate-tools').glob('zulu*/Contents/Home'))/'bin'
        with tempfile.TemporaryDirectory(prefix='release-fault-') as d:
            p=Path(d);test=p/'CleanupTest.java'
            test.write_text('''package cn.opengatelab.camera;
public class CleanupTest {
 public static void main(String[] args) {
  StringBuilder calls=new StringBuilder();
  ResourceCleanup.run(()->{calls.append("stop;");throw new IllegalStateException("injected");},
    ()->calls.append("release;"),()->{calls.append("next-stop;");throw new Exception("injected");},
    ()->calls.append("next-release;"));
  if(!calls.toString().equals("stop;release;next-stop;next-release;"))throw new AssertionError(calls);
 }
}''')
            subprocess.run([str(java/'javac'),'-d',d,str(PROJECT/'src/cn/opengatelab/camera/ResourceCleanup.java'),str(test)],check=True)
            subprocess.run([str(java/'java'),'-cp',d,'cn.opengatelab.camera.CleanupTest'],check=True)
if __name__=='__main__':unittest.main()
