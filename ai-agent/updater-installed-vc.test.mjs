// Test: the number the update path trusts is the installed versionCode, not the build stamp.
//
// The shell serves the page as app.html?vc=<run+1000>, and that stamp is not the manifest's
// versionCode. When the two disagree, the page used to claim "you are on the latest" while it was
// not, and the APK gate rejected a file that really was newer. nvInstalledVc() asks the system
// first (Android.appVersion) and only falls back to the stamp when there is no bridge.
//
// Also: the native refusal must be a code (SAME_VERSION|vc) that the page parses, not an Arabic
// sentence the page matches — the refusal and the reassurance were the same words.
//
// Run: node ai-agent/updater-installed-vc.test.mjs [path/to/index.html]
import assert from 'node:assert/strict';
import test from 'node:test';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const HTML = process.argv[2] || process.env.HTML_PATH || path.join(HERE, 'index.html');
const html = fs.readFileSync(HTML, 'utf8');
const JAVA = path.join(HERE, '..', 'app', 'src', 'main', 'java', 'com', 'builder', 'htmlapp', 'ApkUpdateService.java');
const java = fs.readFileSync(JAVA, 'utf8');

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

function run(android, nvVC) {
  const sandbox = { window: { __nvVC: nvVC }, location: { search: '' } };
  if (android !== undefined) { sandbox.window.Android = android; }
  sandbox.Android = android;
  const ctx = vm.createContext(sandbox);
  vm.runInContext(extract('nvInstalledVc') + '\n' + extract('nvVc') + '\nnvInstalledVc;nvVc;', ctx);
  return ctx;
}

test('the system number wins over the build stamp', () => {
  const ctx = run({ appVersion: () => 1370 }, 1500);
  assert.equal(ctx.nvInstalledVc(), 1370);
  assert.equal(ctx.nvVc(), 1370);
});

test('no bridge falls back to the stamp instead of claiming zero', () => {
  const ctx = run(undefined, 1500);
  assert.equal(ctx.nvInstalledVc(), 1500);
  assert.equal(ctx.nvVc(), 1500);
});

test('a bridge that throws does not take the page down', () => {
  const ctx = run({ appVersion: () => { throw new Error('no bridge'); } }, 1500);
  assert.equal(ctx.nvInstalledVc(), 1500);
});

test('a bridge that answers zero means the stamp', () => {
  const ctx = run({ appVersion: () => 0 }, 1500);
  assert.equal(ctx.nvInstalledVc(), 1500);
});

test('nothing known is zero, not a guess', () => {
  const ctx = run(undefined, 0);
  assert.equal(ctx.nvInstalledVc(), 0);
  assert.equal(ctx.nvVc(), 0);
});

test('the check, the quiet check and the label all ask the system', () => {
  const check = extract('nvUpCheck0');
  assert.ok(/nvInstalledVc\(\)/.test(check), 'nvUpCheck0 must compare against the installed version');
  assert.ok(!/window\.__nvVC\s*\|\|\s*0/.test(check), 'nvUpCheck0 must not read the stamp directly');
  const quiet = extract('nvUpQuiet');
  assert.ok(/nvInstalledVc\(\)/.test(quiet), 'nvUpQuiet must compare against the installed version');
  const label = extract('nvVerLabel');
  assert.ok(/nvInstalledVc\(\)/.test(label), 'nvVerLabel must show the installed version');
});

test('the refusal is a code the page parses, not Arabic text it greps', () => {
  assert.ok(/fail\("SAME_VERSION\|" \+ myVc\)/.test(java), 'ApkUpdateService must fail with SAME_VERSION|vc');
  assert.ok(!/مفيش بيلد أحدث على main/.test(java), 'the "no newer build on main" claim must be gone');
  assert.ok(html.includes("m.indexOf('SAME_VERSION|')===0"), 'the page must parse the code');
  assert.ok(!html.includes("m.indexOf('أحدث نسخة')>=0"), 'the page must not treat Arabic text as success');
});

