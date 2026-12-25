// مسار الحزم في الشات: فحص بيرمي = رفض، مش قبول.
//
// العيب اللي اتصلح (٢٤ ديسمبر، الأب): الـcatch حوالين nvFullCheck كان بيحط null، والدورة بتكمل
// وتخزّن وتعرض الحزمة — يعني فشل الفحص نفسه كان بيتحوّل لقبول صامت. مسار الإعدادات كان بيعمل
// الصح («الفحص نفسه وقع»)، والاتنين بقوا زي بعض.
//
// التشغيل: node --test ai-agent/ota-chat-failclosed.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function grabAsync(name) {
  const start = page.indexOf('async function ' + name + '(');
  assert.ok(start > 0, name + ' مش موجودة');
  let depth = 0;
  for (let i = page.indexOf('{', start); i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') {
      depth--;
      if (depth === 0) return page.slice(start, i + 1);
    }
  }
  throw new Error(name + ' مش مقفولة');
}

const fn = grabAsync('nvOtaChatFetch');

test('a missing full check is a refusal, not a skip', () => {
  assert.ok(fn.includes("typeof nvFullCheck!=='function'"), 'مفيش رفض لما الفحص الكامل مش موجود');
  const missing = fn.slice(fn.indexOf("typeof nvFullCheck!=='function'"));
  assert.ok(missing.indexOf('_rej(') >= 0, 'الغياب مش بيرجّع رفض');
  assert.ok(missing.indexOf('_rej(') < missing.indexOf('nvIdbPut'), 'الرفض بعد التخزين');
});

test('every rejection goes through the one helper that clears the pending bundle', () => {
  /* الرفض بقى له مسار واحد: بينضّف الحزمة المعلّقة، وبيقول السبب في الشات، وبيرجّع rejected. */
  const at = fn.indexOf('function _rej(');
  assert.ok(at > 0, 'مفيش مسار رفض موحّد');
  const seg = fn.slice(at, at + 240);
  assert.ok(seg.includes('nvOtaPendingSet(null)'), 'الرفض مابينضّفش الحزمة المعلّقة');
  assert.ok(seg.includes('rejected:true'), 'الرفض مش بيرجّع rejected');
  assert.ok(seg.includes('nvOtaRejectSay('), 'الرفض مابيقولش السبب في الشات');
  /* مفيش رفض قديم فضل بره المسار ده. */
  assert.ok(!/nvOtaPendingSet\(null\);\s*return \{ok:false,rejected:true/.test(fn),
    'فيه رفض لسه بيكتب نفسه بدل ما يمر على المسار الموحّد');
});

test('the rejection line is fixed text in the chat, once per version', () => {
  const i = page.indexOf('function nvOtaRejectSay(');
  assert.ok(i > 0, 'مفيش سطر رفض ثابت');
  let depth = 0, end = -1;
  for (let k = page.indexOf('{', i); k < page.length; k++) {
    if (page[k] === '{') depth++;
    else if (page[k] === '}') { depth--; if (depth === 0) { end = k; break; } }
  }
  const body = page.slice(i, end + 1);
  assert.ok(body.includes("addMsg('bot'"), 'السطر مابيتكتبش في الشات');
  assert.ok(body.includes('nvRejSaid_'), 'مفيش منع تكرار لنفس النسخة');
  assert.ok(body.includes('مرفوضة'), 'السطر مابيقولش إنها مرفوضة');
});

test('a full check that throws is a refusal with the reason', () => {
  assert.ok(!/catch\(e\)\{_full=null;\}/.test(fn), 'الفحص لسه بياكل استثنائه وبيحوّله null');
  assert.ok(fn.includes('الفحص نفسه وقع'), 'الرسالة مش بتقول إن الفحص نفسه وقع');
  const at = fn.indexOf('الفحص نفسه وقع');
  assert.ok(fn.slice(at).includes('_rej('), 'الاستثناء مش بيرجّع رفض');
  assert.ok(fn.indexOf('الفحص نفسه وقع') < fn.indexOf('nvIdbPut'), 'الرفض بعد التخزين');
});

test('an unreadable result is a refusal too', () => {
  assert.ok(fn.includes('!Array.isArray(_full.bad)'), 'نتيجة غريبة من الفحص بتعدّي');
});

test('the bundle is only stored after every check has spoken', () => {
  const storeAt = fn.indexOf('nvIdbPut');
  assert.ok(storeAt > 0, 'مفيش تخزين خالص');
  for (const gate of ['typeof nvFullCheck', 'الفحص نفسه وقع', '!Array.isArray(_full.bad)', 'gate.ok']) {
    const at = fn.indexOf(gate);
    assert.ok(at >= 0 && at < storeAt, 'شرط قبل التخزين مش موجود أو بعده: ' + gate);
  }
});

test('the settings path keeps the same rule', () => {
  const settings = page.slice(0, page.indexOf('async function nvOtaChatFetch('));
  assert.ok(settings.includes('الفحص نفسه وقع'), 'مسار الإعدادات فقد قاعدة الرفض');
});
