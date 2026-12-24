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
  assert.ok(missing.indexOf('rejected:true') >= 0, 'الغياب مش بيرجّع rejected');
  assert.ok(missing.indexOf('rejected:true') < missing.indexOf('nvIdbPut'), 'الرفض بعد التخزين');
});

test('a full check that throws is a refusal with the reason', () => {
  assert.ok(!/catch\(e\)\{_full=null;\}/.test(fn), 'الفحص لسه بياكل استثنائه وبيحوّله null');
  assert.ok(fn.includes('الفحص نفسه وقع'), 'الرسالة مش بتقول إن الفحص نفسه وقع');
  const at = fn.indexOf('الفحص نفسه وقع');
  assert.ok(fn.slice(at).includes('rejected:true'), 'الاستثناء مش بيرجّع rejected');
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
