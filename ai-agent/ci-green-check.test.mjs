import test from 'node:test';
import assert from 'node:assert/strict';
import { newestRunVerdict } from '../scripts/ci-green-check.mjs';

test('أحدث run أخضر = يعدّي', () => {
  const v = newestRunVerdict([{ status: 'completed', conclusion: 'success', run_number: 9 }]);
  assert.equal(v.ok, true, v.why);
});

test('الثقب القديم: قديم أخضر وأحدث أحمر = يترفض', () => {
  const v = newestRunVerdict([
    { status: 'completed', conclusion: 'failure', run_number: 10 },
    { status: 'completed', conclusion: 'success', run_number: 9 },
  ]);
  assert.equal(v.ok, false, 'أي run أخضر في القايمة مش دليل — الأحدث هو الحكم');
  assert.match(v.why, /failure/);
});

test('أحدث run لسه شغال = يترفض (مفيش شحن على أمل)', () => {
  const v = newestRunVerdict([{ status: 'in_progress', conclusion: null, run_number: 11 }]);
  assert.equal(v.ok, false, v.why);
});

test('مفيش أي run = يترفض', () => {
  assert.equal(newestRunVerdict([]).ok, false);
  assert.equal(newestRunVerdict(undefined).ok, false);
});
