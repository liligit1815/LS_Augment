"""Exercise production sidebar Views with Android layout, scrolling and touch dispatch.

Uses the existing pinned Robolectric runtime. Business actions are recorded ports;
this is not a SystemUI installation or a device acceptance test.
"""
from pathlib import Path
import argparse
import os
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
STEP = ROOT / 'android/app/src/main/java/ls/augment/com/step'
DEPS = ROOT / 'out/header-clock-20455/android-runtime/deps'
OUT = ROOT / 'audit-output/step-sidebar-viewport-20261113'
JDK = Path(os.environ.get('JAVA_HOME', 'C:/Program Files/Android/openjdk/jdk-21.0.8')) / 'bin'


def extract(source, marker):
    start = source.index(marker)
    end = source.index('{', start) + 1
    depth = 1
    while depth:
        depth += (source[end] == '{') - (source[end] == '}')
        end += 1
    return source[start:end]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--mutation', action='store_true')
    args = parser.parse_args()
    source = (STEP / 'WorkspaceSideToolbar.java').read_text('utf-8')
    markers = ['FrameLayout wing(', 'LinearLayout column(', 'LinearLayout header(',
               'void layoutContent(', 'void resizeGrid(', 'void resizeRow(', 'void refreshTools(',
               'void toolSlot(', 'void tool(', 'Cell toolCell(', 'StepGlyph icon(', 'String toolCaption(',
               'final class ToolbarScroll', 'final class ToolbarItem', 'void addCell(',
               'void headerCell(', 'void finishGrid(', 'Drawable tileBackground(']
    methods = '\n'.join(extract(source, marker) for marker in markers)
    # The test uses the constructor's actual scroll wiring, including both wings.
    constructor = extract(source, 'WorkspaceSideToolbar(WorkspaceQuickBar owner,GameSpacePanelStyle style)')
    wiring = constructor[constructor.index('        leftHeader='):constructor.index('        brightness=')]
    wrapper = (ROOT / 'tools/tests/StepSidebarViewportFixture.java').read_text('utf-8')
    wrapper = wrapper.replace('// PRODUCTION_WIRING', wiring).replace('// PRODUCTION_METHODS', methods)
    variants = [('production', wrapper)]
    if args.mutation:
        variants += [
            ('orphan-caption', wrapper.replace('header?View.GONE:actionVisible()?View.VISIBLE:View.INVISIBLE',
                                              'header?View.GONE:View.VISIBLE')),
            ('invisible-click', wrapper.replace('return isEnabled() && actionVisible() && super.performClick();',
                                               'return super.performClick();')),
            ('stale-scroll', wrapper.replace('super.onScrollChanged(x,y,oldX,oldY);refreshItems();',
                                            'super.onScrollChanged(x,y,oldX,oldY);')),
        ]
    OUT.mkdir(parents=True, exist_ok=True)
    cp = os.pathsep.join(map(str, [ROOT / 'audit-output/android-sdk/platforms/android-36/android.jar',
                                  *DEPS.glob('*.jar')]))
    for label, candidate in variants:
        with tempfile.TemporaryDirectory(prefix='step-sidebar-viewport-') as tmp:
            folder = Path(tmp)
            fixture = folder / 'WorkspaceSideToolbar.java'
            fixture.write_text(candidate, encoding='utf-8')
            resource = folder / 'R.java'
            resource.write_text('package ls.augment.com;public class R {public static class drawable {public static final int ic_step_redmagic=1;}}', encoding='utf-8')
            result = subprocess.run([str(JDK / 'javac.exe'), '-J-Duser.language=en', '-encoding', 'UTF-8', '-cp', cp,
                                     '-d', str(folder), str(fixture), str(resource),
                                     str(ROOT / 'tools/tests/StepSidebarViewportAndroidTest.java'),
                                     str(STEP / 'StepGlyph.java'), str(STEP / 'GameSpacePanelStyle.java')],
                                    capture_output=True, text=True, encoding='utf-8', errors='replace')
            (OUT / (label + '-compile.log')).write_text(result.stdout + result.stderr, encoding='utf-8')
            if result.returncode:
                raise RuntimeError(result.stdout + result.stderr)
            runtime = os.pathsep.join(map(str, [folder, *DEPS.glob('*.jar')]))
            result = subprocess.run([str(JDK / 'java.exe'), '--add-opens=java.base/java.io=ALL-UNNAMED', '-Dfile.encoding=UTF-8',
                                     '-Drobolectric.dependency.repo.url=https://repo.maven.apache.org/maven2',
                                     '-Dsidebar.root=' + str(ROOT), '-Dsidebar.output=' + str(OUT),
                                     '-Dsidebar.variant=' + label, '-cp', runtime, 'org.junit.runner.JUnitCore',
                                     'ls.augment.com.step.StepSidebarViewportAndroidTest'],
                                    cwd=OUT, capture_output=True, text=True, encoding='utf-8', timeout=180)
            (OUT / (label + '.log')).write_text(result.stdout + result.stderr, encoding='utf-8')
            passed = result.returncode == 0 if label == 'production' else (
                result.returncode != 0 and 'AssertionError' in result.stdout + result.stderr)
            print(label, 'PASS' if passed else 'FAIL', flush=True)
            if not passed:
                raise RuntimeError(result.stdout + result.stderr)


if __name__ == '__main__':
    main()
