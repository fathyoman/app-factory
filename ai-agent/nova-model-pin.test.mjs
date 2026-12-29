/* قفل الموديل: اختيار من كتالوج الموديلات لازم يبقى اختيار حقيقي ويعيش بعد إعادة التحميل.
 *
 * ٢٧ ديسمبر (فتحي): «قفل الموديل مش راضي يقل». السبب: صفوف الكتالوج (٥٧ صف) بتختار في الجسر
 * بس (`catalogSelect`)، و`aiBrainTier` — اللي الشاشة والسويتشات بتقراه — مابيتكتبش،
 * و`nvStateClean` بيمسح أي قيمة مش من التلاتة، فاختيار الكتالوج بيتمسح في أول إعادة تحميل.
 *
 * Run: node --test ai-agent/nova-model-pin.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { page, sliceFn } from './page-test-harness.mjs';

/* --- ١) الدوسة على صف كتالوج بتكتب الاختيار مكان ما الشاشة بتقراه --- */
test('الدوسة على صف كتالوج بتكتب aiBrainTier = cat:<id>', () => {
  const catRun = sliceFn('catRun');
  /* ٢٧ ديسمبر: الكتابة بقت من مكان واحد (nvBrainSetSel) عشان الاختيار يبقى قيمة واحدة،
     والفشل بيرجّع الحالة بدل ما يسيب المحرك على موديل والشاشة على غيره. */
  assert.match(catRun, /nvBrainSetSel\('cat:'\+id\)/, 'الاختيار مش بيتحفظ في aiBrainTier من المصدر الواحد');
  assert.match(catRun, /catalogSelect/, 'الاختيار مش بيتبعت للجسر');
  assert.match(catRun, /nvCatSelectBack\(_w\.prev\)/, 'فشل الحفظ مابيرجّعش الجسر للاختيار القديم');
  assert.match(catRun, /catMsg\(id,'مش قادر أحفظ الاختيار/, 'فشل الحفظ صامت');
});

test('السويتش بيعكس اختيار الكتالوج (مش بيفضل على التلاتة)', () => {
  const sel = sliceFn('brainSelTier');
  assert.match(sel, /var s=localStorage\.getItem\('aiBrainTier'\);/);
  assert.match(sel, /if\(s&&s!=='auto'\)\{return String\(s\);\}/, 'الاختيار المحفوظ مش بيرجع زي ما هو');
});

/* --- ٢) إعادة التحميل ما بتمسحش الاختيار --- */
function cleaner(store) {
  const a = page.indexOf('window.__nvClean=1;');
  assert.ok(a > 0, 'بلوك التنضيف مش موجود');
  const b = page.indexOf('setTimeout(function(){try{run();}catch(e){}},1500);', a);
  assert.ok(b > a, 'آخر بلوك التنضيف مش موجود');
  const open = page.lastIndexOf('(function(){', a);
  const close = page.indexOf('})();', b);
  assert.ok(open > 0 && close > b, 'حدود بلوك التنضيف مش موجودة');
  const src = page.slice(open, close + '})();'.length);
  const ctx = {
    console: { log() {} },
    localStorage: {
      getItem: (k) => (Object.prototype.hasOwnProperty.call(store, k) ? store[k] : null),
      setItem: (k, v) => { store[k] = String(v); },
      removeItem: (k) => { delete store[k]; },
    },
    setTimeout: () => 0,
    window: {},
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  vm.runInContext(src, ctx);
  return { ctx, store, run: () => ctx.window.nvStateClean() };
}

test('اختيار الكتالوج بيعيش بعد إعادة التحميل', () => {
  const c = cleaner({ aiBrainTier: 'cat:gemma-3-270m', aiProvider: 'gemini' });
  const fixed = c.run();
  assert.equal(c.store.aiBrainTier, 'cat:gemma-3-270m', 'اختيار الكتالوج اتمسح: ' + JSON.stringify(fixed));
});

test('قيمة مش معروفة لسه بتتمسح (الحاجز مفتحش الباب كله)', () => {
  const c = cleaner({ aiBrainTier: 'catty-999' });
  c.run();
  assert.equal(c.store.aiBrainTier, undefined, 'قيمة غلط عيّشت');
  const d = cleaner({ aiBrainTier: '4b' });
  d.run();
  assert.equal(d.store.aiBrainTier, '4b', 'اختيار من التلاتة اتمسح');
});

/* --- ٣) فشل الحفظ بيتقال --- */
function pickWorld(store, throwOnSet) {
  const said = [];
  const ctx = {
    console: { log() {} },
    Date, Math, JSON, setTimeout,
    localStorage: {
      getItem: (k) => (Object.prototype.hasOwnProperty.call(store, k) ? store[k] : null),
      setItem: (k, v) => { if (throwOnSet) { throw new Error('QuotaExceededError'); } store[k] = String(v); },
      removeItem: (k) => { delete store[k]; },
    },
    nvSay: (t) => said.push(String(t)),
    document: { getElementById: () => null },
    brainB: () => ({ setTier() {} }),
    brainTierInfo: () => ({}),
    brainSmallestFit: () => null,
    brainRefresh: () => {},
    brainLast: null,
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  vm.runInContext(['nvBrainSel', 'nvBrainSetSel', 'nvBrainRevert', 'nvBrainSelName', 'nvCatSelName']
    .map((f) => sliceFn(f)).join('\n') + '\n' + sliceFn('brainPick'), ctx);
  return { ctx, said, store, run: (c) => vm.runInContext(c, ctx) };
}

test('setItem بيرمي → رسالة صريحة بدل دوسة ضايعة', () => {
  const w = pickWorld({}, true);
  w.run('brainPick("4b")');
  const msg = w.said.join('\n');
  assert.match(msg, /مش قادر أحفظ الاختيار/, 'مفيش رسالة: ' + JSON.stringify(msg));
  assert.match(msg, /QuotaExceeded/, 'السبب مش مذكور');
});

test('setItem شغال → الاختيار بيتحفظ عادي', () => {
  const w = pickWorld({}, false);
  w.run('brainPick("4b")');
  assert.equal(w.store.aiBrainTier, '4b');
});

/* --- ٤) الجسر من غير tiers بيتقال، مش صفوف قديمة --- */
test('قايمة الموديلات مابقتش جاية من الجسر: الكتالوج هو المصدر، وغيابه بيتقال', () => {
  /* ٢٩ ديسمبر (فتحي): صفوف الأحجام اللي كانت بتيجي من statusJson.tiers اتشالت من الشاشة.
     القايمة الوحيدة هي الستة من الكتالوج، ولو الكتالوج مش موجود الصفحة تقول كده. */
  assert.doesNotMatch(page, /الجسر مابعتش قايمة الأحجام/, 'لسه فيه مسار بيرسم صفوف الجسر');
  assert.match(page, /كتالوج الموديلات مش موجود في النسخة دي\./, 'غياب الكتالوج مش مذكور');
});

/* --- ٥) تنزيل محتاج تأكيد رام: الصفحة بتسأل بدل ما تسكت --- */
test('الرام المشغولة بتسأل في الصفحة بدل «التنزيل مابدا» من غير سبب', () => {
  const dl = sliceFn('brainDl');
  assert.match(dl, /confirmCard\('تنزّل برضه؟'/, 'مفيش سؤال تأكيد في الصفحة');
  assert.match(dl, /b\.download\(\);/, 'التأكيد مش بيعيد التنزيل (الدوسة التانية)');
  assert.match(dl, /رام\|RAM\|تأكيد/, 'الحالة مش بتتعرف');
});
