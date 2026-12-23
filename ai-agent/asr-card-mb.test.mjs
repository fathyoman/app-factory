/* كارت التفريغ: `mb` كان مستخدم في nvDictationCard من غير تعريف، فالكارت بيرمي ReferenceError
 * قبل ما يترسم والزرار ما بيظهرش.
 * اللي بيتأكد منه: المتغير متعرّف جوّه الدالة قبل أول استخدام.
 * اللي مش بيتأكد منه: شكل الكارت على الشاشة — ده محتاج جهاز. */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function fn(name) {
  const i = page.indexOf('function ' + name + '(');
  assert.ok(i > 0, 'مش لاقي ' + name);
  const j = page.indexOf('\n}\n', i);
  return page.slice(i, j + 3);
}

test('nvDictationCard بيعرّف mb قبل ما يستخدمه', () => {
  const body = fn('nvDictationCard');
  const decl = body.indexOf('var mb=');
  const use = body.indexOf("+mb+");
  assert.ok(use > 0, 'مش لاقي استخدام mb');
  assert.ok(decl > 0, 'mb مستخدم من غير تعريف في nvDictationCard');
  assert.ok(decl < use, 'mb بيتعرّف بعد استخدامه');
});

test('nvAsrCardText لسه بيعرّف mb بتاعه', () => {
  const body = fn('nvAsrCardText');
  assert.match(body, /var mb=Math\.round\(total\/1048576\)/);
});
