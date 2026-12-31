/* المحرك المحلي: مايتقفلش ولا يتعمله تحميل من الأول في نفس الجلسة، والسؤال بعد الإلغاء يستنى.
 * التشغيل: node --test ai-agent/local-engine-stays-loaded.test.mjs
 *
 * اللي بيتأكد منه فعلًا: سلوك الشجرة نفسها (نص الصفحة + نص الكوتلن). اللي مابيتأكدش منه: سلوك
 * على جهاز حقيقي — ده بيتقاس بعدّادات التشخيص.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const brain = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/GgufBrain.kt', import.meta.url), 'utf8');

function fnSrc(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, 'الدالة مش موجودة: ' + name);
  let depth = 0;
  for (let j = page.indexOf('{', at); j < page.length; j++) {
    if (page[j] === '{') depth++;
    else if (page[j] === '}') { depth--; if (depth === 0) return page.slice(at, j + 1); }
  }
  assert.fail('مش مقفولة: ' + name);
}

test('المحرك مايتعادش بناؤه لمجرد إن الرام الفاضي اتغير', () => {
  /* التير بيتثبت للجلسة: manager() بيرجّع الموجود قبل أي إعادة حساب. */
  const at = brain.indexOf('fun manager(ctx: Context): LocalBrainManager');
  assert.ok(at > 0, 'manager مش موجودة');
  const body = brain.slice(at, brain.indexOf('fun unload()', at));
  const earlyReturn = body.indexOf('val existing = manager');
  const chosenCall = body.indexOf('val wanted = chosen(app)');
  assert.ok(earlyReturn > 0, 'مفيش قراءة للمحرك الموجود');
  assert.ok(chosenCall > earlyReturn, 'الاختيار بيتحسب قبل ما يتشوف المحرك الموجود — يعني إعادة حساب في كل نداء');
  assert.ok(/if \(existing != null && !retired\(existing\)\) return existing/.test(body), 'مفيش رجوع مبكر للمحرك الشغال');
  assert.ok(body.includes('reloads++'), 'مفيش عدّاد لإعادة بناء المحرك');
});

test('وضع «بدون نت» بيبدأ تحميل الموديل بدل ما أول سؤال يدفع التمن', () => {
  const at = page.indexOf('function offSet(');
  assert.ok(at > 0, 'offSet مش موجودة');
  const body = page.slice(at, page.indexOf('function ', at + 10));
  assert.ok(body.includes('nvAutoLoadBrain'), 'تفعيل «بدون نت» مابيبدأش تحميل للمحرك');
});

test('بعد الإلغاء الميزانية بتتوسّع بدل «لسه بيشحن» فورًا', () => {
  const at = page.indexOf('function abandonJob(');
  assert.ok(at > 0);
  assert.ok(page.slice(at, at + 600).includes('__nvAbandonAt'), 'وقت القطع مش مسجّل');
  const box = { TEXTGEN_MS: 90000, BRAIN_LOAD_MS: 70000, Date, Number, window: { __nvAbandonAt: Date.now() },
    brainB: () => ({ statusJson: () => JSON.stringify({ engineReady: true }) }) };
  vm.createContext(box);
  vm.runInContext(fnSrc('localBudget'), box);
  assert.equal(box.localBudget(), 160000, 'الميزانية بعد القطع مش كافية لاستنظار الشغل القديم');
  box.window.__nvAbandonAt = Date.now() - 300000;
  assert.equal(box.localBudget(), 90000, 'بعد ٥ دقايق الميزانية لازم ترجع لطبيعتها');
});
