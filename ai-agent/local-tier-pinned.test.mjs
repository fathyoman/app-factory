/* قرار التير: قراءة هيدر فاشلة مرة واحدة مايخلّيش الملف «مش مكتمل» للأبد، والمحرك السليم مايتفرّغش
 * لمجرد fallback. التشغيل: node --test ai-agent/local-tier-pinned.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const brain = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/GgufBrain.kt', import.meta.url), 'utf8');
const check = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/GgufCheck.kt', import.meta.url), 'utf8');
const nova = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt', import.meta.url), 'utf8');
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

test('فشل قراءة الهيدر مايتخزّنش، فالمحاولة اللي بعدها ممكن تنجح', () => {
  const at = check.indexOf('fun structure(file: File)');
  assert.ok(at > 0, 'structure مش موجودة');
  const body = check.slice(at, check.indexOf('private fun walk(', at));
  assert.ok(body.includes('return Structure(false'), 'الفشل مش بيرجع فورًا');
  /* التخزين لازم يكون جوه شرط النجاح، مش على كل الحالات. */
  const cacheWrite = body.indexOf('cache[key] = answer');
  const okGuard = body.indexOf('if (answer.complete)');
  assert.ok(okGuard > 0 && cacheWrite > okGuard, 'الفشل بيتخزّن في الكاش — الملف هيفضل «مش مكتمل» للأبد');
});

test('التير المحفوظ بيتفحص مرتين قبل النزول لتير تاني', () => {
  const at = brain.indexOf('fun chosen(ctx: Context)');
  const body = brain.slice(at, brain.indexOf('fun ', at + 10));
  assert.ok(/isComplete\(app, p\) \|\| isComplete\(app, p\)/.test(body), 'مفيش إعادة محاولة واحدة لفحص الاكتمال');
});

test('ملكية المدير تحت القفل، وتغيير التير بيقاعده بنفسه', () => {
  const at = brain.indexOf('fun manager(ctx: Context)');
  const body = brain.slice(at, brain.indexOf('fun unload()', at));
  const lock = body.indexOf('synchronized(this)');
  const read = body.indexOf('val existing = manager');
  assert.ok(lock > 0 && read > lock, 'قراءة المدير بره القفل — ممكن ترجّع مدير اتقاعد');
  assert.ok(body.includes('retired(existing)'), 'مفيش تحقق من تقاعد المدير');
  const setTier = brain.slice(brain.indexOf('fun setTierOverride('), brain.indexOf('/** Whether a tier', brain.indexOf('fun setTierOverride(')));
  assert.ok(setTier.includes('unload()'), 'setTierOverride مابيقاعدش المدير — بيعتمد على المستدعي');
});

test('فشل الذاكرة مايعملش حلقة على نفس التير، واختيار المالك مايتغيّرش', () => {
  assert.ok(brain.includes('OomExclusions('), 'مفيش تسجيل لكل تير فشل بالذاكرة');
  assert.ok(brain.includes('altPresent('), 'مفيش نزول لتير أصغر');
  assert.ok(brain.includes('owner choice kept'), 'مفيش تسجيل للنزول');
  /* ٣١ ديسمبر (بيان): موديل الكتالوج مش من التلاتة المثبتين — لازم يكون في القايمة اللي بننزل
     منها، وإلا الرفض بيقول إن كل التيرات فشلت وهي ما اتجربتش. */
  const pool = brain.slice(brain.indexOf('private fun pool('), brain.indexOf('private fun altPresent('));
  assert.ok(pool.includes('catalogPin(app)'), 'موديل الكتالوج مش في قايمة التيرات');
  assert.ok(brain.includes('noTierReason('), 'سبب الرفض مش حقيقي (مفيش تفريق بين مستبعدين ومفيش مكتمل)');
  assert.ok(brain.includes('clearOomExclusions()'), 'اختيار المالك مابيمسحش استبعادات الذاكرة');
  assert.ok(brain.includes('retryDue('), 'مفيش إعادة محاولة محدودة بعد مهلة');
  /* «المحرك علّق» حالة مختلفة عن «فيه موديل تاني شغال»، والمرجع بيتحفظ. */
  assert.ok(brain.includes('RetiringManager('), 'مرجع المدير المتقاعد مش محفوظ');
  assert.ok(brain.includes('fun hungMessage()'), 'مفيش رسالة «المحرك علّق»');
  const mgr = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/LocalBrainManager.kt', import.meta.url), 'utf8');
  assert.ok(mgr.includes('var lastFailureKind'), 'نوع الفشل مش متسجل — مفيش طريقة نعرف إنه OOM');
});

test('المحرك الشغال مايتفرّغش لمجرد اختلاف التير، وقرار التير بيتعرض في التشخيص', () => {
  const at = brain.indexOf('fun manager(ctx: Context)');
  const body = brain.slice(at, brain.indexOf('fun unload()', at));
  assert.ok(/if \(existing != null && !retired\(existing\)\) return existing/.test(body), 'المحرك الشغال مش محمي من إعادة البناء');
  assert.ok(nova.includes('out.put("tierLine"'), 'سطر قرار التير مش في statusJson');
  assert.ok(page.includes('قرار التير: '), 'سطر قرار التير مش معروض في التشخيص');
  assert.ok(nova.includes('out.put("brainReloads"'), 'عدّاد إعادة التحميل مش في statusJson');
});
