/* قفل الموديل: اختيار واحد بس — مش اختيارين ON في نفس الوقت.
 *
 * ٢٧ ديسمبر (فتحي، بعد v187): سكرين شوت فيه مفتاحين ON مع بعض — سويتش «قوي» (4b)
 * وصف كتالوج Gemma. السبب إن الشاشة كانت بتقرا «المختار» من مصدرين: السويتشات من
 * aiBrainTier، وصفوف الكتالوج من الجسر (catalogCheck.chosen) — والجسر بيختار موديل
 * الكتالوج قبل التنزيل، فالمصدرين صح في نفس اللحظة.
 *
 * القاعدة اللي بيتحقق منها الملف ده: aiBrainTier قيمة واحدة، وكل مفتاح في الشاشة
 * بيتحسب منها هي بس. فمهما دُست، ولو حتى الجسر لسه بيقول حاجة تانية، الـON واحد.
 *
 * Run: node --test ai-agent/nova-model-single.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { page, sliceFn } from './page-test-harness.mjs';

const TIERS = [
  { tier: '4b', label: 'قوي', model: 'Qwen3-4B', sizeLabel: '2.3 جيجا', ramLabel: '2.5 جيجا', diskLabel: '2.4 جيجا', diskFits: true, ramVerdict: 'fits', installed: true },
  { tier: '1.7b', label: 'متوسط', model: 'Qwen3-1.7B', sizeLabel: '1.1 جيجا', ramLabel: '1.2 جيجا', diskLabel: '1.2 جيجا', diskFits: true, ramVerdict: 'fits', installed: true },
  { tier: '0.6b', label: 'خفيف', model: 'Qwen3-0.6B', sizeLabel: '378 ميجا', ramLabel: '600 ميجا', diskLabel: '400 ميجا', diskFits: true, ramVerdict: 'fits', installed: true },
];

function catRow(id, name) {
  return {
    id, name, vendor: 'Google', sizeLabel: '200 ميجا', ramLabel: '500 ميجا', needDiskLabel: '250 ميجا',
    verdictKind: 'fits', verdictLabel: 'ينفع على جهازك', verdictWhy: 'رام كفاية', params: '0.27',
    licenseLabel: 'Apache-2.0', installKnown: true, installed: true, tested: true, hasVision: false, caps: '',
  };
}
const CATS = [catRow('gemma-3-270m', 'Gemma 3 270M'), catRow('qwen3-4b-cat', 'Qwen3 4B كتالوج')];

/* بيئة الشاشة: localStorage حقيقي (Map)، وجسر مزيّف، ودوال الصفحة نفسها من index.html. */
function screen(store, opts = {}) {
  const fail = opts.failWrite === true;
  const ctx = {
    console: { log() {} },
    localStorage: {
      getItem: (k) => (Object.prototype.hasOwnProperty.call(store, k) ? store[k] : null),
      setItem: (k, v) => { if (fail) { throw new Error('QuotaExceededError'); } store[k] = String(v); },
      removeItem: (k) => { delete store[k]; },
    },
    document: { getElementById: () => null, querySelectorAll: () => [] },
    setTimeout: () => 0,
    __catMsgStore: {},
    __bridgeChosen: opts.bridgeChosen || null,
    catModelById: (id) => (id ? { id, name: id } : null),
    catDescJson: () => ({ id: 'x' }),
    nvMb: (n) => String(n),
    nvSay: () => {},
    nvB: () => null,
    /* الجسر بيقول «ده المختار» لموديل تاني — وده بالظبط اللي كان بيولّع مفتاحين. */
    catState: (id) => ({ ok: true, installed: opts.installed !== false, chosen: id === ctx.__bridgeChosen }),
    catB: () => ({ catalog: () => [] }),
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  for (const fn of ['nvBrainSel', 'nvBrainCatOn', 'nvBrainSelName', 'nvBrainSetSel', 'nvBrainRevert',
    'nvCatSelName', 'nvCatCacheGet', 'nvCatCacheWarm', 'nvCatCacheMark', 'nvCatCanAsk',
    'brainSelTier', 'brainOrder', 'brainTierRow', 'brainAllRow']) {
    vm.runInContext(sliceFn(fn) + '\n;globalThis.' + fn + '=' + fn + ';', ctx);
  }
  ctx.render = () => {
    const sel = ctx.brainSelTier({ tiers: TIERS });
    const rows = TIERS.map((t) => ctx.brainTierRow(t, sel, opts.runTier || ''))
      .concat(CATS.map((r) => ctx.brainAllRow(r, false)));
    return rows;
  };
  return ctx;
}
const onCount = (rows) => rows.join('').split('class="sw on"').length - 1;
/* أي صف بالظبط اللي مفتاحه ON — من نص الصف اللي فيه الاسم. */
function onNames(rows) {
  const out = [];
  for (const h of rows) {
    if (!h.includes('class="sw on"')) { continue; }
    const m = h.match(/<div class="t">([^<]+)<\/div>/);
    if (m) { out.push(m[1].trim()); }
  }
  return out;
}

/* --- ١) اختيار كتالوج بعد مستوى: المستوى يتقفل، صف الكتالوج يولّع --- */
test('اختيار كتالوج بعد مستوى: مفتاح واحد بس — صف الكتالوج', () => {
  const c = screen({ aiBrainTier: 'cat:gemma-3-270m' });
  const rows = c.render();
  assert.equal(onCount(rows), 1, 'المفروض مفتاح واحد ON، لقينا ' + onCount(rows) + ': ' + onNames(rows).join(' | '));
  assert.match(onNames(rows)[0] || '', /^Gemma 3 270M/, 'اللي ON مش صف الكتالوج المختار');
});

/* --- ٢) مستوى بعد كتالوج: صف الكتالوج يتقفل، المستوى يولّع --- */
test('مستوى بعد كتالوج: مفتاح واحد بس — المستوى', () => {
  const c = screen({ aiBrainTier: '4b' });
  const rows = c.render();
  assert.equal(onCount(rows), 1, 'المفروض مفتاح واحد ON، لقينا ' + onCount(rows) + ': ' + onNames(rows).join(' | '));
  assert.match(onNames(rows)[0] || '', /قوي/, 'اللي ON مش مستوى «قوي»');
});

/* --- ٣) الجسر لسه بيقول «المختار» لموديل تاني: الشاشة مش بتصدّقه --- */
test('الجسر بيقول مختار تاني — المفتاح بيفضل واحد (الشاشة بتقرا التخزين)', () => {
  const c = screen({ aiBrainTier: '4b' }, { bridgeChosen: 'gemma-3-270m' });
  const rows = c.render();
  assert.equal(onCount(rows), 1, 'مفتاحين ولّعوا لأن الشاشة قرأت من الجسر: ' + onNames(rows).join(' | '));
  assert.doesNotMatch(rows.join(''), /Gemma 3 270M<\/div>[\s\S]*?class="sw on"/, 'صف الكتالوج ولّع من الجسر');
});

/* --- ٤) إعادة تحميل بعد كل اختيار: لسه واحد ON بالظبط --- */
test('بعد إعادة التحميل: واحد ON بالظبط في الحالتين', () => {
  for (const [sel, want] of [['cat:gemma-3-270m', 'Gemma 3 270M'], ['4b', 'قوي']]) {
    const store = { aiBrainTier: sel };
    const first = screen(store).render();
    const reloaded = screen(store).render(); /* نفس التخزين، سياق جديد = إعادة تحميل */
    assert.equal(onCount(first), 1, 'قبل إعادة التحميل: ' + onCount(first) + ' (' + sel + ')');
    assert.equal(onCount(reloaded), 1, 'بعد إعادة التحميل: ' + onCount(reloaded) + ' (' + sel + ')');
    assert.match(onNames(reloaded)[0] || '', new RegExp(want), 'بعد إعادة التحميل الـON اتحرك (' + sel + ')');
  }
});

/* --- ٥) فشل الحفظ: الحالة السابقة ترجع، ومفتاح واحد يفضل ON --- */
test('فشل الحفظ: الاختيار القديم يرجع ومفتاح واحد يفضل ON', () => {
  const store = { aiBrainTier: '1.7b' };
  const c = screen(store, { failWrite: true });
  const w = c.nvBrainSetSel('cat:gemma-3-270m');
  assert.equal(w.ok, false, 'الحفظ «نجح» والذاكرة بترمي');
  assert.equal(w.prev, '1.7b', 'مش عارف الاختيار اللي قبله');
  assert.equal(store.aiBrainTier, '1.7b', 'التخزين اتغيّر رغم إن الحفظ فشل');
  const rows = c.render();
  assert.equal(onCount(rows), 1, 'بعد الفشل: ' + onCount(rows) + ' ON');
  assert.match(onNames(rows)[0] || '', /متوسط/, 'الرجوع مش للمستوى القديم');
});

/* --- ٦) مسارات الفشل في الكود بترجّع الحالة (مش بتسيب ON على حاجة ماشتغلتش) --- */
test('catRun وcatDownload وbrainPick بيرجّعوا الحالة لو الاختيار مش اتحفظ', () => {
  const run = sliceFn('catRun');
  assert.match(run, /nvBrainSetSel\('cat:'\+id\)/, 'catRun مابيكتبش الاختيار من مصدر واحد');
  assert.match(run, /nvCatSelectBack\(_w\.prev\)/, 'catRun مش بيرجّع الجسر للاختيار القديم');
  assert.match(run, /nvBrainSelName\(_w\.prev\)/, 'catRun مش بيقول رجع لإيه');
  const dl = sliceFn('catDownload');
  assert.match(dl, /nvBrainSetSel\('cat:'\+id\)/, 'catDownload مابيوحّدش الاختيار');
  assert.match(dl, /nvCatSelectBack\(_dw\.prev\)/, 'catDownload مش بيرجّع الجسر');
  const pick = sliceFn('brainPick');
  assert.match(pick, /nvBrainRevert\(prev\)/, 'brainPick مابيرجّعش الاختيار لما التشغيل يفشل');
  assert.match(pick, /var cant=/, 'brainPick مابيفرّقش بين حجم مستحيل وحجم بيرفض مؤقتًا');
});

/* --- ٧) سطر «شغال دلوقتي» مش بيبان كأنه اختيار تاني --- */
test('المحرك على حجم والاختيار على غيره: السطر بيقول كده بالحرف', () => {
  const c = screen({ aiBrainTier: 'cat:gemma-3-270m' }, { runTier: '4b' });
  const html = c.render().join('');
  assert.match(html, /المحرك شغّال على ده دلوقتي، بس مش هو المختار/, 'الفرق بين الشغال والمختار مش مكتوب');
});

/* --- ٨) الجسر شايف موديل مختار ومش هو المختار: مفتاحه رمادي وسطره بيقول كده --- */
test('صف الجسر الشايفه مختار: مفتاح رمادي + سطر «مش هو المختار»', () => {
  const c = screen({ aiBrainTier: '4b' }, { bridgeChosen: 'gemma-3-270m' });
  const rows = c.render();
  const gemma = rows.find((h) => h.includes('Gemma 3 270M'));
  assert.ok(gemma, 'صف Gemma مش موجود');
  assert.ok(!/class="sw on"/.test(gemma), 'مفتاح صف الجسر ولّع أخضر');
  assert.match(gemma, /المحرك شغّال على ده دلوقتي، بس مش هو المختار/, 'السطر مابيفرّقش بين الشغال والمختار');
  assert.equal(onCount(rows), 1, 'أكتر من مفتاح ON: ' + onNames(rows).join(' | '));
});

/* --- ٩) المختار مش نازل: مفتاحه أخضر والنص بيقول «لسه مش نازل» --- */
test('المختار مش نازل: مفتاحه أخضر والنص «مختار — لسه مش نازل»', () => {
  const c = screen({ aiBrainTier: 'cat:gemma-3-270m' }, { installed: false });
  const rows = c.render();
  const gemma = rows.find((h) => h.includes('Gemma 3 270M'));
  assert.match(gemma || '', /class="sw on"/, 'المختار مفتاحه مش أخضر');
  assert.match(gemma || '', /مختار<\/b> — لسه مش نازل/, 'النص مابيقولش إنه لسه مش نازل');
  assert.equal(onCount(rows), 1, 'أكتر من مفتاح ON');
});

/* --- ١٠) حذف المختار: الاختيار يتمسح معاه (عيب سلمى) --- */
test('حذف المختار بيمسح cat:<id> من aiBrainTier (مفيش مفتاح على موديل مش موجود)', () => {
  const del = sliceFn('catDeleteNow');
  assert.match(del, /nvBrainCatOn\(id\)/, 'الحذف مابيسألش إذا ده المختار');
  assert.match(del, /nvBrainSetSel\('auto'\)/, 'الحذف مابيمسحش الاختيار');
  assert.match(del, /brainRefresh\(\);catRefresh\(\)/, 'الحذف مابيحدّثش الشاشة في نفس اللحظة');
  /* وبعد المسح: ولا مفتاح ON على الموديل المحذوف */
  const c = screen({ aiBrainTier: 'auto' });
  assert.equal(onCount(c.render()), 0, 'لسه فيه مفتاح ON بعد ما الاختيار اتمسح');
});

/* --- ١١) nvStateClean بيمسح cat: لموديل مش في الكتالوج --- */
test('nvStateClean بيمسح cat:<id> لو الموديل مش موجود في الكتالوج', () => {
  const a = page.indexOf('window.__nvClean=1;');
  const b = page.indexOf('setTimeout(function(){try{run();}catch(e){}},1500);', a);
  const open = page.lastIndexOf('(function(){', a);
  const close = page.indexOf('})();', b);
  assert.ok(open > 0 && close > b, 'حدود بلوك التنضيف مش موجودة');
  const src = page.slice(open, close + '})();'.length);
  function runWith(store, catalog) {
    const ctx = {
      console: { log() {} },
      localStorage: { getItem: (k) => (Object.prototype.hasOwnProperty.call(store, k) ? store[k] : null),
        setItem: (k, v) => { store[k] = String(v); }, removeItem: (k) => { delete store[k]; } },
      setTimeout: () => 0, window: { NovaCatalog: catalog },
    };
    ctx.window.window = ctx.window;
    vm.createContext(ctx);
    vm.runInContext(src, ctx);
    /* setTimeout في الساندبوكس مابيشغّلش حاجة — بننادي التنضيف بإيدنا. */
    ctx.window.nvStateClean();
    return store;
  }
  const gone = runWith({ aiBrainTier: 'cat:not-here' }, { catalog: () => [{ id: 'gemma-3-270m' }] });
  assert.equal(gone.aiBrainTier, undefined, 'اختيار موديل مش موجود فضل في التخزين');
  const kept = runWith({ aiBrainTier: 'cat:gemma-3-270m' }, { catalog: () => [{ id: 'gemma-3-270m' }] });
  assert.equal(kept.aiBrainTier, 'cat:gemma-3-270m', 'اختيار موديل موجود اتمسح بالغلط');
  const unknown = runWith({ aiBrainTier: 'cat:gemma-3-270m' }, undefined);
  assert.equal(unknown.aiBrainTier, 'cat:gemma-3-270m', 'مسح الاختيار من غير ما يعرف الكتالوج');
});

/* --- ١٢) عدّاد التنزيل من أرقام الجسر، وفيه «فاضل» --- */
test('عدّاد التنزيل من haveBytes/expectedBytes وفيه فاضل قد إيه', () => {
  const c = screen({ aiBrainTier: 'cat:gemma-3-270m' }, { installed: false });
  c.brainB = () => ({ statusJson: () => JSON.stringify({ state: 'DOWNLOADING', haveBytes: 52428800, expectedBytes: 209715200 }) });
  const html = c.brainAllRow(CATS[0], false);
  assert.match(html, /بينزّل/, 'العدّاد مش ظاهر');
  assert.match(html, /فاضل/, 'مفيش «فاضل» في العدّاد');
  assert.match(html, /width:\d+%/, 'مفيش شريط تقدّم بنسبة محسوبة');
});

/* --- ١٣) setTier بيرفض بصمت: catRun بيقول للمستخدم --- */
test('لو المحرك ماردّش على الموديل المختار، catRun بيقول كده', () => {
  const run = sliceFn('catRun');
  assert.match(run, /المحرك ماردّش على الموديل ده/, 'مفيش رسالة لما المحرك يرفض بصمت');
});

/* --- ١٤) القايمتين بترتسموا من قيمة واحدة محسوبة مرة واحدة (سباق ١٠:١٨) --- */
test('رسمة واحدة nvBrainPaint هي اللي بترسم القايمة من قيمة واحدة', () => {
  const paint = sliceFn('nvBrainPaint');
  assert.match(paint, /var v=String\(sel\|\|nvBrainSel\(\)\)/, 'الرسمة مابتقراش الاختيار مرة واحدة');
  /* ٢٩ ديسمبر: صفوف المستويات اتشالت من الشاشة، والرسمة بتفضّي مكانها وترسم الستة بس. */
  assert.match(paint, /getElementById\('brainTiers'\)/, 'مكان صفوف المستويات مش بيتفضّى');
  assert.match(paint, /brainAllRender\(v\)/, 'الكتالوج مش بترسم من نفس القيمة');
  const ref = sliceFn('brainRefresh');
  assert.match(ref, /nvBrainPaint\(_sel\)/, 'brainRefresh مابيرسمش بالرسمة الواحدة');
  assert.doesNotMatch(ref, /brainAllRender\(/, 'brainRefresh لسه بيرسم الكتالوج لوحده');
  assert.doesNotMatch(ref, /box\.innerHTML/, 'brainRefresh لسه بيرسم صفوف المستويات لوحده');
  const cat = sliceFn('catRefresh');
  assert.match(cat, /nvBrainPaint\(\)/, 'catRefresh مابيرسمش بالرسمة الواحدة');
  assert.doesNotMatch(cat, /brainAllRender\(/, 'catRefresh لسه بيرسم الكتالوج لوحده');
  const all = sliceFn('brainAllRender');
  assert.match(all, /function brainAllRender\(sel\)/, 'brainAllRender مابياخدش الاختيار');
  assert.match(all, /brainAllRow\(r,_weak\(r\),_sel\)/, 'صفوف الكتالوج مش بترسم من نفس القيمة');
  const row = sliceFn('brainAllRow');
  assert.match(row, /function brainAllRow\(r,isWeakest,sel\)/, 'brainAllRow مابياخدش الاختيار');
});

/* --- ١٤ب) الرسم فوري بعد الكتابة، مش بعد ٦٠٠ مللي --- */
test('بعد الدوسة: قلب فوري للمفتاحين، والرسم الكامل بعده', () => {
  /* ٢٧ ديسمبر ١١:٠١ — «حلو بس تقيل في التغيير»: اللمسة لازم تبان قبل أي إعادة رسم. */
  const run = sliceFn('catRun');
  assert.match(run, /nvBrainTapPaint\('cat:'\+id\)/, 'catRun مابيقلبش المفتاح في نفس اللمسة');
  const dl = sliceFn('catDownload');
  assert.match(dl, /nvBrainTapPaint\('cat:'\+id\)/, 'catDownload مابيقلبش المفتاح في نفس اللمسة');
  const pick = sliceFn('brainPick');
  assert.match(pick, /nvBrainTapPaint\(t\)/, 'brainPick مابيقلبش المفتاح في نفس اللمسة');
  const mark = sliceFn('nvBrainMark');
  assert.match(mark, /classList\.toggle\('on',on\)/, 'القلب الفوري مش بيستخدم classList');
  assert.doesNotMatch(mark, /innerHTML/, 'القلب الفوري بيعيد بناء القايمة');
  const tap = sliceFn('nvBrainTapPaint');
  assert.match(tap, /requestAnimationFrame/, 'الرسم الكامل مش مؤجّل لإطار');
  assert.match(tap, /nvBrainMark\(sel\)/, 'اللمسة مابتدأش بالقلب الفوري');
});

/* --- ١٨) زرار تنزيل للمختار اللي لسه مش نازل: على الصف وفي سطر الحالة --- */
test('المختار اللي مش نازل عنده زرار «نزّل» على صفه', () => {
  const c = screen({ aiBrainTier: 'cat:gemma-3-270m' }, { installed: false });
  const row = c.brainAllRow(CATS[0], false, 'cat:gemma-3-270m');
  assert.match(row, /catDownload\('gemma-3-270m'\)/, 'مفيش زرار تنزيل على صف المختار');
  assert.match(row, /نزّل/, 'الزرار مش مكتوب عليه نزّل');
  assert.match(row, /event\.stopPropagation\(\)/, 'الزرار هيدوس الصف كمان');
  const off = c.brainAllRow(CATS[1], false, 'cat:gemma-3-270m');
  assert.doesNotMatch(off, /catDownload\(/, 'زرار تنزيل ظهر على صف مش مختار');
});

test('سطر الحالة فيه زرار «نزّل الموديل» للمختار غير المنزّل', () => {
  const ref = sliceFn('brainRefresh');
  assert.match(ref, /_b\.textContent='نزّل الموديل'/, 'سطر الحالة مافيهوش زرار تنزيل');
  assert.match(ref, /catDownload\(_cid\)/, 'زرار سطر الحالة مش بينزّل موديل الكتالوج');
  assert.match(ref, /brainDl\(\)/, 'زرار سطر الحالة مش بينزّل حجم');
  assert.doesNotMatch(ref, /نزّل الحجم/, 'الزرار لسه بيقول نزّل الحجم');
});

/* --- ١٥) التنزيل بيحدّث القايمتين (مش الكتالوج بس) --- */
test('catDownload بيحدّث صفوف المستويات كمان بعد الاختيار', () => {
  const dl = sliceFn('catDownload');
  assert.match(dl, /brainRefresh\(\);catRefresh\(\)/, 'التنزيل بيرسم الكتالوج بس — المستويات بتفضل قديمة');
});

/* --- ١٦) نفس القيمة على القايمتين = مفتاح واحد، حتى لو التخزين اتغيّر في النص --- */
test('لو التخزين اتغيّر بين الرسمتين، القيمة المحسوبة هي اللي تحكم — مفتاح واحد', () => {
  const c = screen({ aiBrainTier: 'cat:gemma-3-270m' });
  /* صفوف المستويات اترسمت بـ'0.6b'، والتخزين بقى cat:gemma — الكتالوج لازم يرسم بـ'0.6b' كمان. */
  const tiers = TIERS.map((t) => c.brainTierRow(t, '0.6b', '0.6b'));
  const cats = CATS.map((r) => c.brainAllRow(r, false, '0.6b'));
  const rows = tiers.concat(cats);
  assert.equal(onCount(rows), 1, 'مفتاحين ON بسبب قراءتين مختلفتين: ' + onNames(rows).join(' | '));
  assert.match(onNames(rows)[0] || '', /خفيف/, 'اللي ON مش المستوى المحسوب');
});
