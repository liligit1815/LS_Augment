"""Run the production display probe on the project's Android 16 Robolectric runtime."""
import os
from pathlib import Path
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
JAVA = Path(os.environ['JAVA_HOME']) / 'bin'
DEPS = ROOT / 'out/header-clock-20455/android-runtime/deps'
SRC = ROOT / 'android/app/src/main/java/ls/augment/com'


def main():
    jars = sorted(DEPS.glob('*.jar'))
    if not list(DEPS.glob('robolectric-*.jar')) or not list(DEPS.glob('android-all-16-*.jar')):
        raise SystemExit(f'Missing Android 16 test runtime under {DEPS}')
    with tempfile.TemporaryDirectory(prefix='duo-refresh-probe-') as tmp:
        cp = os.pathsep.join(map(str, [tmp, *jars]))
        subprocess.run([JAVA / 'javac', '-encoding', 'UTF-8', '-proc:none', '-cp', cp, '-d', tmp,
                        SRC / 'RefreshRatePolicyProbe.java', SRC / 'RefreshRateDevice.java', SRC / 'RefreshRateState.java',
                        ROOT / 'tools/tests/RefreshRateDeviceAndroidTest.java'], check=True)
        subprocess.run([JAVA / 'java', '-Dfile.encoding=UTF-8', '-cp', cp,
                        'org.junit.runner.JUnitCore', 'ls.augment.com.RefreshRateDeviceAndroidTest'],
                       cwd=tmp, check=True)


if __name__ == '__main__':
    main()
