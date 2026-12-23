// ترتيب الرد: المحلي-first للأوفلاين بس. اللي حصل: «ايه الجديد» مع نت ومفتاح قعد ٢٥+ ثانية
// على «بيفكر» وهو بيجرب المحلي الأول، والتطبيق بان بطيء.
// الترتيب المطلوب: (١) مفيش نت/مفتاح → محلي. (٢) نت + مفتاح → سحابة، والمحلي احتياطي.
// (٣) سؤال كتب → الكتب الأول.
//
// Run: node --test ai-agent/cloud-first-routing.test.mjs
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '..');
const page = fs.readFileSync(path.join(ROOT, 'ai-agent/index.html'), 'utf8');

function grab(name) {
  const start = page.indexOf('function ' + name + '(');
  assert.ok(start > 0, name + ' مش موجودة');
  let depth = 0;
  for (let i = page.indexOf('{', start); i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(start, i + 1); }
  }
  throw new Error('مفيش قفل لـ' + name);
}

function ready(store, off) {
  const src = 'var OFF={on:' + (off ? 'true' : 'false') + '};var liveOn=false;\n' + grab('nvCloudKeyReady') + '\nreturn nvCloudKeyReady;';
  const ls = { getItem: (k) => (k in store ? store[k] : null) };
  return new Function('localStorage', src)(ls)();
}

test('فيه مفتاح جيميني ونت → السحابة جاهزة', () => {
  assert.equal(ready({ aiProvider: 'gemini', geminiKey: 'AIza-x' }, false), true);
});

test('مفيش مفتاح → المحلي هو اللي يبدأ', () => {
  assert.equal(ready({ aiProvider: 'gemini', geminiKey: '' }, false), false);
  assert.equal(ready({}, false), false);
});

test('الوضع بدون نت → السحابة مش جاهزة حتى لو فيه مفتاح', () => {
  assert.equal(ready({ aiProvider: 'gemini', geminiKey: 'AIza-x' }, true), false);
});

test('المزوّد المختار هو اللي بيتقاس مفتاحه، مش أي مفتاح قديم', () => {
  assert.equal(ready({ aiProvider: 'groq', groqKey: '', geminiKey: 'AIza-x' }, false), false);
  assert.equal(ready({ aiProvider: 'groq', groqKey: 'gsk-x' }, false), true);
  assert.equal(ready({ aiProvider: 'openrouter', orKey: 'sk-or-x' }, false), true);
  assert.equal(ready({ aiProvider: 'pollinations' }, false), true, 'pollinations مش محتاج مفتاح');
});

test('المحلي مش بيبدأ قبل السحابة لما فيه مفتاح', () => {
  const at = page.indexOf('المحلي مش بيبدأ قبل السحابة');
  assert.ok(page.includes('!nvCloudKeyReady()'), 'بلوك المحلي الأول مش مربوط بغياب المفتاح');
  assert.match(page, /if\(!att&&!bookRefused&&reply===null&&window\.NovaBrain&&NovaBrain\.ready&&!nvCloudKeyReady\(\)\)/,
    'شرط المحلي الأول لسه من غير بوابة المفتاح');
});

test('المحلي لسه احتياطي لما كل المزوّدين يقعوا', () => {
  assert.match(page, /if\(reply===null&&lastErr!=='__nvConsent'&&lastErr!=='__nvDeadline'&&!nvTurnAborted\(\)&&!OFF\.on&&window\.NovaBrain\)/,
    'مسار الاحتياطي المحلي اتشال');
  assert.ok(page.includes("srcTag='من الموبايل'"), 'الرد الاحتياطي مابقاش بيقول إنه من الموبايل');
});

test('الكتب لسه الأول لما السؤال بيذكرها', () => {
  assert.match(page, /booksAsked\(/, 'بوابة الكتب اتشالت');
  assert.ok(page.includes("offlineJob('books'"), 'مسار بحث الكتب اتشال');
});

test('«بدون نت» مابتتكررش في سطر الرد', () => {
  assert.match(page, /\(\(OFF\.on&&srcTag!=='بدون نت'\)\?' • بدون نت':''\)/,
    'اللاحقة لسه بتضيف «بدون نت» على srcTag اللي أصله «بدون نت»');
});
