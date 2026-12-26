/* المكتبة المشحونة (١٩ كتاب جوه الـAPK) بترجع للطريق — كبحث حقيقي.
 *
 * اللي بيتأكد منه: المشي بيرجّع مقطع فعلي، والرد بيقتبسه بمصدره (اسم الكتاب + العنوان)،
 * ومفيش أي جملة مكتوبة مسبقًا بتتعرض مكان الكتاب. لو مفيش مقطع، الصفحة تكمّل للموديل.
 * والذاكرة: «مالقيتش» مابقاش يتحط في سياق الموديل كأنه معلومة.
 *
 * اللي مابيتأكدش منه: إن BrainWalk نفسه بيلاقي المقاطع الصح في الكتب الحقيقية — ده بيتقاس
 * على الجهاز، والتستات دي على الشكل والمسارات.
 *
 * التشغيل: node --test ai-agent/shipped-books-search.test.mjs */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const require = createRequire(import.meta.url);
const k = require(join(here, 'nova-knowledge.js'));
const page = readFileSync(join(here, 'index.html'), 'utf8');

function noBigLibrary() {
  globalThis.window = globalThis;
  globalThis.NovaKnowledge = {
    status: () => JSON.stringify({ ready: false, state: 'not_downloaded' }),
    search: () => JSON.stringify({ ok: true, hits: [], why: 'no_match' })
  };
}
function bigLibraryHit() {
  globalThis.window = globalThis;
  globalThis.NovaKnowledge = {
    status: () => JSON.stringify({ ready: true, state: 'ready' }),
    search: () => JSON.stringify({ ok: true, hits: [{ conf: 0.9, title: 'الفتوحات', ord: 3, quote: 'نص من القاعدة الكبيرة' }] })
  };
}
function walk(hits) {
  return () => JSON.stringify({
    ok: true, inBooks: true, answeredFromBooks: true,
    citations: hits || [{ book: 'الفتوحات المكية', heading: 'باب الصبر', text: 'الصبر حبس النفس عن الجزع', coverage: 0.8 }]
  });
}

test('المكتبة الكبيرة مش موجودة: المشحونة بتاخد الدور بمقطع حقيقي ومصدره', async () => {
  noBigLibrary();
  const r = await k.answerAsync('الكتاب بيقول ايه في الصبر', { limit: 2 }, walk());
  assert.equal(r.via, 'search', 'الرد لازم يكون بحث');
  assert.equal(r.source, 'shipped');
  assert.ok(r.text.includes('«الصبر حبس النفس عن الجزع»'), 'المقطع نفسه مقتبس');
  assert.ok(r.text.includes('📖 الفتوحات المكية — باب الصبر'), 'المصدر مكتوب: الكتاب والعنوان');
  assert.ok(r.text.includes('مكتبة التصوف المشحونة'), 'بيقول أي مكتبة');
  assert.ok(!r.text.includes('مش هخترع'), 'مفيش نص جاهز');
});

test('المشي مالقاش حاجة: الصفحة تكمّل للموديل، مش رد جاهز', async () => {
  noBigLibrary();
  const r = await k.answerAsync('ازاي أعمل شاي', { limit: 2 }, () => JSON.stringify({ ok: true, inBooks: false, answer: 'السؤال ده مش موجود في الكتب اللي عندي.' }));
  assert.equal(r.via, 'model', 'مالقاش = الموديل');
  assert.ok(!String(r.text || '').includes('«'), 'مفيش اقتباس مخترع');
});

test('الجسر واقع أو المشي رمى: الموديل', async () => {
  noBigLibrary();
  const a = await k.answerAsync('حاجة في الكتب', {}, () => { throw new Error('boom'); });
  assert.equal(a.via, 'model');
  const b = await k.answerAsync('حاجة في الكتب', {}, null);
  assert.equal(b.via, 'model');
  const c = await k.answerAsync('حاجة في الكتب', {}, () => JSON.stringify({ ok: false, kind: 'NOJOB' }));
  assert.equal(c.via, 'model');
});

test('المكتبة الكبيرة موجودة وردت: المشحونة ماتتنادىش', async () => {
  bigLibraryHit();
  let called = 0;
  const r = await k.answerAsync('الرقية الشرعية', { limit: 2 }, () => { called++; return JSON.stringify({ ok: true, inBooks: true, citations: [{ book: 'x', text: 'y' }] }); });
  assert.equal(r.via, 'search');
  assert.equal(called, 0, 'المشحونة اتنادت والمكتبة الكبيرة موجودة');
  assert.ok(r.text.includes('نص من القاعدة الكبيرة'));
});

test('مقاطع المشحونة بتتاخد بالشكل الصح من JSON المشي', () => {
  const hits = k.shippedHits(JSON.stringify({ ok: true, inBooks: true, citations: [
    { book: 'كتاب أ', heading: 'فصل', text: '  نص   فيه مسافات  ' },
    { book: 'كتاب ب', text: '' }
  ] }));
  assert.equal(hits.length, 1, 'المقطع الفاضي بيتشال');
  assert.equal(hits[0].title, 'كتاب أ');
  assert.equal(hits[0].heading, 'فصل');
  assert.equal(hits[0].quote, 'نص فيه مسافات', 'المسافات بتتوحد');
});

test('الصفحة: مسار الكتب بيستنى answerAsync بجسر المهام، مش النداء المتزامن', () => {
  assert.match(page, /NovaKnowledgePage\.answerAsync\(_t,\{limit:2\}/, 'الصفحة لسه على النداء القديم');
  assert.match(page, /offlineJob\('books','',q,/, 'المشي مش عن طريق جسر المهام');
  assert.doesNotMatch(page, /NovaBrain\.askBooks\(/, 'نداء متزامن بيجمّد الصفحة');
});

test('الذاكرة: «مالقيتش» مابيتحطش في سياق الموديل', () => {
  assert.match(page, /_ma\.text&&!_ma\.miss/, 'الحقائق بتتحط من غير شرط على miss');
  assert.doesNotMatch(page, /مفيش موديل اشتغل على السؤال ده/, 'جملة «مفيش موديل اشتغل» لسه موجودة');
  assert.match(page, /function nvMemMiss\(q\)\{\s*return 'مالقيتش حاجة في كلامك المحفوظ/, 'nvMemMiss لسه بيرجّع نص');
});
