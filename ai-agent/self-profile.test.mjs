// Nova's own profile: generated from the code at build time, and used by the prompt and by the
// diagnosis. The point is that it cannot drift from the app: a tool added to TOOLS without appearing
// here fails this test, and the rule that stops her inventing settings travels with it.
//
// Run: node --test ai-agent/self-profile.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const page = fs.readFileSync(join(here, 'index.html'), 'utf8');
const gen = join(here, 'nova-self.gen.mjs');

/* Generate into a temp file so the test checks the generator, not a stale committed copy. */
const tmp = join(here, '.nova-self.test.js');
execFileSync(process.execPath, [gen, '--out', tmp], { stdio: 'pipe' });
const raw = fs.readFileSync(tmp, 'utf8');
fs.unlinkSync(tmp);

const box = { window: {} };
vm.createContext(box);
vm.runInContext(raw, box);
const P = box.window.NOVA_SELF;

test('the profile is generated with the rule, the engines, the settings and the files', () => {
  assert.ok(P, 'the generated file defines no profile');
  assert.match(P.rule, /مش في الملف/, 'the rule against inventing is missing');
  assert.ok(P.engines.length >= 3, 'the engines are missing: ' + JSON.stringify(P.engines));
  assert.ok(P.settings.length >= 10, 'the settings are missing');
  assert.ok(P.files.length >= 5, 'the files are missing');
  assert.ok(P.bridges.length >= 8, 'the bridges are missing');
});

test('every tool the model is given appears in the profile', () => {
  const block = page.slice(page.indexOf('var TOOLS=[{function_declarations:['), page.indexOf('\nvar ', page.indexOf('var TOOLS=[{function_declarations:[')));
  const declared = new Set([...block.matchAll(/\{\s*name:\s*'([a-z_0-9]+)'/g)].map((m) => m[1]));
  const inProfile = new Set(P.tools.map((t) => t.name));
  const missing = [...declared].filter((n) => !inProfile.has(n));
  assert.deepEqual(missing, [], 'tools declared but not in the profile: ' + missing.join(', '));
  assert.ok(P.tools.every((t) => t.what && t.what.length > 3), 'a tool has no description');
});

test('the settings are the ones the page really uses', () => {
  const used = new Set([...page.matchAll(/localStorage\.(?:get|set)Item\('(ai[A-Za-z0-9_]*)'/g)].map((m) => m[1]));
  const known = new Set(P.settings);
  const missing = [...used].filter((k) => !known.has(k));
  assert.deepEqual(missing, [], 'settings used by the page but not in the profile: ' + missing.join(', '));
});

test('the profile block reaches the prompt, and says what to do when it is missing', () => {
  const at = page.indexOf('function selfProfileBlock(');
  assert.ok(at > 0, 'selfProfileBlock is gone');
  const body = page.slice(at, page.indexOf('\nfunction ', at + 10));
  assert.match(body, /القاعدة/, 'the block does not carry the rule');
  assert.match(body, /مش موجود في النسخة دي/, 'the block has no answer when the profile is absent');
  const cap = page.slice(page.indexOf('function capBlock('), page.indexOf('function capText('));
  assert.ok(cap.includes('selfProfileBlock()'), 'the prompt does not include the profile');
  assert.ok(page.includes('<script src="nova-self.js"></script>'), 'the generated file is not loaded');
});
