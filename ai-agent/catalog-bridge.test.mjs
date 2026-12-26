/* Test: دوال الكتالوج بتنادي الجسر اللي فيها الدوال فعلًا.
 *
 * ٢٦ ديسمبر: فتحي بعت سكرين شوت من قايمة الموديلات وفيها رسالة حمرا «الجزء المسؤول عن الموديلات
 * مش موجود في النسخة دي — التطبيق محتاج تحديث». السبب: الصفحة كانت بتقرا window.Android، والدوال
 * (catalogCheck/catalogRam/catalogSelect/catalogDelete) موجودة على NovaBrain بس.
 *
 * Run: node --test ai-agent/catalog-bridge.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');

function fnBody(name) {
  const i = html.indexOf('function ' + name + '(');
  assert.ok(i > 0, 'مش موجود: ' + name);
  let j = html.indexOf('{', i);
  let depth = 0;
  for (; j < html.length; j++) {
    if (html[j] === '{') { depth++; } else if (html[j] === '}') { depth--; if (depth === 0) { j++; break; } }
  }
  return html.slice(i, j);
}

const CATALOG_FNS = ['catState', 'catRam', 'catDownload', 'catRun', 'catDelete'];

test('دوال الكتالوج بتاخد الجسر من NovaBrain', () => {
  for (const name of CATALOG_FNS) {
    const body = fnBody(name);
    assert.match(body, /window\.NovaBrain/, name + ' مش بيقرا NovaBrain');
    assert.ok(!/window\.Android/.test(body), name + ' لسه بيقرا Android');
  }
});

test('جسر Android مافيهوش دوال الكتالوج (لو اتضافت، الصفحة مش هتحتاج NovaBrain)', () => {
  const src = readFileSync(join(here, '..', 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');
  for (const m of ['catalogSelect', 'catalogCheck', 'catalogRam', 'catalogDelete']) {
    assert.ok(!src.includes(m + '('), m + ' اتضافت في MainActivity — راجع مكان النداء في الصفحة');
  }
});

test('دوال الكتالوج موجودة على NovaBrain', () => {
  const kt = readFileSync(join(here, '..', 'app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt'), 'utf8');
  for (const m of ['catalogSelect', 'catalogCheck', 'catalogRam', 'catalogDelete']) {
    assert.ok(kt.includes('fun ' + m + '('), m + ' مش موجودة في NovaBrain');
  }
});
