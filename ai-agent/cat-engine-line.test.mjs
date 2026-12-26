/* Test: كارت الجهاز بيقرا المحرك من الدالة اللي في الجسر فعلًا.
 *
 * البوابة رفضت v134 لأن catEngineLine كانت بتنادي NovaBrain.status()، والجسر في APK 1359
 * مالوش الدالة دي (عنده statusJson() بس). النتيجة على الجهاز: «مش معروف من الجسر» في كل الحالات،
 * يعني الحقل اللي البند كله عشانه ما اتقراش.
 *
 * التست بياخد الصفحة نفسها ويشغّل catEngineLine مع جسر شكله زي الحقيقي: statusJson بس.
 * Run: node --test ai-agent/cat-engine-line.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');

function extract(name) {
  const re = new RegExp('(?:^|\\n)function ' + name + '\\s*\\(', 'g');
  const m = re.exec(html);
  if (!m) { throw new Error('not found: ' + name); }
  let i = html.indexOf('{', m.index + m[0].length - 1);
  let depth = 0;
  for (; i < html.length; i++) {
    if (html[i] === '{') { depth++; } else if (html[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return html.slice(m.index, i);
}

function run(statusObj, bridgeShape) {
  const fn = new Function('window', extract('catEngineLine') + '\nreturn catEngineLine;');
  const w = { NovaBrain: {} };
  if (bridgeShape === 'statusJson') { w.NovaBrain.statusJson = () => JSON.stringify(statusObj); }
  if (bridgeShape === 'status') { w.NovaBrain.status = () => JSON.stringify(statusObj); }
  /* الصفحة بتنادي NovaBrain كاسم عام، مش window.NovaBrain. */
  globalThis.NovaBrain = w.NovaBrain;
  return fn(w)();
}

test('الدالة اللي الصفحة بتناديها موجودة في الجسر بالاسم ده', () => {
  assert.ok(html.includes('NovaBrain.statusJson'), 'الصفحة لازم تنادي statusJson');
  assert.ok(!/NovaBrain\.status\s*\(/.test(html), 'مفيش NovaBrain.status() — الجسر مالوش الدالة دي');
});

test('كارت الرسوميات', () => {
  const line = run({ backendInUse: 'opencl' }, 'statusJson');
  assert.ok(line.includes('كارت الرسوميات'), line);
});

test('المعالج بيتقال صريح إن الكارت مش مستخدم', () => {
  const line = run({ backendInUse: 'cpu/llama.cpp' }, 'statusJson');
  assert.ok(line.includes('المعالج'), line);
  assert.ok(line.includes('الكارت مش مستخدم'), line);
});

test('مفيش موديل محمّل ≠ المعالج', () => {
  const line = run({ backendInUse: 'none' }, 'statusJson');
  assert.ok(line.includes('مفيش موديل محمّل'), line);
  assert.ok(!line.includes('المعالج'), line);
});

test('جسر من غير الدالة بيقول مش معروف بدل ما يكدب', () => {
  const line = run({}, 'none');
  assert.ok(line.includes('مش معروف'), line);
});
