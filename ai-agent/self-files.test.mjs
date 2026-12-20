// Nova reads her own bundled files, and proposes a fix with a real file and a real line. Read only:
// the installed code is never written from the page.
//
// Run: node --test ai-agent/self-files.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
function slice(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, name + ' is missing');
  let d = 0, i = page.indexOf('{', at);
  for (; i < page.length; i++) { if (page[i] === '{') d++; else if (page[i] === '}') { d--; if (!d) break; } }
  return page.slice(at, i + 1);
}
function run(files) {
  const ctx = {
    console, JSON, String, Number,
    window: { Android: { readAsset: (p) => files[p] || '' } }
  };
  ctx.Android = ctx.window.Android;
  vm.createContext(ctx);
  const list = (page.match(/var SELF_FILES=(\[[\s\S]*?\]);/) || [])[1];
  assert.ok(list, 'SELF_FILES is missing');
  vm.runInContext(['var SELF_FILES=' + list + ';', slice('selfReadAsset'), slice('selfFilesReport'), slice('selfFindLine'), slice('selfPropose')].join('\n'), ctx);
  return ctx;
}

test('a file the bridge returns is read, and one it does not is named as unreadable', () => {
  const ctx = run({ 'www/index.html': 'function addMsg(){}', 'www/nova-tiers.js': 'x' });
  const r = ctx.selfFilesReport();
  assert.equal(r.ok, 2, 'the readable files were not counted');
  assert.ok(r.no > 0, 'nothing was reported as unreadable');
  assert.ok(r.lines.some((l) => /www\/persona\.json: مش مقروء — الجسر رجّع فاضي/.test(l)), 'the unreadable line does not say why');
});

test('with no bridge at all it says unreadable instead of pretending', () => {
  const ctx = {
    console, JSON, String, Number, window: {}
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  const list = (page.match(/var SELF_FILES=(\[[\s\S]*?\]);/) || [])[1];
  vm.runInContext(['var SELF_FILES=' + list + ';', slice('selfReadAsset'), slice('selfFilesReport')].join('\n'), ctx);
  const r = ctx.selfFilesReport();
  assert.equal(r.ok, 0, 'files were reported readable without a bridge');
  assert.equal(r.no, r.lines.length, 'not every file was reported unreadable');
});

test('a proposal carries the real file, line number and the line as it is', () => {
  const ctx = run({ 'www/index.html': 'a\nb\nfunction brainPick(t){\n' });
  const out = ctx.selfPropose('مفتاح الموديل', 'function brainPick(', 'www/index.html', 'قول السبب لو الاختيار مارجعش');
  assert.match(out, /الملف: www\/index\.html/, 'no file');
  assert.match(out, /السطر: 3/, 'the line number is not the real one: ' + out);
  assert.match(out, /السطر دلوقتي: function brainPick\(t\)\{/, 'the line text is not the real one');
  assert.match(out, /مابعدّلش الكود المثبت/, 'the proposal does not say it is a proposal');
});

test('when the place is not in the file, it says so instead of inventing a line', () => {
  const ctx = run({ 'www/index.html': 'a\nb\n' });
  const out = ctx.selfPropose('حاجة', 'function nothingHere(', 'www/index.html', 'x');
  assert.match(out, /مش لاقية/, 'it did not say the place is missing');
  assert.ok(!/السطر: \d/.test(out), 'it invented a line number');
});

test('the diagnosis includes the file report, and the page reads only its own assets', () => {
  assert.ok(page.includes('selfFilesReport()'), 'the diagnosis does not report the files');
  const java = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', import.meta.url), 'utf8');
  assert.ok(java.includes('@JavascriptInterface public String readAsset(String path)'), 'the bridge method is missing');
  assert.ok(java.includes('isTrustedCaller()'), 'the bridge is not behind the trust check');
  assert.ok(java.includes('p.contains("..")'), 'path traversal is not refused');
  assert.ok(!/readAsset[\s\S]{0,400}(write|delete|save)/.test(java.slice(java.indexOf('readAsset'), java.indexOf('readAsset') + 500)), 'readAsset looks like it writes');
});
