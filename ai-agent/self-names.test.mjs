// The names and paths the self diagnosis uses have to be the real ones. Version 1293 guessed them
// from class names and reported two bridges missing and two files unreadable that were all fine:
// AccessApi is registered as NovaBridge, NovaContractBridge as NovaContract, and persona.json lives
// at the assets root, not under www/. This test reads the real registration and the real files, so a
// guessed name fails here instead of lying to Fathy on his phone.
//
// Run: node --test ai-agent/self-names.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const page = fs.readFileSync(join(here, 'index.html'), 'utf8');
const main = fs.readFileSync(join(here, '..', 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');

const bridgeBlock = page.slice(page.indexOf('var SELF_BRIDGES=['), page.indexOf('];', page.indexOf('var SELF_BRIDGES=[')));
const bridges = [...bridgeBlock.matchAll(/\{js:'([A-Za-z]+)'/g)].map((m) => m[1]);
const filesBlock = page.slice(page.indexOf('var SELF_FILES=['), page.indexOf('];', page.indexOf('var SELF_FILES=[')));
const files = [...filesBlock.matchAll(/'([^']+)'/g)].map((m) => m[1]);

/* A registered bridge ends with ), "Name"); or }, "Name"); — the "Android" object is tens of
   thousands of characters long, so the name is matched where it is, not by proximity to the call. */
const registered = new Set([...main.matchAll(/"([A-Za-z]+)"\);/g)].map((m) => m[1]));

test('every bridge the diagnosis checks is a name the app really registers', () => {
  assert.ok(bridges.length >= 6, 'the bridge list is too short: ' + bridges.join(','));
  for (const b of bridges) {
    assert.ok(registered.has(b), 'the diagnosis looks for "' + b + '", which nothing registers. Registered: ' + [...registered].join(', '));
  }
});

test('the diagnosis does not invent a name that is not registered', () => {
  for (const wrong of ['AccessApi', 'NovaContractBridge']) {
    assert.ok(!bridges.includes(wrong), 'the class name ' + wrong + ' is back in the list instead of its registered name');
  }
});

test('every file the diagnosis reads exists where the build puts it', () => {
  assert.ok(files.length >= 6, 'the file list is too short');
  for (const f of files) {
    const p = f.startsWith('www/')
      ? join(here, f.slice(4))                                  // ai-agent/<name> becomes assets/www/<name>
      : join(here, '..', 'app/src/main/assets', f);              // everything else is an asset as-is
    assert.ok(fs.existsSync(p), 'the diagnosis reads "' + f + '" but it is not at ' + p);
  }
});

test('the paths that were wrong in 1293 are not in the list any more', () => {
  assert.ok(!files.includes('www/persona.json'), 'persona.json is at the assets root, not under www/');
  assert.ok(!files.includes('www/skills/index.tsv'), 'skills/index.tsv is at the assets root, not under www/');
});
