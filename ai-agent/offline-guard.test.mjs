/* Test: الوضع بدون نت — كل نداء سحابي في الصفحة بيمرّ من حارس.
 * ٢٦ ديسمبر: فتحي داس «بدون نت» والرد رجع من Gemini، لأن fetchT ماكانتش بتفحص OFF.on،
 * و١٥ نداء سحابي كانوا كلهم من غير فحص.
 *
 * القاعدة: الحارس في مكانين — غلاف عام على window.fetch (بيلف أي نداء، موجود أو جديد)
 * وfetchT — والحجب الحقيقي في الكوتلن (shouldInterceptRequest).
 * Run: node --test ai-agent/offline-guard.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');

function bodyOf(name) {
  const i = html.indexOf('function ' + name + '(');
  assert.ok(i > 0, 'مش موجود: ' + name);
  let j = html.indexOf('{', i);
  let depth = 0;
  for (; j < html.length; j++) {
    if (html[j] === '{') { depth++; } else if (html[j] === '}') { depth--; if (depth === 0) { j++; break; } }
  }
  return { start: i, end: j, body: html.slice(i, j) };
}

test('غلاف عام على window.fetch بيفحص OFF.on ويرفض', () => {
  const gi = html.indexOf('var OFF={on:false};');
  assert.ok(gi > 0, 'مفيش تعريف OFF');
  const block = html.slice(gi, gi + 900);
  assert.ok(block.includes('window.fetch=g;'), 'مفيش غلاف على fetch');
  assert.ok(block.includes('_f.call(window,u,o)'), 'الغلاف مابينادي fetch الأصلية');
  assert.ok(block.includes('if(OFF.on){'), 'الغلاف مابيفحصش OFF.on');
  assert.ok(block.includes('Promise.reject(err)'), 'الغلاف مابيرفضش');
  assert.ok(block.includes('__nvGuarded'), 'مفيش منع لتغليف مزدوج');
});

test('الحارس متثبت قبل أي نداء سحابي في الصفحة', () => {
  const gi = html.indexOf('window.fetch=g;');
  assert.ok(gi > 0);
  const firstCloud = html.search(/https?:\/\/(generativelanguage\.googleapis\.com|api\.github\.com)/);
  assert.ok(firstCloud > gi, 'فيه نداء سحابي قبل تثبيت الغلاف');
});

test('fetchT بترفض كمان قبل ما تبعت', () => {
  const b = bodyOf('fetchT').body;
  assert.match(b, /OFF\.on/, 'fetchT مابيفحصش الوضع بدون نت');
  assert.match(b, /offlineErr\(/, 'fetchT مابيرميش رسالة «محتاج نت»');
});

test('nvAsk و chatGeminiInner بيرفضوا قبل ما يبعتوا للسحابة', () => {
  for (const name of ['nvAsk', 'chatGeminiInner']) {
    const b = bodyOf(name).body;
    assert.ok(b.includes("OFF.on){throw offlineErr("), name + ' مابيفحصش الوضع بدون نت');
  }
});

test('الكوتلن بيحجب شبكة الصفحة فعلًا وقت الـoffline', () => {
  const main = readFileSync(join(here, '..', 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');
  const i = main.indexOf('shouldInterceptRequest');
  assert.ok(i > 0, 'shouldInterceptRequest مش موجود');
  const seg = main.slice(i, i + 1600);
  assert.match(seg, /NovaNet\.isOffline\(/, 'الحجب مش موصول بحالة الوضع بدون نت');
  assert.match(seg, /403/, 'الحجب مابيرجّعش رفض');
});

test('التعليق مابيوعدش بحاجة مش في الكود', () => {
  assert.ok(!html.includes('so a path nobody remembered to guard'),
    'التعليق القديم اللي بيدّعي حجب مش موجود لسه');
});
