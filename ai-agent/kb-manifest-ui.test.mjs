import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const bridge = readFileSync(
  new URL('../app/src/main/java/com/builder/htmlapp/knowledge/KnowledgeBridge.kt', import.meta.url),
  'utf8',
);

/* بوابة الجودة/الأب (٢٥ ديسمبر): زرار «نزّل المكتبة الكبيرة» كان بيقول «مفيش مانيفست متسجل»
   ومفيش أي واجهة تحدد المصدر. الاختبارات دي بتتأكد إن الصفحة بتختار الملف وتتحقق منه فعلاً. */

test('the settings row can pick a manifest file and save a link', () => {
  assert.ok(page.includes('id="kbBigPick"'), 'مفيش زرار اختيار ملف');
  assert.ok(page.includes('اختار ملف المانيفست'), 'الزرار مش مكتوب');
  assert.ok(page.includes('id="kbBigFile"'), 'مفيش منتقي ملفات');
  assert.ok(page.includes('accept=".json,application/json"'), 'المنتقي مش محدد للنوع');
  assert.ok(page.includes('id="kbBigUrl"'), 'مفيش خانة لينك');
  assert.ok(page.includes('kbBigSaveLink()'), 'مفيش حفظ للينك');
});

test('the picked file is validated by the bridge, not by the page', () => {
  assert.ok(page.includes('NovaKnowledge.setPartsManifest(text)'), 'الصفحة مابتبعتش المانيفست للجسر');
  const body = bridge.slice(bridge.indexOf('fun setPartsManifest('), bridge.indexOf('fun setPartsSource('));
  assert.ok(body.includes('PartsManifest.describe('), 'الجسر مش بيستخدم نفس القارئ');
  assert.ok(body.includes('partsMeta.writeText(text)'), 'المانيفست مش بيتحفظ');
});

test('the download reads the saved manifest, then the shipped one, before any network', () => {
  /* ٢٥ ديسمبر: المشحون مع التطبيق بقى قبل الشبكة. الترتيب: ملف المستخدم ← المشحون ← الشبكة.
     من غير كده تطبيق نظيف كان بيروح على مصدر فاضي ويفشل بلا سبب مفهوم. */
  const run = bridge.slice(bridge.indexOf('private fun runParts()'), bridge.indexOf('private fun onWifi()'));
  const local = run.indexOf('if (partsMeta.isFile)');
  const shipped = run.indexOf('shippedManifest()');
  const net = run.indexOf('URL(src)');
  assert.ok(local > 0, 'مفيش قراءة للمانيفست المحفوظ');
  assert.ok(shipped > local, 'المشحون مش بعد المحفوظ');
  assert.ok(net > shipped, 'الشبكة بتيجي قبل المشحون');
  assert.ok(run.includes('مفيش مانيفست متسجل'), 'مفيش رسالة واضحة لما مفيش مانيفست ولا مصدر');
});

test('no code path pretends to try a domain that does not exist', () => {
  /* الذكر في تعليق مش مشكلة؛ الرابط الحيّ هو المشكلة. */
  assert.ok(!/https:\/\/example\.invalid/.test(bridge), 'لسه فيه رابط على دومين وهمي في الجسر');
});

test('the status line shows parts, sizes and the file date', () => {
  assert.ok(page.includes('المانيفست اتحفظ: '), 'مفيش سطر حالة بعد الحفظ');
  assert.ok(page.includes("' جزء · '"), 'عدد الأجزاء مش معروض');
  assert.ok(page.includes('ميجا مضغوط'), 'الحجم مش معروض');
  assert.ok(page.includes('تاريخ الملف'), 'تاريخ الملف مش معروض');
});

test('a refused manifest says why', () => {
  assert.ok(page.includes('الملف مرفوض: '), 'مفيش رسالة رفض');
  assert.ok(page.includes('v.why'), 'السبب مش بيتعرض');
});

test('a manifest for another library asks before replacing', () => {
  assert.ok(page.includes('مانيفست لمكتبة تانية'), 'مفيش سؤال للمكتبة التانية');
  assert.ok(page.includes('NovaKnowledge.setPartsManifestForced(text)'), 'مفيش مسار بعد التأكيد');
  assert.ok(page.includes('confirmCard('), 'مفيش كارت تأكيد');
  const body = bridge.slice(bridge.indexOf('private fun acceptManifest('), bridge.indexOf('private fun runParts()'));
  assert.ok(body.includes('put("other", true)'), 'الجسر مش بيرجّع علامة مكتبة تانية');
  assert.ok(body.includes('put("older", true)'), 'الجسر مش بيرفض النسخة الأقدم');
  /* القرار نفسه في KnowledgeParts.accept، والتأكيد بيوصلها كـforce. */
  assert.ok(body.includes('KnowledgeParts.accept('), 'الجسر مش بيستخدم القرار النقي');
  assert.ok(body.includes('force'), 'التأكيد مش بيوصل للقرار');
  const parts = readFileSync(
    new URL('../app/src/main/java/com/builder/htmlapp/knowledge/KnowledgeParts.kt', import.meta.url),
    'utf8',
  );
  assert.ok(parts.includes('fun accept(') && parts.includes('PartsManifest,'), 'مفيش قرار نقي');
  assert.ok(parts.includes('if (force) return Accept.Ok'), 'التأكيد مش بيتعامل معاه');
  assert.ok(parts.includes('Accept.Same'), 'حالة نفس الأرشيف مش موجودة');
});

test('the unpacked database is checked before it replaces the working one', () => {
  const run = bridge.slice(bridge.indexOf('private fun runParts()'), bridge.indexOf('private fun onWifi()'));
  assert.ok(run.includes('verifyDb = {'), 'مفيش فحص للقاعدة المفكوكة');
  assert.ok(run.includes('KnowledgeParts.unpackedVerdict('), 'مفيش قرار موحّد للفحص');
  assert.ok(run.includes('verifySchema(f)'), 'مفيش فحص مخطط');
  const dl = readFileSync(
    new URL('../app/src/main/java/com/builder/htmlapp/knowledge/KnowledgeDownloader.kt', import.meta.url),
    'utf8',
  );
  assert.ok(dl.includes('verifyDb(tmp)'), 'المنزّل مش بينادي الفحص قبل التبديل');
  assert.ok(dl.indexOf('verifyDb(tmp)') < dl.indexOf('val bak ='), 'الفحص بعد التبديل');
  assert.ok(dl.includes('staleParts(m).forEach'), 'مفيش تنضيف للأجزاء القديمة');
});

test('mobile data is a saved option that warns with the real size first', () => {
  assert.ok(page.includes('kbBigMobileTog()'), 'مفيش زرار للخيار');
  assert.ok(page.includes('اسمح بالتنزيل على بيانات الموبايل'), 'الخيار مش مكتوب');
  assert.ok(page.includes('NovaKnowledge.setAllowMobile('), 'الخيار مش بيتحفظ في الجسر');
  assert.ok(page.includes('NovaKnowledge.allowMobile()'), 'الحالة مش بتقرا الخيار');
  assert.ok(page.includes('هتستهلك من باقتك'), 'مفيش تحذير باقة');
  assert.ok(page.includes("Number(st.totalBytes)/1048576"), 'الحجم مش من المانيفست');
  assert.ok(page.includes('كمّل على البيانات'), 'مفيش زرار «كمّل على البيانات»');
  assert.ok(bridge.includes('fun setAllowMobile(on: Boolean)'), 'الجسر مش بيحفظ الخيار');
  assert.ok(bridge.includes('NetKind.CELLULAR -> allowMobile()'), 'البيانات مش مربوطة بالخيار');
  assert.ok(bridge.includes('getSharedPreferences("nova_parts"'), 'الخيار مش متحفظ');
});

test('the bridge refuses a wrong replacement even if the page is bypassed', () => {
  const run = bridge.slice(bridge.indexOf('private fun runParts()'), bridge.indexOf('private fun onWifi()'));
  assert.ok(run.includes('KnowledgeParts.accept('), 'الجسر مش بيعيد فحص القبول');
  assert.ok(run.includes('Accept.Same'), 'حالة نفس المكتبة مش معالجة في الجسر');
  assert.ok(run.indexOf('KnowledgeParts.accept(') < run.indexOf('KnowledgeDownloader('), 'الفحص بعد بدء التنزيل');
});

/* ٢٥ ديسمبر: المانيفست بقى مشحون جوه الـAPK. السطر القديم «مفيش مانيفست أجزاء متسجل لسه —
   دوس نزّل المكتبة الكبيرة وأنا أقراه من السيرفر» بقى كذب: مفيش خطوة يدوية ولا سيرفر. */
test('the page does not ask for a manifest the app already carries', () => {
  assert.ok(!page.includes('مفيش مانيفست أجزاء متسجل لسه'), 'الصفحة لسه بتقول مفيش مانيفست');
  assert.ok(page.includes('النسخة دي مفيهاش مانيفست المكتبة'), 'مفيش سطر للحالة الحقيقية');
});
