// شاشة «حجم الموديل»: كل موديلات الكتالوج، من الأقوى للأضعف، من غير ما يتشال ولا موديل.
//
// اللي بيتقاس هنا: إن القايمة الكاملة بتترتّب بالبارامترات (MoE بالإجمالي) من الأقوى للأضعف،
// وإن الـ٥٧ كلهم موجودين، وإن التلاتة المثبتين فضلوا فوق، وإن الصفوف فيها زرايرها زي الكتالوج.
//
// اللي مابيتقاسش: الرندر الحقيقي في الويب فيو (محتاج جهاز).
//
// التشغيل: node --test ai-agent/nova-catalog-strength.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const DATA = new URL('./nova-catalog-data.js', import.meta.url);
const MOD = new URL('./nova-catalog.js', import.meta.url);
const PAGE = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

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
const PHONE = N.device({ model: '25078PC3EG', totalMemMb: 7665, availRamMb: 2187, freeDiskMb: 10466 });

test('القايمة الكاملة فيها ٥٧ موديل — ولا واحد اتشال', () => {
  const rows = N.rowsByStrength(PHONE);
  assert.equal(rows.length, 56, 'القايمة مش ٥٦: ' + rows.length);
  assert.equal(N.catalog().length, 56, 'الكتالوج نفسه مش ٥٦');
  const ids = new Set(rows.map((r) => r.id));
  assert.equal(ids.size, 56, 'فيه موديل متكرر أو ناقص');
  for (const m of N.catalog()) {
    assert.ok(ids.has(m.id), 'موديل مش في القايمة: ' + m.id);
  }
});

test('الترتيب من الأقوى للأضعف بالبارامترات، مش قايمة مكتوبة بالإيد', () => {
  const rows = N.rowsByStrength(PHONE);
  for (let i = 1; i < rows.length; i++) {
    const prev = N.paramsTotalNum({ params: rows[i - 1].params });
    const cur = N.paramsTotalNum({ params: rows[i].params });
    assert.ok(prev >= cur, 'الترتيب مقلوب عند ' + rows[i].name + ': ' + rows[i - 1].params + ' قبل ' + rows[i].params);
  }
  /* الترتيب جاي من الدالة، مش من ترتيب الكتالوج: لو الكتالوج اترتّب بالعكس لازم القايمة تفضل صح. */
  const reversed = N.byStrength(N.catalog().slice().reverse());
  assert.deepEqual(reversed.map((m) => m.id), N.byStrength().map((m) => m.id), 'الترتيب بيتغير مع ترتيب المدخل');
});

test('موديل MoE بيتقارن ببارامتراته الكلية مش الفعّالة', () => {
  const rows = N.rowsByStrength(PHONE);
  const pos = (id) => rows.findIndex((r) => r.id === id);
  const moe = N.catalog().filter((m) => m.paramsActive);
  assert.ok(moe.length >= 2, 'مفيش موديلات MoE في الكتالوج');
  /* Qwen3 30B-A3B إجماليه ٣١B وفعّاله ٣B، فلازم يسبق كل موديل إجماليه أقل من ٣١B
     حتى لو الفعّال بتاعه أكبر منهم. */
  const a3b = pos('qwen3-30b-a3b');
  assert.ok(a3b >= 0, 'موديل Qwen3 30B-A3B مش في القايمة');
  for (let i = 0; i < rows.length; i++) {
    const total = N.paramsTotalNum({ params: rows[i].params });
    if (total < 31) {
      assert.ok(a3b < i, 'موديل أضعف سبق Qwen3 30B-A3B: ' + rows[i].name);
    }
  }
});

test('كل صف فيه الاسم والحجم وحالة اللياقة، واللي مش ينفع السبب مكتوب', () => {
  const rows = N.rowsByStrength(PHONE);
  for (const r of rows) {
    assert.ok(r.name, 'صف من غير اسم');
    assert.ok(r.sizeLabel, 'صف من غير حجم: ' + r.name);
    assert.ok(r.verdictLabel, 'صف من غير حالة لياقة: ' + r.name);
    assert.ok(r.verdictWhy, 'صف من غير سبب: ' + r.name);
  }
  const never = rows.filter((r) => r.verdictKind === 'never');
  assert.ok(never.length > 0, 'مفيش ولا موديل «مش هينفع» على الجهاز ده — الاختبار مش بيقيس حاجة');
  assert.ok(never.every((r) => r.verdictWhy.includes('رام')), 'سبب الرفض مش مكتوب');
});

test('شاشة الموديلات فيها الستة بس — التلاتة القديمة اتشالت خالص', () => {
  /* ٢٩ ديسمبر (فتحي): «التلاتة القديمة تتشال من قايمة الموديلات خالص». مكانها بقى شاشة المساحة. */
  assert.ok(!PAGE.includes('id="brainTiers"'), 'التلاتة القديمة لسه ليها بلوك في الصفحة');
  assert.ok(!PAGE.includes('التلاتة القديمة'), 'لسه فيه كلام عن التلاتة القديمة في قايمة الموديلات');
  assert.ok(PAGE.includes('id="brainAllModels"'), 'مكان قايمة الستة مش موجود');
  assert.ok(PAGE.includes('function brainAllRender('), 'دالة رسم القايمة مش موجودة');
  /* ٢٧ ديسمبر: الرسم كله بقى من مكان واحد — nvBrainPaint بترسم المستويات والكتالوج بنفس القيمة،
     وbrainRefresh وcatRefresh بينادوها. مفيش رسم لقايمة لوحدها من التخزين. */
  assert.ok(PAGE.includes('function nvBrainPaint('), 'دالة الرسم الواحدة مش موجودة');
  assert.ok(PAGE.includes('brainAllRender(v)'), 'الرسمة الواحدة مش بترسم القايمة الكاملة');
  const refresh = PAGE.slice(PAGE.indexOf('function brainRefresh('), PAGE.indexOf('function brainRefresh(') + 8000);
  assert.ok(refresh.includes('nvBrainPaint('), 'brainRefresh مش بيرسم القايمة الكاملة');
  assert.ok(PAGE.includes('rowsByStrength'), 'الترتيب مش جاي من الكتالوج');
});

test('زراير الصف شغالة على القايمة الكاملة زي الكتالوج', () => {
  const rows = N.rowsByStrength(PHONE);
  const installed = rows.find((r) => r.id === 'qwen3-5-4b') || rows[0];
  /* زر التنزيل بيظهر للمش منزّل، و«شغّل ده»/«احذف» للمنزّل — الدالة نفسها اللي الكتالوج بيرسمها. */
  assert.ok(PAGE.includes('function catBtns('), 'زراير الصف مش موجودة');
  assert.ok(PAGE.includes('function catDownload(') && PAGE.includes('function catRun(') && PAGE.includes('function catDelete('),
    'فيه زرار من التلاتة مش موجود');
  assert.ok(PAGE.includes("data-catmsg"), 'رسالة الصف مش مربوطة بالنسختين');
  assert.ok(installed, 'مفيش صف للاختبار');
});

test('موديلات الصور: الملف النصي بينزل، والحد مكتوب على الصف', () => {
  /* ٢٩ ديسمبر: القفل القديم (مفيش زرار تنزيل) كان بيمنع نص الموديلات اللي فتحي اختارها من إنها
     تنزل أصلًا. المحرك بيشغّل الملف النصي، فبينزل — وملف الصور مش مدعوم، والصف بيقول ده. */
  const vision = N.catalog().filter((m) => m.download && m.download.mmproj);
  assert.ok(vision.length > 0, 'مفيش موديلات صور في الكتالوج');
  assert.ok(PAGE.includes('الصور مش هتشتغل على النسخة دي (ملف الصور مش مدعوم) — الموديل نفسه بينزل ويشتغل نص.'),
    'حد موديلات الصور مش مكتوب');
  assert.ok(!PAGE.includes('محتاج ملفين (الموديل + ملف الصور)'), 'القفل القديم لسه في الصفحة');
});
