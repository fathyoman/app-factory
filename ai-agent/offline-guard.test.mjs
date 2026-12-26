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
import vm from 'node:vm';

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

/* ٢٦ ديسمبر (بوابة v150): غلافين لـwindow.fetch — الأول بيحط __nvGuarded والتاني بيلف الأول
 * من غير العلامة، فاللي بيفضل مثبت مابيحملش العلامة (window.fetch.__nvGuarded === undefined).
 * الوظيفة شغالة بس أي حارس بيعتمد على العلامة كان هيلفّ الغلاف تاني. */
function iifeAround(marker) {
  const mi = html.indexOf(marker);
  assert.ok(mi > 0, 'مش موجود: ' + marker);
  const start = html.lastIndexOf('(function(){', mi);
  assert.ok(start > 0, 'مفيش IIFE حوالين: ' + marker);
  const end = html.indexOf('})();', mi);
  assert.ok(end > mi, 'نهاية IIFE مش موجودة: ' + marker);
  return html.slice(start, end + 5);
}

test('الغلاف النهائي على window.fetch معلّم بـ__nvGuarded', async () => {
  const first = iifeAround('var _f=window.fetch;');
  const second = iifeAround('var _fetch=window.fetch;');
  const base = function () { return Promise.resolve('net'); };
  const ctx = {
    OFF: { on: false },
    DG: { add() {} },
    localStorage: { getItem() { return null; }, setItem() {} },
    XMLHttpRequest: function () {},
    console,
    Promise,
  };
  ctx.XMLHttpRequest.prototype.open = function () {};
  ctx.window = ctx;
  ctx.globalThis = ctx;
  ctx.window.fetch = base;
  vm.createContext(ctx);
  vm.runInContext(
    bodyOf('offlineErr').body + '\n' + bodyOf('offWhat').body + '\n' + first + '\n' + second, ctx);
  assert.equal(typeof ctx.window.fetch, 'function', 'الغلاف مش متثبت');
  assert.equal(ctx.window.fetch.__nvGuarded, true, 'العلامة مش على الغلاف اللي بيفضل مثبت');
  ctx.OFF.on = true;
  await assert.rejects(
    () => ctx.window.fetch('https://generativelanguage.googleapis.com/v1/x'),
    (e) => { assert.equal(e.offline, true); return true; });
});
