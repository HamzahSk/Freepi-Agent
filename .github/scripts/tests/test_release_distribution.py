"""Offline integration checks for release orchestration; no Android SDK required."""
import json
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[3]


class ReleaseDistributionTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.work = Path(self.temp.name)
        self.script = ROOT / '.github/scripts/build-release-apks.sh'
        self.env = dict(os.environ)
        self.env['PATH'] = str(self.work / 'bin') + os.pathsep + os.environ['PATH']
        (self.work / 'bin').mkdir()
        (self.work / 'bin/python3').symlink_to(shutil.which('python3'))
        (self.work / 'gradlew').write_text('''#!/usr/bin/env bash
set -euo pipefail
python3 - "$@" <<'PY'
import json, pathlib, sys
args = sys.argv[1:]
with open('calls.jsonl', 'a') as f: f.write(json.dumps(args) + '\\n')
kind = 'debug' if ':app:assembleDebug' in args else 'release'
abis = next(x.split('=', 1)[1] for x in args if x.startswith('-Pabis=')).split(',')
folder = pathlib.Path('app/build/outputs/apk') / kind
folder.mkdir(parents=True, exist_ok=True)
elements = []
for abi in abis:
 name = f'app-{abi}.apk'
 (folder / name).write_text(f'{kind}:{abi}')
 elements.append({'filters': [] if abi == 'universal' else [{'filterType': 'ABI', 'value': abi}], 'outputFile': name})
(folder / 'output-metadata.json').write_text(json.dumps({'elements': elements}))
PY
''')

    def run_build(self, abi='all'):
        return subprocess.run(['bash', str(self.script), '2.2.0', '2020099', abi, 'dist'],
                              cwd=self.work, env=self.env, capture_output=True, text=True)

    def test_all_public_abis_and_separate_debug_are_built_with_correct_properties(self):
        result = self.run_build()
        self.assertEqual(result.returncode, 0, result.stderr)
        files = sorted(p.name for p in (self.work / 'dist').iterdir())
        self.assertEqual(files, sorted(f'moviro-2.2.0-{abi}.apk' for abi in
                        ['arm64-v8a', 'armeabi-v7a', 'x86', 'x86_64', 'universal', 'debug-universal']))
        calls = [json.loads(line) for line in (self.work / 'calls.jsonl').read_text().splitlines()]
        self.assertEqual(len(calls), 3)
        for call in calls[:2]:
            self.assertIn(':app:assembleRelease', call)
            self.assertIn('-PpublicDistribution=true', call)
            self.assertIn('-PappVersionName=2.2.0', call)
            self.assertIn('-PappVersionCode=2020099', call)
        self.assertIn(':app:assembleDebug', calls[2])
        self.assertIn('-PdistributionDebug=true', calls[2])
        self.assertIn('-Pabis=universal', calls[2])
        self.assertNotIn('-PpublicDistribution=true', calls[2])
        self.assertEqual((self.work / 'dist/moviro-2.2.0-universal.apk').read_text(), 'release:universal')
        self.assertEqual((self.work / 'dist/moviro-2.2.0-debug-universal.apk').read_text(), 'debug:universal')

    def test_single_abi_includes_debug_and_invalid_abi_does_not_start_gradle(self):
        self.assertNotEqual(self.run_build('invalid').returncode, 0)
        self.assertFalse((self.work / 'calls.jsonl').exists())
        result = self.run_build('x86_64')
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertEqual(sorted(p.name for p in (self.work / 'dist').iterdir()),
                         ['moviro-2.2.0-debug-universal.apk', 'moviro-2.2.0-x86_64.apk'])

    def test_build_failure_stops_before_debug_or_partial_success(self):
        (self.work / 'gradlew').write_text('exit 42\n')
        self.assertEqual(self.run_build().returncode, 42)
        self.assertEqual(list((self.work / 'dist').iterdir()), [])

    def test_release_notes_recommend_public_universal_and_describe_debug(self):
        self.assertEqual(self.run_build().returncode, 0)
        changelog = self.work / 'CHANGELOG.md'
        changelog.write_text('## [2.2.0] - 2026-12-12\n\n### Fixed\n\n- Playback.\n')
        result = subprocess.run(['bash', str(ROOT / '.github/scripts/release-notes.sh'),
                                 '--version', '2.2.0', '--changelog', str(changelog), '--apk-dir', 'dist'],
                                cwd=self.work, env=self.env, capture_output=True, text=True)
        self.assertEqual(result.returncode, 0, result.stderr)
        self.assertIn('Choose `moviro-2.2.0-universal.apk`', result.stdout)
        self.assertIn('com.moviro.app.debug', result.stdout)
        self.assertIn('18+ switch is absent', result.stdout)
        self.assertIn('adb install -r moviro-2.2.0-universal.apk', result.stdout)
        self.assertNotIn('adb install -r moviro-2.2.0-debug', result.stdout)
        for abi in ['arm64-v8a', 'armeabi-v7a', 'x86', 'x86_64', 'universal', 'debug-universal']:
            self.assertIn(f'moviro-2.2.0-{abi}.apk', result.stdout)


if __name__ == '__main__':
    unittest.main()
