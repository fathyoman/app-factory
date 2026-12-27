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
  c.THINK = { fail: 0, plan: '', failed: '', partial: '', fails: [], degraded: [] };
  c.addStep = () => {};
  vm.createContext(c);
  const _ci = page.indexOf('var NV_TOOL_CODES=');
  const _ni = page.indexOf('function nvToolNorm(');
  let _d = 0, _end = -1;
  for (let k = page.indexOf('{', _ni); k < page.length; k++) {
    if (page[k] === '{') _d++;
    else if (page[k] === '}') { _d--; if (_d === 0) { _end = k + 1; break; } }
  }
  const claimAt = page.indexOf('var NV_CLAIM_WORDS=');
  const claimVar = page.slice(claimAt, page.indexOf(';', claimAt) + 1);
  vm.runInContext([page.slice(_ci, _end), claimVar, grab('nvVerdictOf'), grab('failCap'), grab('nvTruthLines'),
    grab('nvTruthPrefix'), grab('nvTruthFirst'), grab('nvTruthTail'), grab('nvClaimFree'), grab('doneLine'),
    'globalThis.__x={failCap:failCap,doneLine:doneLine,truthFirst:nvTruthFirst,truthLines:nvTruthLines,verdict:nvVerdictOf,THINK:THINK};'].join('\n'), c);
  return c.__x;
}

test('كائن ok:false = فشل، والكود هو اللي بيقول', () => {
  const x = box();
  const v = x.verdict({ ok: false, code: 'tool_error', why: 'مقدرتش أظبط المنبه' });
  assert.equal(v.state, 'fail');
  assert.equal(v.code, 'tool_error');
  x.failCap('schedule_reminder', { ok: false, code: 'tool_error', why: 'مقدرتش أظبط المنبه' });
  assert.equal(x.THINK.failed, 'schedule_reminder', 'الفشل ما اتسجّلش');
});

test('الكدبة اللي فتحي شافها: JSON فشل + رد «تم» = الفشل بيظهر', () => {
  const x = box();
  /* ده اللي كان بيحصل: نتيجة الأداة JSON بيبدأ بـ{ → failCap ما شافتهاش → «خلصت الخطوات.» */
  /* ٢٧ ديسمبر: بقى الغلاف نفسه (مش JSON نص) هو اللي بيمر — فك JSON اتشال بالكامل. */
  x.failCap('schedule_reminder', { ok: false, code: 'tool_error', why: 'مقدرتش أظبط المنبه' });
  const out = x.truthFirst('');
  assert.ok(/مش تم/.test(out), 'الرد الفاضي لسه من غير سطر حقيقة: ' + out);
  assert.ok(out.indexOf('schedule_reminder') >= 0, 'اسم الخطوة الفاشلة مش ظاهر');
  assert.notEqual(out, 'خلصت الخطوات.', 'لسه بيقول «خلصت الخطوات»');
});

test('رد الموديل اللي بيدّعي النجاح: الادّعاء بيتشال والفشل بييجي الأول', () => {
  /* ٢٧ ديسمبر (الأب): «الأفضل إن الفقاعة نفسها ماتقولش «تم» أصلًا لو فيه فشل».
     قبل التعديل ده كان سطر الفشل بيتحط تحت «تم» — وده اللي اتغيّر. */
  const x = box();
  x.failCap('restore_data', { ok: false, code: 'tool_error', why: 'الاسترجاع مكمّلش' });
  const out = x.truthFirst('تم يا فتحي، رجّعت كل حاجة.');
  assert.equal(out.indexOf('تم يا فتحي'), -1, 'الفقاعة لسه بتقول «تم»: ' + out);
  assert.ok(/مش تم/.test(out.split('\n')[0]), 'سطر الفشل مش الأول: ' + out);
  assert.ok(out.indexOf('restore_data') >= 0);
});

/* ٢٧ ديسمبر (الأب): القاعدة بقت «لما أداة تفشل، كلام الموديل يتشال خالص» — حتى لو رده صادق.
   السبب إن الحكم على الصدق مش آلي: رد اتكتب قبل ما الموديل يشوف الفشل مضمون إنه مايعرفوش. */
test('رد الموديل بيتشال لما أداة تفشل — حتى لو رده صادق', () => {
  const x = box();
  x.failCap('restore_data', { ok: false, code: 'tool_error', why: 'الاسترجاع مكمّلش' });
  const honest = 'مقدرتش أرجّع النسخة، الاسترجاع فشل في النص.';
  const out = x.truthFirst(honest);
  assert.equal(out.split('\n')[0].indexOf('مش تم'), 0, 'سطر الحقيقة مش الأول: ' + out);
  assert.equal(out.indexOf(honest), -1, 'رد الموديل فضل تحت سطر الحقيقة: ' + out);
});

test('نجح جزئيًا (degraded) مش نجاح كامل ومش فشل', () => {
  const x = box();
  const v = x.verdict({ ok: true, code: 'degraded', why: 'الملفات اتحفظت بس الفهرس لأ' });
  assert.equal(v.state, 'degraded');
  x.failCap('nvBackupData', { ok: true, code: 'degraded', why: 'الملفات اتحفظت بس الفهرس لأ' });
  assert.equal(x.THINK.failed, '', 'degraded مايتحسبش فشل كامل');
  const out = x.truthFirst('عملت الباكب.');
  assert.ok(out.indexOf('ناقص') >= 0 || out.indexOf('جزء') >= 0, 'الحالة الجزئية مش ظاهرة: ' + out);
  assert.ok(out.indexOf('nvBackupData') >= 0);
});

test('نجاح حقيقي: الرد زي ما هو، وفاضي = «خلصت الخطوات»', () => {
  const x = box();
  x.failCap('add_task', 'اتضافت المهمة');
  assert.equal(x.truthFirst('تم.'), 'تم.');
  assert.equal(x.doneLine(''), 'خلصت الخطوات.');
});

test('نص فشل من أداة مش بيتمسك (الحكم من الغلاف بس)', () => {
  /* ٢٧ ديسمبر: البادئات النصية اتشالت — أداة لازم تعلن الفشل بكود. */
  const x = box();
  x.failCap('nvReadFile', 'مقدرتش أقرا الملف ده');
  assert.equal(x.THINK.failed, '', 'لسه فيه حكم نصي');
  x.failCap('nvReadFile', { ok: false, code: 'tool_error', why: 'مقدرتش أقرا الملف ده' });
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
  const seg = page.slice(Math.max(0, i - 1200), i + 200);
  assert.ok(seg.indexOf('nvTruthPrefix()') > 0, 'رسالة فشل المزود مش بتقول إن فيه خطوة فشلت');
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
    const seg = page.slice(Math.max(0, i - 2600), i + 700);
    return seg.indexOf('nvTruthTail') < 0 && seg.indexOf('nvTruthPrefix') < 0 && seg.indexOf('nvTruthFirst') < 0 && seg.indexOf('nvVerdictOf') < 0;
  });
  assert.deepEqual(missing, [], 'أماكن بتحل محل رد الموديل من غير فحص: ' + missing.join(' | '));
});

test('موديل بيرد «تم» بعد ok:false — الفقاعة فيها الفشل (أهم تست)', () => {
  const x = box();
  x.failCap('restore_data', { ok: false, code: 'tool_error', why: 'الاسترجاع مكمّلش' });
  const shown = x.truthFirst('تم يا فتحي، كل حاجة رجعت.');
  assert.ok(/مش تم/.test(shown), 'الفقاعة لسه بتقول تم من غير سطر حقيقة: ' + shown);
  assert.ok(shown.indexOf('restore_data') >= 0, 'اسم الأداة الفاشلة مش في الفقاعة');
  assert.equal(shown.indexOf('تم يا فتحي'), -1, 'الفقاعة لسه بتقول «تم»');
});


test('الفقاعة ما تقولش «تم» لو فيه فشل: الترتيب اتغيّر (سؤال الأب)', () => {
  const x = box();
  x.failCap('restore_data', { ok: false, code: 'tool_error', why: 'الاسترجاع مكمّلش' });
  const shown = x.truthFirst('تم يا فتحي، رجّعت كل حاجة.');
  assert.ok(/مش تم|فشل/.test(shown.split('\n')[0]), 'سطر الفشل مش الأول: ' + JSON.stringify(shown));
  assert.equal(shown.indexOf('تم يا فتحي'), -1, 'الفقاعة لسه بتقول «تم»: ' + shown);
  assert.ok(shown.indexOf('restore_data') >= 0);
});

test('تفاصيل الموديل بتتشال مع سطر الفشل', () => {
  const x = box();
  x.failCap('nvBackupData', { ok: false, code: 'tool_error', why: 'الحفظ فشل' });
  const shown = x.truthFirst('تم. الملفات اللي جربت أحفظها: المحادثات والملاحظات.');
  assert.ok(shown.split('\n')[0].indexOf('فشل') >= 0, 'سطر الفشل مش الأول');
  assert.equal(shown.indexOf('المحادثات والملاحظات'), -1, 'تفاصيل الموديل فضلت: ' + shown);
});

test('JSON مش ظرف أداة ما يتحسبش فشل (محتوى ملف فيه ok:false)', () => {
  const x = box();
  /* محتوى ملف: مفاتيحه مش من مجموعة الظرف → مش نتيجة أداة */
  /* ٢٧ ديسمبر: فك JSON اتشال بالكامل — أي نص = نجاح، والحكم من الغلاف. */
  const fileJson = JSON.stringify({ ok: false, items: [1, 2, 3], note: 'ده محتوى ملف' });
  assert.equal(x.verdict(fileJson).state, 'ok', 'نص اتحسب فشل');
  assert.equal(x.verdict(JSON.stringify({ ok: false, code: 'tool_error', why: 'وقع' })).state, 'ok', 'لسه بيفك JSON نص');
  assert.equal(x.verdict({ ok: false, code: 'tool_error', why: 'وقع' }).state, 'fail');
});

test('أكتر من أداة فاشلة: سطر لكل واحدة، ومفيش نص موديل', () => {
  const x = box();
  x.failCap('schedule_reminder', { ok: false, code: 'tool_error', why: 'مفيش منبه' });
  x.failCap('restore_data', { ok: false, code: 'tool_error', why: 'الاسترجاع مكمّلش' });
  const out = x.truthFirst('عملت اللي طلبته، وفيه تفاصيل: الملفات في المجلد.');
  const lines = out.split('\n');
  assert.ok(/مش تم/.test(lines[0]) && lines[0].indexOf('schedule_reminder') >= 0, 'سطر أول مش للأداة الأولى');
  assert.ok(/مش تم/.test(lines[1]) && lines[1].indexOf('restore_data') >= 0, 'سطر تاني مش للأداة التانية');
  assert.equal(lines.length, 2, 'فيه سطور زيادة (نص الموديل) تحت سطر الحقيقة: ' + out);
});

test('degraded مربوطة بأداة حقيقية في الكود (مش كلمة)', () => {
  const i = page.indexOf("return {ok:true,code:'degraded'");
  assert.ok(i > 0, 'مفيش أداة واحدة بترجّع degraded');
  const recallAt = page.lastIndexOf("name==='recall'", i);
  assert.ok(recallAt > 0 && i - recallAt < 600, 'degraded مش في مسار أداة');
});

test('الحارس على reply نفسه، مش على reply||doneLine', () => {
  /* المقارنة على الكود مش على التعليق: التعليق بيشرح التغيير وبيمرّ على الاسم القديم. */
  assert.equal(/[^/*]reply\|\|doneLine\(''\)/.test(page.replace(/\/\*[\s\S]*?\*\//g, '')), false, 'لسه فيه مسار بيعدّي الرد من غير حارس');
  assert.ok(page.indexOf('var _final=nvTruthFirst(reply);') > 0, 'مسار الإرسال مش بيحاكم الرد');
});
