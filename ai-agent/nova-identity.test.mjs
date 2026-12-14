import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';
import { readFileSync } from 'node:fs';

const require = createRequire(import.meta.url);
const I = require('./nova-identity.js');

/* نفس ملف الشخصية الموجود في الريبو، منسوخ هنا كعيّنة اختبار. */
const persona = JSON.parse(readFileSync(new URL('./persona.sample.json', import.meta.url), 'utf8'));

test('الهوية نفسها على كل مزوّد', () => {
  const a = I.block(persona, { name: 'نوفا', provider: 'gemini' });
  const b = I.block(persona, { name: 'نوفا', provider: 'ollama' });
  const c = I.block(persona, { name: 'نوفا', provider: 'openai' });
  assert.equal(I.fingerprint(a), I.fingerprint(b));
  assert.equal(I.fingerprint(b), I.fingerprint(c));
});

test('اسم المزوّد ما بيدخلش البلوك', () => {
  const t = I.block(persona, { name: 'نوفا' });
  assert.deepEqual(I.leaks(t), []);
});

test('الاسم المختار بيغلب الاسم الافتراضي، والباقي بيفضل هو', () => {
  const d = I.block(persona);
  const l = I.block(persona, { name: 'لميس' });
  assert.match(d, /انت نوفا\./);
  assert.match(l, /انت لميس\./);
  assert.equal(d.split('\n').length, l.split('\n').length);
});

test('النبرة واللهجة والأسلوب والخطوط الحمرا موجودين', () => {
  const t = I.block(persona);
  assert.match(t, /نبرتك:/);
  assert.match(t, /لهجتك:/);
  assert.match(t, /أسلوبك:/);
  assert.match(t, /خطوط حمرا:/);
});

test('ملف شخصية ناقص ما بيكسرش البلوك', () => {
  const t = I.block({}, { name: 'نوفا' });
  assert.match(t, /انت نوفا\./);
  assert.equal(t.split('\n').length, 1);
});

test('البصمة بتفرّق بين نصين مختلفين', () => {
  assert.notEqual(I.fingerprint('أ'), I.fingerprint('ب'));
});
