"""Compile the real system-setting recovery engine and run its offline transaction cases."""
from pathlib import Path
import os
import subprocess

ROOT = Path(__file__).resolve().parent.parent
JAVA_HOME = Path(os.environ.get('JAVA_HOME', r'C:/Program Files/Android/openjdk/jdk-21.0.8'))
ANDROID_JAR = ROOT / 'audit-output/android-sdk/platforms/android-36/android.jar'
OUT = ROOT / 'audit-output/module-system-settings-tests'
OUT.mkdir(parents=True, exist_ok=True)
SOURCE = ROOT / 'android/app/src/main/java/ls/augment/com'
diagnostics = OUT / 'StartupDiagnostics.java'
diagnostics.write_text('package ls.augment.com; final class StartupDiagnostics {'
                       'static void record(String stage, String detail, Throwable error) {} }', encoding='utf8')
subprocess.run([str(JAVA_HOME / 'bin/javac.exe'), '-encoding', 'UTF-8', '-cp', str(ANDROID_JAR), '-d', str(OUT),
                *[str(SOURCE / name) for name in ('RootShell.java', 'DurablePreferences.java', 'ResetWriteFence.java',
                                                'ExtraDimControl.java', 'ExtraDimRuntime.java', 'ModuleSystemSettings.java',
                                                'RefreshRateState.java', 'RefreshRatePolicyProbe.java', 'RefreshRateTransaction.java', 'RefreshRateDevice.java')],
                str(diagnostics), str(ROOT / 'tools/TestModuleSystemSettings.java'),
                str(ROOT / 'tools/TestRefreshRate.java')], check=True)
reports = []
for suite in ('TestModuleSystemSettings', 'TestRefreshRate'):
    result = subprocess.run([str(JAVA_HOME / 'bin/java.exe'), '-cp', str(OUT) + os.pathsep + str(ANDROID_JAR),
                             'ls.augment.com.' + suite], stdout=subprocess.PIPE, text=True, check=True)
    reports.append(result.stdout)
    print(result.stdout.strip())
(OUT / 'result.txt').write_text(''.join(reports), encoding='utf-8')
