import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

test('download diagnostic names the one-byte Range probe as connectivity only', () => {
  assert.match(page, /run\('اتصال التنزيل'/);
  assert.match(page, /اتصال فقط · HTTP/);
  assert.match(page, /مش تنزيل الملف/);
  assert.doesNotMatch(page, /run\('التنزيل',async function\(\)\{[\s\S]{0,900}return \{ok:!!\(dj&&dj\.ok/);
});

test('a wrapped dry-run guard response is SIMULATED, never FAIL or PASS', () => {
  assert.match(page, /out\.indexOf\('\[وضع التجربة\]'\)>=0/);
  assert.match(page, /grade='simulated'/);
  assert.match(page, /محاكاة: الحاجز منع التنفيذ/);
});

test('dry-run simulations remain excluded from the working-skill count', () => {
  assert.match(page, /if\(st==='pass'\)\{worked\+\+;\}else if\(st==='sim'\)\{simmed\+\+;\}else\{broke\+\+;\}/);
  assert.match(page, /اشتغلت فعلًا · '\+simmed\+' محاكاة \(مش نجاح\)/);
});
