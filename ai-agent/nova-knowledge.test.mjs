/* تستات قاعدة سلمى في الصفحة: التطبيع، الحالات، ومنع الرد من غير مقطع.
 * التشغيل: node --test ai-agent/nova-knowledge.test.mjs
 *
 * اللي بيتأكد منه فعلاً: إن تطبيع الصفحة مطابق لتطبيع البيلد (fixture مولّد من
 * Python)، وإن كل حالة بحث ليها رد واحد معروف، وإن أي جملة مش مسنودة بمقطع
 * بتتشال. اللي مابيتأكدش منه: إن البحث نفسه بيرجع الصح — ده بيتقاس في
 * tools/salma/eval.py على القاعدة الحقيقية.
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const require = createRequire(import.meta.url);
const k = require(join(here, 'nova-knowledge.js'));
const fixture = JSON.parse(readFileSync(join(here, '..', 'tools', 'salma', 'fixtures', 'normalization.json'), 'utf8'));

function fakeBridge(res) {
  globalThis.window = globalThis;
  globalThis.NovaKnowledge = {
    status: () => JSON.stringify(res.status || { ready: true, state: 'ready' }),
    search: () => JSON.stringify(res.search || { ok: true, hits: [], why: 'no_match' }),
    canned: () => JSON.stringify(res.canned || { state: 'none' })
  };
}
function clearBridge() { delete globalThis.NovaKnowledge; }

test('التطبيع مطابق للبيلد (fixture من Python)', () => {
  assert.ok(fixture.normalize.length > 10);
  for (const c of fixture.normalize) {
    assert.equal(k.normalize(c.inp), c.out, 'normalize(' + c.inp + ')');
  }
  for (const c of fixture.tokens) {
    assert.deepEqual(k.tokens(c.inp), c.out, 'tokens(' + c.inp + ')');
  }
  for (const c of fixture.groups) {
    assert.deepEqual(k.groups(c.inp), c.out, 'groups(' + c.inp + ')');
  }
  for (const c of fixture.expression) {
    assert.equal(k.expression(k.groups(c.inp), 'and'), c.and_, 'AND(' + c.inp + ')');
    assert.equal(k.expression(k.groups(c.inp), 'or'), c.or_, 'OR(' + c.inp + ')');
  }
});

test('تطبيع: تشكيل وتطويل وهمزات وتاء مربوطة', () => {
  assert.equal(k.normalize('اللّه'), 'الله');
  assert.equal(k.normalize('كتـــاب'), 'كتاب');
  assert.equal(k.normalize('أحمد'), 'احمد');
  assert.equal(k.normalize('إسلام'), 'اسلام');
  assert.equal(k.normalize('مكة'), 'مكه');
  assert.equal(k.normalize('مسؤول'), 'مسوول');
  assert.equal(k.normalize('هدى'), 'هدي');
});

test('من غير جسر: بيقول مش في النسخة، مش بيسكت', () => {
  clearBridge();
  const r = k.search('الرقية الشرعية');
  assert.equal(r.state, 'no_bridge');
  assert.match(k.format(r).text, /مش في النسخة/);
});

test('قاعدة مش منزّلة تفرّق عن مفيش نتيجة', () => {
  fakeBridge({ status: { ready: false, state: 'absent' } });
  const r = k.search('الرقية الشرعية');
  assert.equal(r.state, 'not_downloaded');
  assert.match(k.format(r).text, /مش منزّلة/);
});

test('قاعدة موجودة ومكسورة تفرّق عن مش منزّلة', () => {
  fakeBridge({ status: { ready: false, state: 'broken', lastError: 'ناقصة جداول: passages' } });
  const r = k.search('الرقية الشرعية');
  assert.equal(r.state, 'broken');
  assert.match(k.format(r).text, /مش سليمة/);
  assert.match(k.format(r).text, /ما اتمسحش/, 'لازم يطمنه إن الملف ما اتمسحش');
});

test('سؤال من غير كلمات: مفيش تخمين', () => {
  fakeBridge({ status: { ready: true } });
  const r = k.search('ايه');
  assert.equal(r.state, 'no_terms');
  assert.match(k.format(r).text, /مفيش/);
});

test('مفيش نتيجة: بيقول مفيش، ومفيش اقتباس', () => {
  fakeBridge({ status: { ready: true }, search: { ok: true, hits: [], why: 'no_match' } });
  const r = k.search('سعر البيتكوين');
  assert.equal(r.state, 'no_match');
  const f = k.format(r);
  assert.equal(f.ok, false);
  assert.match(f.text, /مفيش عندي في القاعدة/);
});

test('نتيجة ضعيفة تحت العتبة: مفيش إجابة، بس بيقول ليه', () => {
  fakeBridge({ status: { ready: true }, search: { ok: true, hits: [{ conf: 0.31, title: 'x', ord: 0, snippet: 'y' }] } });
  const r = k.search('كبسة لحم');
  assert.equal(r.state, 'weak');
  assert.match(k.format(r).text, /مش هألّف/);
});

test('نتيجة فوق العتبة: اقتباس + اسم الكتاب + رقم المقطع', () => {
  const hit = { conf: 0.71, title: 'الطب النبوي لمحة', author: 'ابن القيم', ord: 4, quote: 'الرقية الشرعية تكون بالقرآن والأدعية', snippet: 'الرقية' };
  fakeBridge({ status: { ready: true }, search: { ok: true, hits: [hit] } });
  const r = k.search('الرقية الشرعية');
  assert.equal(r.state, 'ok');
  const f = k.format(r);
  assert.equal(f.ok, true);
  assert.match(f.text, /الطب النبوي لمحة/);
  assert.match(f.text, /مقطع 5/);
  assert.match(f.text, /الرقية الشرعية تكون بالقرآن/);
});

test('جملة مش مسنودة بمقطع بتتشال، ولو فضل فاضي يبقى مش لاقي', () => {
  const hits = [{ conf: 0.8, title: 'الطب النبوي', ord: 1, quote: 'الرقية الشرعية تكون بالقرآن والأدعية المأثورة' }];
  const good = 'الرقية الشرعية تكون بالقرآن والأدعية المأثورة.';
  const bad = 'وأفضل وقت للرقية بعد صلاة الفجر مباشرة في المسجد الكبير.';
  const v1 = k.verify(good, hits);
  assert.equal(v1.ok, true);
  const v2 = k.verify(good + ' ' + bad, hits);
  assert.equal(v2.ok, true);
  assert.equal(v2.dropped.length, 1);
  assert.ok(v2.text.indexOf('صلاة الفجر') < 0, 'الجملة غير المسنودة اتشالت');
  const v3 = k.verify(bad, hits);
  assert.equal(v3.ok, false, 'مفيش جملة مسنودة = مش لاقي');
});

test('الأداة بترجع نص واحد فيه المصدر، أو نص الرفض', () => {
  fakeBridge({ status: { ready: true }, search: { ok: true, hits: [{ conf: 0.9, title: 'الجفر الجامع', author: '', ord: 2, quote: 'الجفر علم الحروف' }] } });
  const ok = k.tool({ query: 'الجفر الجامع' });
  assert.match(ok, /الجفر الجامع/);
  assert.match(ok, /مقطع 3/);
  fakeBridge({ status: { ready: true }, search: { ok: true, hits: [] } });
  assert.match(k.tool({ query: 'طريقة عمل الكشري' }), /مفيش/);
});


test('ready library no_match and weak results try the shipped books before the model', async () => {
  for (const search of [
    { ok: true, hits: [], why: 'no_match' },
    { ok: true, hits: [{ conf: 0.31, title: 'ضعيف', ord: 0, quote: 'نص ضعيف' }] }
  ]) {
    fakeBridge({ status: { ready: true, state: 'ready' }, search });
    const result = await k.answerAsync('سؤال في كتاب', {}, () => ({
      ok: true, inBooks: true, hits: [{ book: 'كتاب مشحون', text: 'مقطع موثّق من الكتاب' }]
    }));
    assert.equal(result.source, 'shipped');
    assert.equal(result.via, 'search');
  }
});

/* ---- بنك الردود الجاهزة: المطابقة قبل البحث وقبل الموديل ---- */

const CANNED_HIT = {
  state: 'canned', score: 1, reply: 'أيوه، الرقية الشرعية هي القرآن والأدعية. بص على المقتبس.',
  source: { item_id: 23, title: 'الرحمة في الطب والحكمة لمحة', author: 'السيوطي', ord: 9, quote: 'العلاج بالقرآن (الرقية الشرعية)' }
};
const SEARCH_HIT = { conf: 0.71, title: 'كتاب تاني', ord: 1, quote: 'نص من كتاب تاني' };

/* ٢٦ ديسمبر (فتحي): «مش عايز ردود جاهزه… لازم الموديل هو اللي يفكر». بنك الردود مابقاش بيرد
   خلاص: لو البنك رجّع رد جاهز، الصفحة بتتجاهله وتمشي على البحث/الموديل. */
test('بنك: الرد الجاهز مابقاش بيعرض — البحث هو اللي بيرد', () => {
  fakeBridge({ status: { ready: true }, canned: CANNED_HIT, search: { ok: true, hits: [SEARCH_HIT] } });
  const a = k.answer('ايه هي الرقية الشرعية');
  assert.notEqual(a.via, 'canned', 'البنك لسه بيرد على كلام المستخدم');
  assert.equal(a.via, 'search', 'البحث مش واخد الدور');
  assert.doesNotMatch(String(a.text || ''), /بص على المقتبس/, 'نص البنك لسه بيظهر');
});

test('بنك: رد جاهز من غير بحث = الموديل، مش نص ثابت', () => {
  fakeBridge({ status: { ready: true }, canned: { state: 'canned', reply: 'أنا نوفا، مساعدك.', source: null }, search: { ok: true, hits: [] } });
  const a = k.answer('مين انت');
  assert.notEqual(a.via, 'canned', 'البنك لسه بيرد');
  assert.equal(a.via, 'model');
});

test('بنك: سؤال شخصي/متغير بيروح للبحث مش للبنك', () => {
  fakeBridge({ status: { ready: true }, canned: { state: 'personal' }, search: { ok: true, hits: [SEARCH_HIT] } });
  const a = k.answer('كام سعر ايفون النهارده');
  assert.equal(a.via, 'search', 'البنك رفض، فالبحث واخد الدور');
});

test('بنك: مفيش مطابقة والبحث ضعيف - بيروح للموديل', () => {
  fakeBridge({ status: { ready: true }, canned: { state: 'none' }, search: { ok: true, hits: [{ conf: 0.31, title: 'x', ord: 0, quote: 'y' }] } });
  const a = k.answer('سؤال مش في البنك');
  assert.equal(a.via, 'model');
});

test('الأولوية: بحث ثم موديل (مفيش بنك)', () => {
  fakeBridge({ status: { ready: true }, canned: CANNED_HIT, search: { ok: true, hits: [SEARCH_HIT] } });
  const q = 'الرقية الشرعية';
  assert.equal(k.answer(q).via, 'search');
  fakeBridge({ status: { ready: true }, canned: { state: 'none' }, search: { ok: true, hits: [SEARCH_HIT] } });
  assert.equal(k.answer(q).via, 'search');
  fakeBridge({ status: { ready: true }, canned: { state: 'none' }, search: { ok: true, hits: [] } });
  assert.equal(k.answer(q).via, 'model');
  clearBridge();
  assert.equal(k.answer(q).via, 'model');
});

/* ٢٦ ديسمبر: جهاز من غير FTS5 مش معناه «مفيش في القاعدة». الحالة لازم تبقى مستقلة وبتقول
   السبب، عشان الشاشة ما تدّعيش إن الكتاب مافيهوش الحاجة. */
test('فهرس مش متاح مش «مفيش في القاعدة»', async () => {
  fakeBridge({ search: { ok: false, error: 'index_unavailable', why: 'FTS5 مش متاح: no such module: fts5' } });
  const r = await k.answer('حاجة أي كلام');
  assert.equal(r.state, 'index_unavailable', 'الحالة لازم تتفرّق عن no_match');
  const f = k.format(r);
  assert.ok(f.text.includes('الفهرس مش متاح'), 'النص لازم يقول السبب: ' + f.text);
  assert.ok(!f.text.includes('مفيش عندي في القاعدة'), 'مايقولش إن القاعدة مافيهاش: ' + f.text);
  clearBridge();
});
