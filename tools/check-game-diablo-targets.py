"""Check the complete Diablo entry and continuation contracts without executing any OEM code."""
import argparse
import hashlib
import json
from pathlib import Path
import re
import runpy
import zipfile


TOOLS = Path(__file__).resolve().parent
SOURCE = TOOLS.parent / 'android/app/src/main/java/ls/augment/com/hook'
DEX = runpy.run_path(str(TOOLS / 'check-launcher-module-targets.py'))


def profiles():
    src = (SOURCE / 'GameDiabloConfirmation.java').read_text(encoding='utf-8')
    pairs = re.findall(r'^\s*([A-Z_]+)\("([\w$]+)", "([\w$]+)", "([\w$]+)", '
                       r'"([\w$]+)", "([\w$]+)", (true|false)\)', src, re.M)
    if not pairs or len({pair[1] for pair in pairs}) != len(pairs):
        raise ValueError('Cannot read unique controller profiles')
    return pairs


def inspect(path):
    controller = re.search(r'PERFORMANCE\s*=\s*"([^"]+)"', (SOURCE / 'GameExtrasHook.java').read_text('utf-8'))[1]
    descriptor = 'L' + controller.replace('.', '/') + ';'
    with zipfile.ZipFile(path) as archive:
        identity = DEX['manifest_identity'](archive.read('AndroidManifest.xml'))
    if identity['package'] != 'cn.nubia.gameassist':
        raise ValueError('Expected GameAssist')
    classes, names = DEX['read_apk'](path)
    owner = classes.get(descriptor, {})
    results = {}
    for label, entry, prompt, gate, dismiss, context, layout in profiles():
        missing = []
        methods = [(entry + '(Ljava/lang/String;ZZ)V', False), (gate + '(Z)Z', False),
                   (prompt + '(Ljava/lang/Runnable;)V', True), (dismiss + '()V', True)]
        for signature, private in methods:
            flags = owner.get('methods', {}).get(signature)
            if flags is None or flags & 0x408 or (private and not flags & 2):
                missing.append(signature)
        field = context + ':Landroid/content/Context;'
        flags = owner.get('fields', {}).get(field)
        if flags is None or flags & 8:
            missing.append(field)
        resources = (['layout/game_assist_biablo_mode_dialog'] if layout == 'true'
                     else ['string/biablo_mode_dialog_title', 'string/biablo_mode_dialog_content2'])
        missing.extend(name for name in resources if name not in names)
        results[label] = {'entry': entry, 'dialog': prompt, 'missing': missing}
    matched = [name for name, result in results.items() if not result['missing']]
    return {'identity': identity, 'sha256': hashlib.sha256(path.read_bytes()).hexdigest(),
            'profiles': results, 'complete': matched, 'pass': bool(matched)}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--gameassist', action='append', type=Path, required=True)
    parser.add_argument('--output', type=Path, required=True)
    args = parser.parse_args()
    rows = [inspect(path) for path in args.gameassist]
    args.output.write_text(json.dumps(rows, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    for row in rows:
        print(row['identity'].get('versionName'), row['complete'] or 'no complete profile')
    # Partial support (e.g. a legacy entry only) is insufficient to certify the pair.
    return 0 if all(row['pass'] for row in rows) else 1


if __name__ == '__main__':
    raise SystemExit(main())
