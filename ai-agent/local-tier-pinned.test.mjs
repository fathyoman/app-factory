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

test('المحرك الشغال مايتفرّغش لمجرد اختلاف التير، وقرار التير بيتعرض في التشخيص', () => {
  const at = brain.indexOf('fun manager(ctx: Context)');
  const body = brain.slice(at, brain.indexOf('fun unload()', at));
  assert.ok(body.indexOf('if (existing != null) return existing') > 0, 'المحرك الشغال مش محمي من إعادة البناء');
  assert.ok(nova.includes('out.put("tierLine"'), 'سطر قرار التير مش في statusJson');
  assert.ok(page.includes('قرار التير: '), 'سطر قرار التير مش معروض في التشخيص');
  assert.ok(nova.includes('out.put("brainReloads"'), 'عدّاد إعادة التحميل مش في statusJson');
});
