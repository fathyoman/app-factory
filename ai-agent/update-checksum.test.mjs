// The in-app updater hands a 111 MB file straight to the phone's installer. Before it does, the
// file must be proven to be the one that was published: the release carries apk.sha256 next to the
// APK, and the app compares. These tests cover the parts that decide that.
//
// Run: node --test ai-agent/update-checksum.test.mjs
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { webcrypto } from 'node:crypto';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const html = fs.readFileSync(path.join(HERE, 'index.html'), 'utf8');

function extract(name) {
  const re = new RegExp('(?:^|\\n)(?:async )?function ' + name + '\\s*\\(', 'g');
  const m = re.exec(html);
  if (!m) { throw new Error('not found in index.html: ' + name); }
  let i = html.indexOf('{', m.index + m[0].length - 1);
  let depth = 0;
  for (; i < html.length; i++) {
    const c = html[i];
    if (c === '{') { depth++; } else if (c === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return html.slice(m.index + 1, i);
}

const ctx = vm.createContext({ crypto: webcrypto, console });
ctx.window = ctx;
vm.runInContext([extract('nvShaHex'), extract('nvShaParse'), extract('nvShaMatch')].join('\n')
  + '\n;globalThis.__f={nvShaHex,nvShaParse,nvShaMatch};', ctx);
const { nvShaHex, nvShaParse, nvShaMatch } = ctx.__f;

test('the checksum file is read from its first 64 hex characters', () => {
  const txt = '4e032146156ee6cf1d5075eb80c0487dcd672f475dbefd77809702fc6adb47c7  Nova-1224.apk\n';
  assert.equal(nvShaParse(txt), '4e032146156ee6cf1d5075eb80c0487dcd672f475dbefd77809702fc6adb47c7');
});

test('an empty or junk checksum file yields nothing, so nothing is installed', () => {
  assert.equal(nvShaParse(''), '');
  assert.equal(nvShaParse('404: Not Found'), '');
  assert.equal(nvShaParse('<html>error</html>'), '');
});

test('comparison is case-insensitive and refuses an empty side', () => {
  const a = 'ABCDEF0123456789abcdef0123456789abcdef0123456789abcdef0123456789';
  assert.ok(nvShaMatch(a, a.toLowerCase()));
  assert.ok(!nvShaMatch(a, ''));
  assert.ok(!nvShaMatch('', ''));
  assert.ok(!nvShaMatch(a, a.slice(0, 63) + '0'));
});

test('the digest of the downloaded bytes is in the published format', async () => {
  const got = await nvShaHex(new TextEncoder().encode('abc'));
  assert.equal(got, 'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad');
  assert.equal(got.length, 64);
});

test('a corrupted download does not match the published checksum', async () => {
  const good = new TextEncoder().encode('the apk bytes');
  const bad = new TextEncoder().encode('the apk bytez');
  const want = await nvShaHex(good);
  assert.ok(nvShaMatch(want, await nvShaHex(good)));
  assert.ok(!nvShaMatch(want, await nvShaHex(bad)), 'one changed byte must be refused');
});

test('the OTA artifact digest GitHub publishes is read the same way', () => {
  const digest = 'sha256:21cc3e2318011c9b8246e5c6dbd07cbbde3cfaf9e349ebe3847516f5ddde58ea';
  const want = nvShaParse(digest);
  assert.equal(want, '21cc3e2318011c9b8246e5c6dbd07cbbde3cfaf9e349ebe3847516f5ddde58ea');
  assert.ok(nvShaMatch(want, want.toUpperCase()), 'case must not matter');
  assert.ok(!nvShaMatch(want, '21cc3e2318011c9b8246e5c6dbd07cbbde3cfaf9e349ebe3847516f5ddde58e0'), 'one different character must be refused');
});

test('a web bundle with no published digest is never stored', () => {
  assert.equal(nvShaParse(''), '', 'an empty digest must not become a match');
  assert.ok(!nvShaMatch('', ''), 'two missing digests are not a match');
});
