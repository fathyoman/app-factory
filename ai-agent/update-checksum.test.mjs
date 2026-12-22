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

// The page runs from file:///android_asset/www/index.html, and the WebView does not allow
// universal access from file URLs (MainActivity.java: setAllowFileAccessFromFileURLs only), so a
// fetch to the release-asset host is refused by the browser: github.com/.../releases/download/...
// redirects to release-assets.githubusercontent.com, which sends no Access-Control-Allow-Origin.
// The checksum therefore has to come from the API response the page already holds, where GitHub
// publishes it as `digest` on the asset itself.
function findWith(releases, opts) {
  const c = vm.createContext({ console });
  c.window = c;
  c.fetch = async (u) => {
    const url = String(u);
    if (url.indexOf('api.github.com') >= 0) { return { ok: true, json: async () => releases }; }
    if (opts && opts.checksumBlocked) { throw new TypeError('Failed to fetch'); }
    return { ok: true, text: async () => (opts && opts.checksumText) || '' };
  };
  vm.runInContext(extract('nvUpFind') + '\n;globalThis.__f=nvUpFind;', c);
  return c.__f();
}

const SHA = '544d6faad75d45b9820e168d552a82a6e4b4b3ee281ce3dd35162d1a4f1a7929';
const rel1312 = {
  tag_name: 'nova-1312', draft: false, html_url: 'https://github.com/o/r/releases/tag/nova-1312',
  published_at: '2026-12-22T15:00:00Z',
  assets: [
    { name: 'apk.sha256', size: 80, browser_download_url: 'https://github.com/o/r/releases/download/nova-1312/apk.sha256' },
    { name: 'signed.apk', size: 133684932, browser_download_url: 'https://github.com/o/r/releases/download/nova-1312/signed.apk', digest: 'sha256:' + SHA },
  ],
};

test('the published sha is read from the API digest, so a blocked checksum download cannot stop the install', async () => {
  const f = await findWith([rel1312], { checksumBlocked: true });
  assert.equal(f.vc, 1312);
  assert.equal(nvShaParse(f.digest), SHA, 'the digest on the APK asset is the published sha');
});

test('a release with no digest leaves the checksum file as the only source', async () => {
  const noDigest = JSON.parse(JSON.stringify(rel1312));
  delete noDigest.assets[1].digest;
  const f = await findWith([noDigest], { checksumText: SHA + '  signed.apk\n' });
  assert.equal(f.digest, '', 'a missing digest must stay empty');
  assert.equal(nvShaParse(f.digest), '', 'a missing digest must never become a checksum');
});

test('the newest published version is still the one offered', async () => {
  const older = { tag_name: 'nova-1311', draft: false, html_url: 'u', published_at: 'p', assets: [{ name: 'signed.apk', size: 1, browser_download_url: 'a' }] };
  const f = await findWith([older, rel1312], { checksumBlocked: true });
  assert.equal(f.vc, 1312);
  assert.equal(f.tag, 'nova-1312');
});
