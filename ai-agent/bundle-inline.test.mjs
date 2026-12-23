// ضمّ ملفات الـJS جوّه الحزمة. المشكلة: الحزمة (OTA) بتحمل index.html لوحده، فأي ملف JS جديد
// كان بيحتاج APK جديد عشان يوصل — وفتحي رافض إن كل قدرة تحتاج بناء كامل.
// الحل: وقت البناء بس، محتوى كل <script src="…"> محلي بيتحط جوّه الصفحة في IIFE.
//
// Run: node --test ai-agent/bundle-inline.test.mjs
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execFileSync } from 'node:child_process';
import test from 'node:test';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '..');
const PAGE = path.join(ROOT, 'ai-agent/index.html');
const repoPage = fs.readFileSync(PAGE, 'utf8');

function build() {
  const out = path.join(fs.mkdtempSync(path.join(os.tmpdir(), 'nova-inline-')), 'nova-web.html');
  execFileSync(process.execPath, [path.join(ROOT, 'scripts/inline-js.mjs'), PAGE, out], { stdio: 'pipe' });
  return fs.readFileSync(out, 'utf8');
}

test('مفيش سكربت محلي خارجي في الحزمة', () => {
  const html = build();
  const left = html.match(/<script src="[^"]+\.js"><\/script>/g) || [];
  assert.deepEqual(left, [], 'فيه سكربتات لسه خارجية: ' + left.join(', '));
});

test('محتوى الملفات فعلًا جوّه الحزمة، مش اسمهم بس', () => {
  const html = build();
  assert.ok(html.includes('nova.compose.tools.v1'), 'محتوى nova-compose.js مش موجود');
  assert.ok(html.includes('data-inlined="nova-compose.js"'), 'nova-compose.js مش مضموم');
  assert.ok(html.includes('data-inlined="nova-core/core.js"'), 'ملفات nova-core/ مش مضمومة');
  assert.ok(html.length > repoPage.length * 1.2, 'الحزمة مش أكبر من الصفحة — الضم ماحصلش');
});

test('كل ملف مضموم ملفوف في نطاق مغلق', () => {
  const html = build();
  const blocks = html.split('<script data-inlined="').slice(1);
  assert.ok(blocks.length >= 30, 'عدد الملفات المضمومة أقل من المتوقع: ' + blocks.length);
  for (const b of blocks) {
    const name = b.slice(0, b.indexOf('"'));
    assert.ok(b.includes('(function(){'), name + ' مش ملفوف في IIFE');
    assert.ok(b.includes('})();'), name + ' مفيش قفل للـIIFE');
  }
});

test('الصفحة في الريبو مابتتغيّرش — التطوير بيفضل شغال لوحده', () => {
  build();
  assert.equal(fs.readFileSync(PAGE, 'utf8'), repoPage, 'index.html في الريبو اتغيّر');
  assert.ok(repoPage.includes('<script src="nova-compose.js"></script>'), 'السكربت الخارجي اتشال من الريبو');
});

test('ملف مذكور ومش موجود بيفشّل البناء بدل صفحة ناقصة', () => {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'nova-inline-miss-'));
  const page = path.join(dir, 'index.html');
  fs.writeFileSync(page, '<html><body><script src="ghost.js"></script></body></html>');
  assert.throws(() => execFileSync(process.execPath, [path.join(ROOT, 'scripts/inline-js.mjs'), page, path.join(dir, 'out.html')], { stdio: 'pipe' }));
});
