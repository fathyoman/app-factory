import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const bridge = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/knowledge/KnowledgeBridge.kt', import.meta.url), 'utf8');

/* المكتبة الكبيرة (٨٨ جزء): الحالة لازم تقول الحقيقة، والإلغاء يوقف فعلًا، ومفيش «اتنزّلت»
   قبل تطابق البصمة النهائية، والمكتبة الشغالة ما تتلمسش غير بعد نجاح كامل. */

test('the bridge exposes start, cancel and a parts status', () => {
  assert.ok(bridge.includes('fun downloadParts()'), 'مفيش جسر بدء التنزيل');
  assert.ok(bridge.includes('fun cancelParts()'), 'مفيش جسر إلغاء');
  assert.ok(bridge.includes('"parts"'), 'الحالة مابترجّعش بلوك الأجزاء');
  assert.ok(bridge.includes('KnowledgeParts.doneParts'), 'عدد الأجزاء مش محسوب');
  assert.ok(bridge.includes('KnowledgeParts.describe'), 'نص الحالة مش من نفس المنطق');
});

test('the bridge downloads only on wifi and checks space before the first byte', () => {
  const run = bridge.slice(bridge.indexOf('private fun runParts()'), bridge.indexOf('private fun onWifi()'));
  assert.ok(run.includes('KnowledgeDownloader('), 'التنزيل مش مستخدم');
  assert.ok(run.includes('onWifi = { canDownload() }'), 'شرط الشبكة مش موصول بالتنزيل');
  assert.ok(run.includes('netWhy = { netWhy() }'), 'سبب الوقوف مش موصول بالتنزيل');
  assert.ok(run.includes('freeBytes = { dir.usableSpace }'), 'المساحة مش موصولة بالتنزيل');
  // سياسة الشبكة: الواي فاي دايمًا، والبيانات بس لما الخيار مفتوح، ومفيش شبكة = وقوف
  const pol = bridge.slice(bridge.indexOf('private fun netKind()'), bridge.indexOf('private fun netWhy()'));
  assert.ok(pol.includes('TRANSPORT_WIFI'), 'الواي فاي مش بيتفحص من الشبكة');
  assert.ok(pol.includes('TRANSPORT_CELLULAR'), 'البيانات مش بتتفحص من الشبكة');
  assert.ok(/NetKind\.WIFI -> true/.test(pol), 'الواي فاي مش مسموح');
  assert.ok(/NetKind\.CELLULAR -> allowMobile\(\)/.test(pol), 'البيانات مش مربوطة بالخيار');
  assert.ok(/NetKind\.NONE -> false/.test(pol), 'مفيش شبكة مش واقف');
  assert.ok(bridge.includes('getBoolean("allowMobile", false)'), 'الخيار مش مقفول افتراضيًا');
});

test('a cancelled or failed run never installs over the working library', () => {
  const run = bridge.slice(bridge.indexOf('private fun runParts()'), bridge.indexOf('private fun onWifi()'));
  assert.ok(run.includes('if (!r.ok)'), 'الفشل مش بيتعامل معاه');
  assert.ok(run.includes('store.close()'), 'القاعدة مش بتتقفل قبل النقل');
  assert.ok(run.includes('d.run(m, dbFile)'), 'التنزيل مش بيروح للقاعدة');
});

test('the settings row shows parts, megabytes and the reason it stopped', () => {
  assert.ok(page.includes('id="kbBigLine"'), 'مفيش سطر حالة');
  assert.ok(page.includes('id="kbBigStart"'), 'مفيش زرار تنزيل');
  assert.ok(page.includes('id="kbBigCancel"'), 'مفيش زرار إلغاء');
  assert.ok(page.includes('نزّل المكتبة الكبيرة'), 'الزرار مش مكتوب');
  assert.ok(page.includes('function kbBigPaint()'), 'مفيش رسم للحالة');
  const paint = page.slice(page.indexOf('function kbBigPaint()'), page.indexOf('function kbBigStart()'));
  assert.ok(paint.includes('p.line'), 'الحالة مش جاية من الجسر');
  assert.ok(paint.includes('p.installed'), '«شغالة» مش مربوطة بحالة الجسر');
  assert.ok(paint.includes('p.running'), 'مفيش تفريق بين شغال وواقف');
});

test('nothing claims the library downloaded before the bridge says so', () => {
  const paint = page.slice(page.indexOf('function kbBigPaint()'), page.indexOf('function kbBigStart()'));
  assert.ok(!/اتنزّلت|نزلت بالكامل/.test(paint), 'الصفحة بتقول اتنزّلت من عندها');
  assert.ok(paint.includes('kbBigState'), 'الحالة مش مقروءة من الجسر');
});

test('cancel really calls the bridge and says what happens to the files', () => {
  const fn = page.slice(page.indexOf('function kbBigCancel()'), page.indexOf('function nvKbImport()'));
  assert.ok(fn.includes('NovaKnowledge.cancelParts()'), 'الإلغاء مش بينادي الجسر');
  assert.ok(fn.includes('استكمال'), 'مفيش توضيح إن الكامل يفضل للاستكمال');
});

test('start tells the truth when the bridge is missing', () => {
  const fn = page.slice(page.indexOf('function kbBigStart()'), page.indexOf('function kbBigCancel()'));
  assert.ok(fn.includes('downloadParts'), 'البدء مش بينادي الجسر');
  assert.ok(fn.includes('نسخة أحدث'), 'مفيش رسالة لو الجسر مش موجود');
});
