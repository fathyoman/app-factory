// Every Java file in native-tts/ has to be copied into the app by the build. Version 1294 failed to
// compile in CI because NativeArz called PlaybackDrain and SpeedFactor, and the copy step listed its
// files one by one and did not have them: the local tests compiled the files directly, so nothing
// noticed until the build. This test reads the workflow and the folder and compares them.
//
// Run: node --test ai-agent/native-copy.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, '..');
const wf = fs.readFileSync(join(root, '.github/workflows/build-native.yml'), 'utf8');
const dir = join(root, 'native-tts');

/* Files that live in native-tts/ but are deliberately not part of the app build. */
const NOT_COPIED = new Set();

const onDisk = fs.readdirSync(dir).filter((f) => f.endsWith('.java'));
const copied = new Set([...wf.matchAll(/cp\s+native-tts\/([A-Za-z0-9_]+\.java)/g)].map((m) => m[1]));

test('every native-tts java file is copied into the app by the build', () => {
  const missing = onDisk.filter((f) => !copied.has(f) && !NOT_COPIED.has(f));
  assert.deepEqual(missing, [], 'not copied by build-native.yml, so the app cannot compile against them: ' + missing.join(', '));
});

test('the copy list does not name a file that is gone', () => {
  const ghosts = [...copied].filter((f) => !fs.existsSync(join(dir, f)));
  assert.deepEqual(ghosts, [], 'the workflow copies files that no longer exist: ' + ghosts.join(', '));
});

test('what NativeArz calls is in the list', () => {
  const arz = fs.readFileSync(join(dir, 'NativeArz.java'), 'utf8');
  const used = [...arz.matchAll(/\b(PlaybackDrain|SpeedFactor)\b/g)].map((m) => m[1]);
  for (const name of new Set(used)) {
    assert.ok(copied.has(name + '.java'), name + ' is used by NativeArz but not copied into the app');
  }
});

test('the CI job copies the same files, so it compiles what the release build compiles', () => {
  const ci = fs.readFileSync(join(root, '.github/workflows/ci-test.yml'), 'utf8');
  assert.match(ci, /cp native-tts\//, 'ci-test.yml never copies native-tts, so the app cannot compile there');
  assert.match(ci, /grep -E '\^ \+cp native-tts\/'/, 'the copy list is written by hand instead of read from build-native.yml');
});
