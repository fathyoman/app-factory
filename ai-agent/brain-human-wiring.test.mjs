/* Test: كل مسار بيعرض سبب فشل المحرك لازم يمرّ على brainHuman.
 * بوابة v167: «مش قادر أقرا حالة الموديل: bridge dead» و«حالة الموديل رجعت ناقصة: engine load
 * failed: cannot mmap model file» كانوا بيطلعوا نص الجسر الخام — الدالة كانت موجودة والحبل مش موصول.
 * Run: node --test ai-agent/brain-human-wiring.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function grab(name) {
  const i = page.indexOf('function ' + name + '(');
  assert.ok(i > 0, name + ' مش موجودة');
  let d = 0;
  for (let j = page.indexOf('{', i); j < page.length; j++) {
    if (page[j] === '{') d++;
    else if (page[j] === '}') { d--; if (!d) return page.slice(i, j + 1); }
  }
  return '';
}

test('المسارين اللي بيطلّعوا سبب فشل المحرك بيمرّوا على brainHuman', () => {
  const body = grab('brainRefresh');
  assert.match(body, /brainStuck\('مش قادر أقرا حالة الموديل: '\+brainHuman\(/, 'مسار القراءة لسه بيطلّع نص خام');
  assert.match(body, /brainStuck\('حالة الموديل رجعت ناقصة: '\+brainHuman\(/, 'مسار الحالة الناقصة لسه بيطلّع نص خام');
});

test('النص الخام بيتحوّل لعربي مفهوم', () => {
  const sb = { console, String, Object, Number, Array, RegExp, JSON };
  sb.window = sb; sb.globalThis = sb;
  vm.createContext(sb);
  vm.runInContext(grab('brainClean') + '\n' + grab('brainHuman') + '\nglobalThis.__h=brainHuman;', sb);
  const h = sb.__h;
  assert.doesNotMatch(h('bridge dead'), /bridge/i, 'لسه بيقول bridge');
  assert.match(h('engine load failed: cannot mmap model file'), /ملف الموديل/);
  assert.doesNotMatch(h('engine load failed: cannot mmap model file'), /mmap|engine/i);
  assert.doesNotMatch(h('{"error":"boom"}'), /[A-Za-z]{3,}/, 'JSON إنجليزي لسه بيوصل');
});
