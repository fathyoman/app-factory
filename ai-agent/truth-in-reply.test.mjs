/* «تم» ما تعدّيش على أداة فشلت.
 * ٢٧ ديسمبر: الأداة كانت بتقول الحقيقة (JSON فيه ok:false)، وfailCap كانت بتحكم على الفشل
 * بـregex على نص عربي — فـJSON اللي بيبدأ بـ{ مكانش بيطابق، THINK.failed يفضل فاضي،
 * وdoneLine تقول «خلصت الخطوات.»، وفتحي يشوف كدبة.
 * Run: node --test ai-agent/truth-in-reply.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
function grab(name) {
  const i = page.indexOf('function ' + name + '(');
  assert.ok(i > 0, name + ' مش موجودة');
  let d = 0, q = null;
  for (let j = page.indexOf('{', i); j < page.length; j++) {
    const c = page[j];
    if (q) { if (c === '\\') { j++; continue; } if (c === q) q = null; continue; }
    if (c === "'" || c === '"' || c === '`') { q = c; continue; }
    if (c === '{') d++;
    else if (c === '}') { d--; if (!d) return page.slice(i, j + 1); }
  }
  throw new Error(name + ' مش مقفولة');
}
function box() {
  const c = { console, String, Object, Number, RegExp };
  c.window = c;
  c.THINK = { fail: 0, plan: '', failed: '', partial: '' };
  c.addStep = () => {};
  vm.createContext(c);
  vm.runInContext('var NV_FAIL_TEXT=' + page.slice(page.indexOf('var NV_FAIL_TEXT=') + 'var NV_FAIL_TEXT='.length, page.indexOf(';', page.indexOf('var NV_FAIL_TEXT=')) + 1)
    + '\n' + grab('nvVerdictOf') + '\n' + grab('failCap') + '\n' + grab('nvTruthTail') + '\n' + grab('doneLine')
    + '\nglobalThis.__x={failCap:failCap,doneLine:doneLine,verdict:nvVerdictOf,THINK:THINK};', c);
  return c.__x;
}

test('كائن ok:false = فشل، والكود هو اللي بيقول', () => {
  const x = box();
  const v = x.verdict({ ok: false, code: 'alarm_not_armed', why: 'مقدرتش أظبط المنبه' });
  assert.equal(v.state, 'fail');
  assert.equal(v.code, 'alarm_not_armed');
  x.failCap('schedule_reminder', { ok: false, code: 'alarm_not_armed', why: 'مقدرتش أظبط المنبه' });
  assert.equal(x.THINK.failed, 'schedule_reminder', 'الفشل ما اتسجّلش');
});

test('الكدبة اللي فتحي شافها: JSON فشل + رد «تم» = الفشل بيظهر', () => {
  const x = box();
  /* ده اللي كان بيحصل: نتيجة الأداة JSON بيبدأ بـ{ → failCap ما شافتهاش → «خلصت الخطوات.» */
  x.failCap('schedule_reminder', JSON.stringify({ ok: false, code: 'alarm_not_armed', why: 'مقدرتش أظبط المنبه' }));
  const out = x.doneLine('');
  assert.ok(out.indexOf('فشلت') >= 0 || out.indexOf('فشل') >= 0, 'الرد الفاضي لسه بيقول تم: ' + out);
  assert.ok(out.indexOf('schedule_reminder') >= 0, 'اسم الخطوة الفاشلة مش ظاهر');
  assert.notEqual(out, 'خلصت الخطوات.', 'لسه بيقول «خلصت الخطوات»');
});

test('رد الموديل اللي بيدّعي النجاح: الحقيقة بتتحط معاه', () => {
  const x = box();
  x.failCap('restore_data', { ok: false, code: 'tool_error', why: 'الاسترجاع مكمّلش' });
  const out = x.doneLine('تم يا فتحي، رجّعت كل حاجة.');
  assert.ok(out.indexOf('تم يا فتحي') >= 0, 'الرد اتشال');
  assert.ok(/فشلت|فشل/.test(out), 'ادّعاء النجاح عدّى من غير ما حد يقول إن فيه فشل');
  assert.ok(out.indexOf('restore_data') >= 0);
});

test('رد الموديل اللي بيقول الحقيقة: ما يتغيّرش', () => {
  const x = box();
  x.failCap('restore_data', { ok: false, code: 'tool_error', why: 'الاسترجاع مكمّلش' });
  const honest = 'مقدرتش أرجّع النسخة، الاسترجاع فشل في النص.';
  assert.equal(x.doneLine(honest), honest);
});

test('نجح جزئيًا (degraded) مش نجاح كامل ومش فشل', () => {
  const x = box();
  const v = x.verdict({ ok: true, code: 'degraded', why: 'الملفات اتحفظت بس الفهرس لأ' });
  assert.equal(v.state, 'degraded');
  x.failCap('nvBackupData', { ok: true, code: 'degraded', why: 'الملفات اتحفظت بس الفهرس لأ' });
  assert.equal(x.THINK.failed, '', 'degraded مايتحسبش فشل كامل');
  const out = x.doneLine('عملت الباكب.');
  assert.ok(out.indexOf('جزء') >= 0, 'الحالة الجزئية مش ظاهرة: ' + out);
  assert.ok(out.indexOf('nvBackupData') >= 0);
});

test('نجاح حقيقي: الرد زي ما هو، وفاضي = «خلصت الخطوات»', () => {
  const x = box();
  x.failCap('add_task', 'اتضافت المهمة');
  assert.equal(x.doneLine('تم.'), 'تم.');
  assert.equal(x.doneLine(''), 'خلصت الخطوات.');
});

test('نص فشل من أداة لسه بيتمسك (احتياطي مؤقت)', () => {
  const x = box();
  x.failCap('nvReadFile', 'مقدرتش أقرا الملف ده');
  assert.equal(x.THINK.failed, 'nvReadFile');
});

test('«مفيش مهام مفتوحة» مش فشل', () => {
  const x = box();
  x.failCap('list_tasks', 'مفيش مهام مفتوحة');
  assert.equal(x.THINK.failed, '');
});

test('رسالة فشل المزود بتحل محل الرد: لازم تذكر اللي فشل (الحالة ٣)', () => {
  /* البوابة: «الطلب فشل → حصلت مشكلة في الرد» بتظهر مكان نتيجة أداة فاشلة كان ليها سبب واضح. */
  const i = page.indexOf('حصلت مشكلة في الرد');
  assert.ok(i > 0, 'رسالة فشل المزود مش موجودة');
  const seg = page.slice(Math.max(0, i - 900), i + 200);
  assert.ok(seg.indexOf('nvTruthTail()') > 0, 'رسالة فشل المزود مش بتقول إن فيه خطوة فشلت');
});

test('كل فقاعة بتحل محل رد الموديل بتسأل عن الفشل', () => {
  /* أربع أماكن بدائل لرد الموديل: doneLine، رسالة فشل المزود، «الرد اتأخر»، «كمّلت المهمة اللي كانت واقفة». */
  /* ٢٧ ديسمبر (البوابة): تلات مسارات زيادة — runPhoneTask وresume وnvTurnFailText. */
  const sites = ['function doneLine(', 'الرد اتأخر.', 'كمّلت المهمة اللي كانت واقفة.', 'حصلت مشكلة في الرد',
    'المهمة رجعت من غير نص', 'function nvTurnFailText('];
  const missing = sites.filter((s) => {
    const i = page.indexOf(s);
    if (i < 0) return true;
    /* بعض الأماكن بتحسب السطر قبلها (زي رسالة فشل المزود) — بنبص حوالين الموضع. */
    const seg = page.slice(Math.max(0, i - 900), i + 700);
    return seg.indexOf('nvTruthTail') < 0 && seg.indexOf('nvVerdictOf') < 0;
  });
  assert.deepEqual(missing, [], 'أماكن بتحل محل رد الموديل من غير فحص: ' + missing.join(' | '));
});

test('موديل بيرد «تم» بعد ok:false — الفقاعة فيها الفشل (أهم تست)', () => {
  const x = box();
  x.failCap('restore_data', JSON.stringify({ ok: false, code: 'tool_error', why: 'الاسترجاع مكمّلش' }));
  const shown = x.doneLine('تم يا فتحي، كل حاجة رجعت.');
  assert.ok(/فشل|فشلت/.test(shown), 'الفقاعة لسه بتقول تم من غير فشل: ' + shown);
  assert.ok(shown.indexOf('restore_data') >= 0, 'اسم الأداة الفاشلة مش في الفقاعة');
  assert.ok(shown.indexOf('تم يا فتحي') >= 0, 'رد الموديل اتشال بدل ما الفشل يتضاف');
});
