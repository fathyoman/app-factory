// «مش عايز ردود جاهزه… لازم الموديل هو اللي يفكر» — القاعدة دي محروسة هنا.
//
// فتحي قالها مرتين بنفسه: «مش عايز ردود جاهزه عايز اتفكر في الكلام» و«اي كلمات مفتاحيه شيلها»
// و«لازما الموديل هو اللي يفكر في الحاجه لما ياخد». الرد الجاهز اللي كان بيفتح على كلمة اتشال:
// بنك الردود في القاعدة، والنص المشحون اللي كان بيرد بدل المكتبة، ورد الذاكرة الجاهز.
//
// اللي بيفضل (بأمره): البحث في الكتب بمقاطعه ومصادره (نص حقيقي مش قالب)، ورسائل النظام
// (فشل/نجاح/حالة) — دي حالة نظام مش رد على كلامه.
//
// التشغيل: node --test ai-agent/no-canned-replies.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const knowledgeSrc = readFileSync(new URL('./nova-knowledge.js', import.meta.url), 'utf8');

function loadKnowledge(bridge) {
  const sb = {
    window: { NovaBrain: bridge, NovaKnowledge: bridge },
    console, JSON, String, Number, Object, Array, Math, Date,
    setTimeout, clearTimeout,
    localStorage: { getItem: () => null, setItem: () => {} },
  };
  sb.window.window = sb.window;
  vm.createContext(sb);
  vm.runInContext(knowledgeSrc, sb);
  return sb.window.NovaKnowledgePage;
}

const CANNED = {
  state: 'canned', score: 1,
  reply: 'أيوه، الرقية الشرعية هي القرآن والأدعية. بص على المقتبس.',
  source: { item_id: 23, title: 'كتاب قديم', author: 'مؤلف', ord: 9, quote: 'اقتباس' },
};

test('a message that used to open a canned reply goes to the model instead', () => {
  /* نفس السؤال اللي كان بيطابق صف في البنك: مفيش بحث واثق → الموديل. */
  const api = loadKnowledge({
    status: () => JSON.stringify({ ready: true }),
    canned: () => JSON.stringify(CANNED),
    search: () => JSON.stringify({ ok: true, hits: [] }),
  });
  const a = api.answer('ايه هي الرقية الشرعية');
  assert.notEqual(a.via, 'canned', 'الرد لسه جاي من البنك');
  assert.equal(a.via, 'model', 'السؤال مش رايح للموديل');
});

test('a real passage from the books still answers, with its source', () => {
  /* البحث مش قالب: مقاطع حقيقية بمصادرها — دي مسموحة ومطلوبة. */
  const api = loadKnowledge({
    status: () => JSON.stringify({ ready: true }),
    canned: () => JSON.stringify(CANNED),
    search: () => JSON.stringify({ ok: true, hits: [{ conf: 0.72, title: 'كتاب تاني', ord: 1, quote: 'نص من كتاب تاني' }] }),
  });
  const a = api.answer('الكتاب بيقول ايه في الصبر');
  assert.equal(a.via, 'search', 'البحث مش واخد الدور');
  assert.match(String(a.text), /كتاب تاني/, 'المصدر مش في الرد');
});

test('the reply bank is gone from the knowledge module, not just skipped', () => {
  /* البنك = رد مكتوب مسبقًا على سؤال. البحث المشحون مش بنك: بيرجّع مقطع من كتاب بمصدره
     (v119 رجّعه بأمر الأب)، فالممنوع هنا هو البنك نفسه بس. */
  assert.equal((knowledgeSrc.match(/nvkCanned|canned:/g) || []).length, 0, 'لسه فيه كود بنك ردود في الموديول');
  assert.doesNotMatch(knowledgeSrc, /b\.canned\(/, 'لسه بينادي البنك');
});

test('the chat turn never displays a canned reply', () => {
  assert.doesNotMatch(page, /_kb\.via==='canned'/, 'الصفحة لسه بتعرض رد جاهز');
  assert.match(page, /_kb&&_kb\.via==='search'&&_kb\.text/, 'مسار الكتب مش مضبوط');
});

test('the memory answer feeds the context instead of replying', () => {
  assert.match(page, /if\(_ma&&_ma\.text&&!_ma\.miss\)\{NV_FACTS\.push\(/, 'الذاكرة مش بتحقن حقائق');
  assert.doesNotMatch(page, /addMsg\('bot',_ma\.text\)/, 'الذاكرة لسه بترد بنص جاهز');
});

test('system messages are still allowed — they are not replies to what he said', () => {
  /* دي حالة نظام مش رد على كلام فتحي: رسالة الفشل، استرجاع النص للخانة، شارة المصدر. */
  assert.match(page, /function nvTurnFailText\(/, 'رسالة الفشل اتشالت');
  assert.match(page, /nvComposerKeep\(/, 'استرجاع النص للخانة اتشال');
});

test('the command routers that still reply are listed for the next step (v119/v120)', () => {
  /* دول مش ردود جاهزة على كلام: دول أوامر بتنفّذ شغل، وسيبتهم بأمر الأب لحد ما الأدوات تتعمل. */
  for (const [name, re] of [
    ['NovaForge.turn', /NovaForge\.turn\(_t/],
    ['NovaTasks.turn', /NovaTasks\.turn\(_t/],
    ['nvModelCmd/nvDlCmd', /nvDlConfirm\(_t\)\|\|nvModelCmd\(_t\)/],
    ['nvOtaDecision', /nvOtaDecision\(_t\)/],
    ['nvRepairIntent', /nvRepairIntent\(_t\)/],
  ]) {
    assert.match(page, re, name + ' اتشال — ده كان المفروض يستنى v119/v120');
  }
});
