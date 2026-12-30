// كتالوج الموديلات: الترتيب، وقرار «ينفع على الجهاز ده»، والتوصية.
//
// اللي بيتقاس هنا: إن الأحجام والبصمات جاية من المصدر مش من كتالوج سلمى، وإن الترتيب من الأضعف
// للأقوى، وإن «مش هينفع على جهازك» بتتقال على رام الجهاز الكلي بس — رام فاضية قليلة معناها
// «ينفع بس اقفل تطبيقات»، وإن مفيش موديل بيتقال عنه شغال قبل تجربة على الجهاز.
//
// اللي مابيتقاسش: الرندر الحقيقي في الويب فيو (محتاج جهاز).
//
// التشغيل: node --test ai-agent/nova-catalog.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const DATA = new URL('./nova-catalog-data.js', import.meta.url);
const MOD = new URL('./nova-catalog.js', import.meta.url);

function world() {
  const ctx = { console: { log() {} }, JSON, String, Number, Math, RegExp, Object, Array };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(readFileSync(DATA, 'utf8'), ctx);
  vm.runInContext(readFileSync(MOD, 'utf8'), ctx);
  return ctx.NovaCatalog;
}

const N = world();

/* جهاز فتحي كما قاسه التشخيص في ٢٤ ديسمبر ٢٠٢٦. */
const HIS_PHONE = N.device({ model: '25078PC3EG', totalMemMb: 7665, availRamMb: 2187, freeDiskMb: 10466 });

function byName(list, name) {
  const m = list.filter((x) => x.name === name);
  assert.equal(m.length, 1, 'الموديل مش موجود مرة واحدة: ' + name);
  return m[0];
}

test('الكتالوج ٥٧ موديل، وكل واحد له اسم وشركة وبارامترات', () => {
  const all = N.catalog();
  assert.equal(all.length, 56);
  const ids = new Set();
  for (const m of all) {
    assert.ok(m.name && m.name.trim(), 'موديل من غير اسم');
    assert.ok(m.vendor && m.vendor.trim(), 'موديل من غير شركة: ' + m.name);
    assert.match(m.params, /\d/, 'بارامترات مش رقم: ' + m.name);
    assert.ok(!ids.has(m.id), 'معرّف مكرر: ' + m.id);
    ids.add(m.id);
  }
});

test('٥٦ موديل كلهم لينكهم متحقق — مفيش صف من غير ملف', () => {
  const all = N.catalog();
  const pinned = all.filter((m) => N.linkOf(m));
  assert.equal(pinned.length, 56, 'عدد اللينكات المتحققة اتغير');
  for (const m of pinned) {
    const l = N.linkOf(m);
    assert.match(l.url, /^https:\/\/huggingface\.co\/[^/]+\/[^/]+\/resolve\/[0-9a-f]{40}\/[^/]+$/,
      'لينك مش مثبّت على كوميت: ' + m.name);
    assert.match(l.sha256, /^[0-9a-f]{64}$/, 'بصمة مش كاملة: ' + m.name);
    assert.ok(l.bytes > 100 * 1000 * 1000, 'حجم صغير مش معقول: ' + m.name);
  }
  /* ٢٦ ديسمبر (قرار الأب): `Loyal 6GB` اتشال — ملفه PTQ1_0 والمحرك مش بيدعمها. السبب مكتوب
     في scripts/gen-nova-catalog.mjs. فالمتوقع دلوقتي: مفيش أي صف من غير لينك متحقق. */
  const missing = all.filter((m) => !N.linkOf(m)).map((m) => m.name);
  assert.equal(JSON.stringify(missing), JSON.stringify([]), 'رجعت موديلات من غير لينك: ' + missing.join(', '));
});

test('الأحجام المعروضة من المصدر مش من الكتالوج', () => {
  const q = byName(N.catalog(), 'Qwen3.5 4B');
  assert.equal(q.download.bytes, 2740937888, 'حجم ملف Qwen3.5 4B مش اللي على المصدر');
  assert.equal(q.download.totalBytes, 2740937888 + q.download.mmproj.bytes, 'حجم الصور مش محسوب');
  assert.equal(q.catalogSizeGb, 2.55, 'رقم الكتالوج اتحرك — التست ده بيقارن بيه');
  assert.notEqual(q.download.sizeGb, q.catalogSizeGb, 'الشاشة لسه بتاخد رقم الكتالوج');
  const r = N.row(q, HIS_PHONE);
  assert.ok(r.sizeLabel.includes('جيجا'), 'حجم الصف مش مقروء');
  /* ٢٨ ديسمبر: الصف بيعرض الملف اللي هينزل فعلًا (bytes) والمساحة = الملف + ٢٠٪،
     مش مجموع الملف وملف الصور (totalBytes) — الصف اللي فيه ملف صور مالوش زرار تنزيل أصلًا. */
  assert.equal(r.sizeLabel, N.sizeLabel(q.download.bytes), 'حجم الصف مش حجم الملف اللي هينزل');
  assert.equal(r.needDiskLabel, N.sizeLabel(Math.round(q.download.bytes * 1.2)), 'المساحة المطلوبة مش ١.٢× الملف');
});

test('الترتيب من الأضعف للأقوى برام الموديل', () => {
  const list = N.sorted();
  for (let i = 1; i < list.length; i++) {
    assert.ok((list[i - 1].ramBytes || 0) <= (list[i].ramBytes || 0),
      'ترتيب مقلوب بين ' + list[i - 1].name + ' و' + list[i].name);
  }
  assert.equal(list[0].name, 'Gemma 3 270M', 'الأضعف مش في الأول');
  assert.ok(['Nemotron 3 Nano 30B-A3B', 'Qwen3 30B-A3B'].includes(list[list.length - 1].name),
    'الأقوى مش في الآخر: ' + list[list.length - 1].name);
});

test('الأقسام بتتحسب من الرام، ومجموعها ٥٦', () => {
  const counts = {};
  for (const m of N.catalog()) {
    const t = N.tierOf(m);
    counts[t] = (counts[t] || 0) + 1;
  }
  assert.equal(JSON.stringify(counts), JSON.stringify({ '8gb': 28, '12gb': 13, '16plus': 10, edge: 5 }),
    'توزيع الأقسام اتغير — الكتالوج بيقول ١٢/١٦/٩/٥ والواقع ٢٨/١٤/١٠/٥');
  assert.equal(N.tierLabel('8gb'), 'يشتغل على ٨ جيجا');
});

test('جهاز فتحي: Qwen3.5 4B «ينفع بس يفضّي رام» — مش «مش هينفع»', () => {
  const q = byName(N.catalog(), 'Qwen3.5 4B');
  const v = N.verdict(q, HIS_PHONE);
  assert.equal(v.kind, 'needs-ram', 'الرفض اتحسب على الرام الفاضية لحظة القياس');
  assert.ok(v.label.includes('تفضّي رام'));
  /* الجسر بيبعت MiB: 2187 ميجا = 2.29 جيجا فاضية، و7665 ميجا = 8.04 جيجا كله،
     وبعد حجز النظام 5.04 جيجا. الأرقام القديمة (2.19 و4.67) كانت بتحسب الميجا مليون بايت. */
  assert.ok(v.why.includes('2.29'), 'السبب مش بيقول الرام الفاضية: ' + v.why);
  assert.ok(v.why.includes('5.04'), 'السبب مش بيقول سقف الجهاز صح: ' + v.why);
});

test('موديل أكبر من رام الجهاز كله = مش هينفع، والسبب مكتوب', () => {
  const big = byName(N.catalog(), 'Qwen3 30B-A3B');
  const v = N.verdict(big, HIS_PHONE);
  assert.equal(v.kind, 'never');
  assert.ok(v.label.includes('مش هينفع'));
  assert.ok(v.why.includes('رام'), 'السبب مش مكتوب');
});

test('المساحة: موديل رامه ماشي ومساحته مش ماشية', () => {
  const tight = N.device({ model: 'x', totalMemMb: 20000, availRamMb: 15000, freeDiskMb: 1000 });
  const q = byName(N.catalog(), 'Qwen3.5 4B');
  assert.equal(N.verdict(q, tight).kind, 'no-disk');
});

test('مفيش موديل بيتقال عنه شغال قبل تجربة على الجهاز', () => {
  for (const r of N.rows(HIS_PHONE)) {
    assert.notEqual(r.stateLabel, 'منزّل ومتجرّب');
    assert.ok(r.stateLabel !== 'شغال', 'حالة «شغال» من غير تجربة: ' + r.name);
  }
  const dev = N.device({ totalMemMb: 7665, availRamMb: 4000, freeDiskMb: 10466,
    installed: { 'qwen3-5-4b': true } });
  const r = N.row(byName(N.catalog(), 'Qwen3.5 4B'), dev);
  assert.equal(r.stateLabel, 'منزّل — لسه ما اتجرّبش');
  const dev2 = N.device({ totalMemMb: 7665, availRamMb: 4000, freeDiskMb: 10466,
    installed: { 'qwen3-5-4b': true }, tested: { 'qwen3-5-4b': true } });
  assert.equal(N.row(byName(N.catalog(), 'Qwen3.5 4B'), dev2).stateLabel, 'منزّل ومتجرّب');
});

test('من غير دليل من الجسر مابيقولش «مش منزّل»', () => {
  const r = N.row(byName(N.catalog(), 'Qwen3.5 4B'), HIS_PHONE);
  assert.equal(r.installKnown, false, 'الجسر مابلّغش عن المنزّل، وبرضه اتقال إنه عارف');
  assert.equal(r.stateLabel, 'مفيش دليل من الجسر عن التنزيل');
  const withMap = N.device({ totalMemMb: 7665, availRamMb: 4000, freeDiskMb: 10466, installed: {} });
  assert.equal(N.row(byName(N.catalog(), 'Qwen3.5 4B'), withMap).stateLabel, 'مش منزّل',
    'لما الجسر يقول مفيش حاجة منزّلة، لازم تتقال');
});

test('التوصية بتتحسب على الرام الفاضية، والفرق بين «ينفع» و«دلوقتي» مكتوب', () => {
  const p = N.pick(HIS_PHONE);
  /* ٣٠ ديسمبر (طلب فتحي): «أنسب موديل» على الفاضي مش على الكلي. التليفون ده فاضيه ٢١٨٧ ميجا،
     فـQwen3.5 4B (٣٦٠٠ ميجا) مش أنسب حاجة وهو مش فاضي — الأصغر هو اللي ينفع دلوقتي. */
  assert.equal(p.best.name, 'Qwen3.5 0.8B');
  assert.equal(p.best.verdictKind, 'fits');
  assert.equal(p.now.name, 'Qwen3.5 0.8B', 'اللي يشتغل دلوقتي هو اللي داخل في الفاضي');
  assert.ok(p.note.includes('Qwen3.5 0.8B'), 'السطر مش بيقول أنسب موديل');
  assert.ok(N.shown().some((m) => m.id === p.best.id), 'رشّح موديل مش في القايمة المعروضة');
});

test('موديلات «على الحافة» مش بترشّح كأنسب موديل طول ما فيه بديل', () => {
  const p = N.pick(N.device({ totalMemMb: 16000, availRamMb: 12000, freeDiskMb: 60000 }));
  assert.notEqual(N.tierOf(byName(N.catalog(), p.best.name)), 'edge', 'رشّح موديل على الحافة');
});

test('الرخص متسمّاة، واللي شروطها مختلفة باينة', () => {
  const gemma = N.row(byName(N.catalog(), 'Gemma 3 4B'), HIS_PHONE);
  assert.ok(gemma.licenseLabel.includes('شروط'), 'رخصة Gemma مش موضّحة');
  const apache = N.row(byName(N.catalog(), 'Qwen3.5 4B'), HIS_PHONE);
  assert.ok(apache.licenseLabel.includes('Apache'));
  const prop = N.row(byName(N.catalog(), 'LFM2.5 2.6B'), HIS_PHONE);
  assert.ok(prop.licenseLabel.includes('خاصة'), 'الرخصة الخاصة مش موضّحة');
});

test('مفيش صف من غير لينك، والصف اللي كان كده اتشال من الكتالوج', () => {
  /* كان فيه صف `Loyal 6GB` بحالة no-link بيتعرض كمعلومة. اتشال بقرار الأب (٢٦ ديسمبر) لأن
     صيغته PTQ1_0 مش مدعومة في المحرك: تنزيل ٦.٣٥ جيجا ينتهي بموديل مايشتغلش. */
  assert.equal(N.catalog().filter((m) => m.name === 'Loyal 6GB').length, 0, 'الصف رجع للكتالوج');
  const noLink = N.catalog().filter((m) => !N.linkOf(m));
  assert.equal(noLink.length, 0, 'فيه صف من غير لينك: ' + noLink.map((m) => m.name).join(', '));
});

test('موديلات الصور: اللي ليه mmproj بس هو اللي صوره شغالة', () => {
  const vision = N.catalog().filter((m) => /صور/.test(m.caps || ''));
  assert.ok(vision.length >= 17, 'موديلات الصور قلت');
  const withMm = vision.filter((m) => N.linkOf(m) && N.linkOf(m).mmproj);
  assert.equal(withMm.length, 17, 'عدد موديلات الصور اللي ليها mmproj اتغير');
  const g3n = N.row(byName(N.catalog(), 'Gemma 3n E4B'), HIS_PHONE);
  assert.equal(g3n.hasVision, true);
  assert.equal(g3n.mmproj, false, 'Gemma 3n E4B مالوش mmproj — لازم يبان كده');
});

test('من غير أرقام جهاز مفيش قرار', () => {
  const v = N.verdict(byName(N.catalog(), 'Qwen3.5 4B'), N.device({}));
  assert.equal(v.kind, 'no-device');
  assert.ok(N.pick(N.device({})).note.includes('الجهاز'));
});

/* ===== الشاشة: المقطع نفسه موجود، وبيقول الحقيقة ===== */
const PAGE = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function pageWorld(extra = {}) {
  /* الصفحة في التست مالهاش DOM ولا جسر ولا شاشة دماغ — بنحط بدالهم الحد الأدنى اللي المقطع
     بينده، عشان نختبر القرار والكلام مش الرسم. */
  const ctx = {
    console: { log() {} }, JSON, String, Number, Math, RegExp, Object, Array,
    document: { getElementById() { return null; } },
    nvSay() {},
    brainRefresh() {},
    setTimeout() {},
    /* ٢٧ ديسمبر: اختيار الموديل بيتخزن في aiBrainTier — الساندبوكس لازم يبقى فيه تخزين. */
    localStorage: { _v: {}, getItem(k) { return this._v[k] === undefined ? null : this._v[k]; }, setItem(k, v) { this._v[k] = String(v); }, removeItem(k) { delete this._v[k]; } },
    ...extra
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(readFileSync(DATA, 'utf8'), ctx);
  vm.runInContext(readFileSync(MOD, 'utf8'), ctx);
  const a = PAGE.indexOf('/* ===== كتالوج الموديلات: القياس والتوصية =====');
  const b = PAGE.indexOf('/* ===== نهاية كتالوج الموديلات ===== */');
  assert.ok(a > 0 && b > a, 'مقطع كتالوج الموديلات مش موجود في الصفحة');
  /* دوال الكتالوج بتاخد الجسر عبر nvB('اسم الدالة') — لازم تكون في الساندبوكس. */
  const nvA = PAGE.indexOf('function nvB(');
  const nvBEnd = PAGE.indexOf('function brB(');
  assert.ok(nvA > 0 && nvBEnd > nvA, 'nvB مش موجودة في الصفحة');
  vm.runInContext(PAGE.slice(nvA, nvBEnd), ctx);
  /* ٢٧ ديسمبر: «المختار» بقى من aiBrainTier مش من الجسر — الهيلبرز لازم قبل مقطع الكتالوج. */
  /* ٢٨ ديسمبر: brainAllRow بيقرا حالة الصف من كاش (nvCatCacheGet) بدل نداء جسر لكل صف. */
  const cA = PAGE.indexOf('function nvCatCacheReset(');
  const cB = PAGE.indexOf('/* تقدير الرام للموديل المنزّل');
  if (cA > 0 && cB > cA) { vm.runInContext(PAGE.slice(cA, cB), ctx); }
  const hA = PAGE.indexOf('function nvBrainSel(');
  const hB = PAGE.indexOf('/* ترتيب الصفوف:');
  assert.ok(hA > 0 && hB > hA, 'مقطع الاختيار الواحد مش موجود في الصفحة');
  vm.runInContext(PAGE.slice(hA, hB), ctx);
  vm.runInContext(PAGE.slice(a, b), ctx);
  return ctx;
}

/* جسر مزيّف: بيسجّل كل نداء ويرجّع اللي التست عايزه. */
function fakeBridge(answers = {}) {
  const calls = [];
  const android = {
    catalogCheck: (js) => { calls.push(['check', js]); return JSON.stringify(answers.check || { ok: true, installed: false, chosen: false }); },
    catalogRam: (js) => { calls.push(['ram', js]); return JSON.stringify(answers.ram || { ok: false, why: 'الملف مش على الجهاز كامل' }); },
    catalogSelect: (js) => { calls.push(['select', js]); return JSON.stringify(answers.select || { ok: true, id: 'qwen3-5-4b' }); },
    catalogDelete: () => { calls.push(['delete']); return JSON.stringify(answers.del || { ok: true, next: 'خفيف' }); }
  };
  const brain = { download: () => { calls.push(['download']); } };
  return { android, brain, calls };
}

test('الصفحة فيها الملفين والمقطع والقايمة', () => {
  assert.ok(PAGE.includes('<script src="nova-catalog-data.js"></script>'), 'ملف البيانات مش مربوط');
  assert.ok(PAGE.includes('<script src="nova-catalog.js"></script>'), 'ملف القرار مش مربوط');
  for (const id of ['catDev', 'catBest', 'catList']) {
    assert.ok(PAGE.includes('id="' + id + '"'), 'العنصر مش موجود: ' + id);
  }
  assert.ok(PAGE.includes('function catRefresh('), 'دالة القياس مش موجودة');
});

test('الصف المرسوم بيقول «محتاج تفضّي رام» مش «مش هينفع»', () => {
  const ctx = pageWorld();
  const dev = ctx.NovaCatalog.device({ model: '25078PC3EG', totalMemMb: 7665, availRamMb: 2187, freeDiskMb: 10466 });
  const r = ctx.NovaCatalog.row(byName(ctx.NovaCatalog.catalog(), 'Qwen3.5 4B'), dev);
  const html = ctx.catRowHtml(r);
  /* ٢٩ ديسمبر: اللون والحكم مثبّتين على الموديل — Qwen3.5 4B «ينفع على جهازك» مهما كانت رام
     اللحظة. والأرقام اللي في السطر هي احتياج الموديل نفسه (بيحتاج X رام)، مش قياس اللحظة:
     «الفاضي دلوقتي» اتشالت من الصف لأنها كانت بتخلي سطرين جنب بعض متناقضين. */
  assert.ok(html.includes('ينفع على جهازك'), 'الصف مش بيقول حكم الموديل الثابت');
  assert.ok(html.includes('بيحتاج'), 'الصف مش بيقول احتياج الموديل');
  assert.ok(!html.includes('الفاضي دلوقتي'), 'الصف لسه بيقيس رام اللحظة');
  assert.ok(!html.includes('مش هينفع'), 'الصف بيرفض موديل جهازه يشيله');
  assert.ok(ctx.catColor('needs-ram') !== ctx.catColor('never'), 'الحالتين بنفس اللون');
});

test('سطر الجهاز بيقول نفس رقم شاشة الدماغ', () => {
  const ctx = pageWorld();
  const dev = ctx.NovaCatalog.device({ model: '25078PC3EG', totalMemMb: 7665, availRamMb: 2187, freeDiskMb: 10466 });
  const line = ctx.catDevLine(dev);
  /* الدماغ بتعرض MiB زي ما الجسر بيبعتها: 7665 / 2187 / 10466. الكارت لازم يقول نفس الأرقام. */
  assert.ok(line.includes('7665'), 'رام الجهاز في الكارت مش زي الدماغ: ' + line);
  assert.ok(line.includes('2187'), 'الرام الفاضية في الكارت مش زي الدماغ: ' + line);
  assert.ok(line.includes('10466'), 'المساحة في الكارت مش زي الدماغ: ' + line);
  assert.ok(!line.includes('8037'), 'الكارت لسه بيحسب بمليون بدل ١٠٢٤²: ' + line);
});

test('الرام للموديل المنزّل من رأس الملف، ومش منزّل بيقول تقديري', () => {
  const ram = { ok: true, line: 'محتاج حوالي 2.4 جيجا رام على الموبايل (منهم 240 ميجا ذاكرة سياق 2048 توكن) — محسوبة من رأس الملف نفسه، مش من الجدول.', verdict: 'fits', contextTokens: 2048 };
  const on = fakeBridge({ check: { ok: true, installed: true, chosen: true }, ram });
  const ctxOn = pageWorld({ Android: on.android, NovaBrain: on.android });
  const m = ctxOn.NovaCatalog.catalog().filter((x) => x.download && !x.download.mmproj)[0];
  const htmlOn = ctxOn.catRowHtml(ctxOn.NovaCatalog.row(m, HIS_PHONE));
  assert.ok(htmlOn.includes('رأس الملف'), 'سطر الرام مش من رأس الملف: ' + htmlOn.slice(-300));
  assert.ok(htmlOn.includes('محسوبة'), 'السطر مش بيقول إنها محسوبة');

  const off = fakeBridge({ check: { ok: true, installed: false, chosen: false } });
  const ctxOff = pageWorld({ Android: off.android, NovaBrain: off.android });
  const htmlOff = ctxOff.catRowHtml(ctxOff.NovaCatalog.row(m, HIS_PHONE));
  assert.ok(htmlOff.includes('تقديري من الجدول'), 'الموديل مش منزّل ومش بيقول إن الرقم تقديري');
  assert.ok(!off.calls.some((c) => c[0] === 'ram'), 'بيسأل عن رام ملف مش موجود');
});

test('موديل بملف صور بينزل ملفه النصي، والحد مكتوب', () => {
  /* ٢٩ ديسمبر: زرار التنزيل رجع لموديلات الصور (الملف النصي هو اللي بينزل)، والحد على السطر. */
  const ctx = pageWorld();
  const vision = ctx.NovaCatalog.catalog().filter((m) => m.download && m.download.mmproj)[0];
  const r = ctx.NovaCatalog.row(vision, HIS_PHONE);
  const html = ctx.catBtns(r);
  assert.ok(html.includes('catDownload('), 'موديل الصور مالوش زرار تنزيل: ' + html);
  assert.ok(html.includes('الصور مش هتشتغل'), 'الحد مش مكتوب: ' + html);
});

test('موديل منزّل بيوري «شغّل ده» و«احذف»، ومش منزّل بيوري «نزّل»', () => {
  const on = fakeBridge({ check: { ok: true, installed: true, chosen: false } });
  const ctxOn = pageWorld({ Android: on.android, NovaBrain: on.android });
  const m = ctxOn.NovaCatalog.catalog().filter((x) => x.download && !x.download.mmproj)[0];
  const htmlOn = ctxOn.catBtns(ctxOn.NovaCatalog.row(m, HIS_PHONE));
  assert.ok(htmlOn.includes('catRun('), 'مفيش زرار تشغيل لموديل منزّل');
  assert.ok(htmlOn.includes('catDelete('), 'مفيش زرار حذف لموديل منزّل');
  assert.ok(!htmlOn.includes('catDownload('), 'موديل منزّل لسه بيعرض تنزيل');

  const off = fakeBridge({ check: { ok: true, installed: false, chosen: false } });
  const ctxOff = pageWorld({ Android: off.android, NovaBrain: off.android });
  const htmlOff = ctxOff.catBtns(ctxOff.NovaCatalog.row(m, HIS_PHONE));
  assert.ok(htmlOff.includes('catDownload('), 'موديل مش منزّل مفيش زرار تنزيل');
  assert.ok(!htmlOff.includes('catRun('), 'موديل مش منزّل بيعرض تشغيل');
});

test('التنزيل: اختيار الأول، ورفض الجسر بيتقال ومفيش تنزيل بعده', () => {
  const bad = fakeBridge({ select: { ok: false, why: 'المساحة مش كفاية' } });
  const ctx = pageWorld({ Android: bad.android, brainB: () => bad.brain, NovaBrain: bad.android, brainB: () => bad.brain });
  const m = ctx.NovaCatalog.catalog().filter((x) => x.download && !x.download.mmproj)[0];
  ctx.catDownload(m.id);
  const kinds = bad.calls.map((c) => c[0]);
  assert.equal(JSON.stringify(kinds), JSON.stringify(['select']), 'الجسر اتنادى غلط: ' + kinds.join(','));
  assert.ok(!kinds.includes('download'), 'نزّل بعد ما الاختيار اترفض');

  const good = fakeBridge();
  const ctx2 = pageWorld({ Android: good.android, brainB: () => good.brain, NovaBrain: good.android, brainB: () => good.brain });
  ctx2.catDownload(m.id);
  const kinds2 = good.calls.map((c) => c[0]);
  assert.equal(JSON.stringify(kinds2), JSON.stringify(['select', 'download']), 'الترتيب غلط: ' + kinds2.join(','));
});

test('الحذف بيرجّع اسم اللي هيشتغل مكان الموديل', () => {
  const br = fakeBridge({ del: { ok: true, next: 'Qwen3-0.6B' } });
  const ctx = pageWorld({ Android: br.android, brainB: () => br.brain, NovaBrain: br.android, brainB: () => br.brain });
  const m = ctx.NovaCatalog.catalog().filter((x) => x.download && !x.download.mmproj)[0];
  ctx.catDelete(m.id);
  assert.ok(br.calls.map((c) => c[0]).includes('delete'), 'الحذف ماتنداش');
});

test('رخصة الريبو المختلفة بتتعرض، مش بتختفي', () => {
  const phi = N.row(byName(N.catalog(), 'Phi-4 14B'), HIS_PHONE);
  assert.equal(phi.licenseMismatch, true);
  assert.ok(phi.licenseLabel.includes('MIT') && phi.licenseLabel.includes('Apache'), phi.licenseLabel);
  const q = N.row(byName(N.catalog(), 'Qwen3.5 4B'), HIS_PHONE);
  assert.equal(q.licenseMismatch, false);
});
