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

/* ---- بنك الردود الجاهزة: المطابقة قبل البحث وقبل الموديل ---- */

const CANNED_HIT = {
  state: 'canned', score: 1, reply: 'أيوه، الرقية الشرعية هي القرآن والأدعية. بص على المقتبس.',
  source: { item_id: 23, title: 'الرحمة في الطب والحكمة لمحة', author: 'السيوطي', ord: 9, quote: 'العلاج بالقرآن (الرقية الشرعية)' }
};
const SEARCH_HIT = { conf: 0.71, title: 'كتاب تاني', ord: 1, quote: 'نص من كتاب تاني' };

test('بنك: رد جاهز بمصدره - رد مصري + اقتباس + اسم الكتاب + رقم المقطع', () => {
  fakeBridge({ status: { ready: true }, canned: CANNED_HIT, search: { ok: true, hits: [SEARCH_HIT] } });
  const a = k.answer('ايه هي الرقية الشرعية');
  assert.equal(a.via, 'canned', 'البنك بيسبق البحث');
  assert.match(a.text, /بص على المقتبس/);
  assert.match(a.text, /الرحمة في الطب والحكمة لمحة/);
  assert.match(a.text, /مقطع 10/);
  assert.match(a.text, /العلاج بالقرآن/);
});

test('بنك: رد بلا مصدر - مفيش كتاب ملزوق', () => {
  fakeBridge({ status: { ready: true }, canned: { state: 'canned', reply: 'أنا نوفا، مساعدك.', source: null } });
  const a = k.answer('مين انت');
  assert.equal(a.via, 'canned');
  assert.equal(a.source, null);
  assert.ok(a.text.indexOf('\u{1F4D6}') < 0, 'مفيش سطر مصدر');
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

test('الأولوية: بنك ثم بحث ثم موديل', () => {
  fakeBridge({ status: { ready: true }, canned: CANNED_HIT, search: { ok: true, hits: [SEARCH_HIT] } });
  const q = 'الرقية الشرعية';
  assert.equal(k.answer(q).via, 'canned');
  fakeBridge({ status: { ready: true }, canned: { state: 'none' }, search: { ok: true, hits: [SEARCH_HIT] } });
  assert.equal(k.answer(q).via, 'search');
  fakeBridge({ status: { ready: true }, canned: { state: 'none' }, search: { ok: true, hits: [] } });
  assert.equal(k.answer(q).via, 'model');
  clearBridge();
  assert.equal(k.answer(q).via, 'model');
});

/* ---- التحقق موصول بمسار الرد: مفيش جملة توصل لفتحي من غير سند ---- */

test('رد الموديل: الجمل المسنودة بتفضل، واللي مش مسنودة بتتشال، والاقتباس والمصدر بيفضلوا', () => {
  const hit = { conf: 0.8, title: 'الطب النبوي', author: 'ابن القيم', ord: 2, quote: 'الرقية الشرعية تكون بالقرآن والأدعية المأثورة' };
  fakeBridge({ status: { ready: true }, search: { ok: true, hits: [hit] } });
  const model = 'الرقية الشرعية تكون بالقرآن والأدعية المأثورة. وأفضل وقت ليها بعد صلاة الفجر في المسجد الكبير.';
  const r = k.verified('الرقية الشرعية', model);
  assert.equal(r.ok, true);
  assert.equal(r.dropped.length, 1, 'الجملة غير المسنودة اتشالت');
  assert.ok(r.text.indexOf('صلاة الفجر') < 0, 'الجملة غير المسنودة ظهرت في الرد');
  assert.ok(r.text.indexOf('الرقية الشرعية تكون بالقرآن') >= 0, 'الجملة المسنودة اتشالت');
  assert.match(r.text, /الطب النبوي/, 'اسم الكتاب اختفى');
  assert.match(r.text, /مقطع 3/, 'رقم المقطع اختفى');
});

test('رد الموديل اللي مفيش فيه جملة مسنودة: رفض صريح، مش نص مخترع', () => {
  const hit = { conf: 0.8, title: 'الطب النبوي', ord: 1, quote: 'الرقية الشرعية تكون بالقرآن والأدعية المأثورة' };
  fakeBridge({ status: { ready: true }, search: { ok: true, hits: [hit] } });
  const r = k.verified('الرقية الشرعية', 'الرقية بتتعمل بعد صلاة الفجر في المسجد الكبير دايماً.');
  assert.equal(r.ok, false);
  assert.equal(r.state, 'unsupported');
  assert.equal(r.text, k.STATE_TEXT.weak);
  assert.ok(r.text.indexOf('صلاة الفجر') < 0);
  assert.equal(r.dropped.length, 1);
});

test('مفيش نتيجة بحث: التحقق مابيخترعش رد، بيقول «مفيش»', () => {
  fakeBridge({ status: { ready: true }, search: { ok: true, hits: [] } });
  const r = k.verified('طريقة عمل الكشري', 'الكشري بيتعمل بالرز والعدس.');
  assert.equal(r.ok, false);
  assert.equal(r.text, k.STATE_TEXT.no_match);
  assert.ok(r.text.indexOf('العدس') < 0);
});

test('نص الأداة نفسه مسنود: الاقتباس اللي فيه بيعدّي التحقق', () => {
  const hit = { conf: 0.9, title: 'الجفر الجامع', author: '', ord: 2, quote: 'الجفر علم الحروف' };
  fakeBridge({ status: { ready: true }, search: { ok: true, hits: [hit] } });
  const out = k.tool({ query: 'الجفر الجامع' });
  assert.match(out, /الجفر علم الحروف/);
  const v = k.verify(out, [hit]);
  assert.equal(v.ok, true);
  assert.ok(v.text.indexOf('الجفر علم الحروف') >= 0, 'الاقتباس اتشال في التحقق');
});
