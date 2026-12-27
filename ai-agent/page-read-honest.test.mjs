/* «افتح الصفحة دي واقراها» — بفتح حقيقي، وبمصدر مفتوح.
 *
 * اللي اتأكد منه هنا (فتحي، ٢٧ ديسمبر): على تليفونه نوفا قالت «أنا فتحت نتيجة البحث عشان أوريك
 * المصدر» ومفيش جلب حصل. التستات دي بتمسك الحالتين:
 *   (١) الجلب نفسه بيرجّع دليل (كود الحالة، حجم الرد، العنوان) أو سبب فشل حقيقي.
 *   (٢) أي رد بيقول «فتحت/قريت صفحة» من غير جلب ناجح في نفس الدور بيتشال ويتحول لسطر حقيقة.
 *
 *   node ai-agent/page-read-honest.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

function sliceFn(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at >= 0, 'no function ' + name);
  let i = page.indexOf('{', at);
  let depth = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return page.slice(at, i);
}
function sliceLine(prefix) {
  const at = page.indexOf(prefix);
  assert.ok(at >= 0, 'no line ' + prefix);
  const end = page.indexOf('\n', at);
  return page.slice(at, end);
}

const HELPERS = [
  sliceFn('nvPageFail'),
  sliceFn('nvPageProofLine'),
  sliceFn('nvBridge'),
  sliceFn('nvPageTurnReset'),
  sliceFn('nvPageProved'),
  sliceFn('nvPageNote'),
  sliceFn('nvPageHonestLine'),
  sliceFn('nvPageClaimGate'),
  sliceLine('var NV_PAGE_FAIL='),
  sliceLine('var PAGE_TURN='),
  sliceLine('var PAGE_CLAIM='),
  sliceLine('var PAGE_CLAIM2=')
].join('\n');

const DOMParser = class {
  parseFromString(html) {
    const title = (html.match(/<title>([^<]*)<\/title>/) || [])[1] || '';
    const body = (html.match(/<body>([\s\S]*)<\/body>/) || [])[1] || '';
    const text = body.replace(/<[^>]+>/g, ' ').replace(/\s+/g, ' ').trim();
    return {
      querySelector: (sel) => (sel === 'title' ? { textContent: title } : null),
      querySelectorAll: () => [],
      body: { textContent: text }
    };
  }
};

/* بيئة الصفحة: نفس الدوال من index.html، والجلب متحاكي عشان التست ماتعتمدش على نت. */
function box(replies, android) {
  const b = {
    console,
    DOMParser,
    atob: (x) => Buffer.from(x, 'base64').toString('binary'),
    currentProv: 'gemini',
    provCfg: () => ({ pageChars: 9000 }),
    nvLog: () => {},
    window: { Android: android === undefined ? { readPage: () => 1, fetchUrl: () => 1 } : android },
    calls: []
  };
  b.Android = b.window.Android;
  b.nativeFetch = (url, opts) => {
    b.calls.push({ url, opts: opts || {} });
    const r = replies[url];
    if (!r) { return Promise.resolve({ ok: false, body: 'Fetch failed: UnknownHost', status: 0, bytes: 0 }); }
    return Promise.resolve({ ok: !!r.ok, body: r.body || '', status: r.status || 0, bytes: r.bytes === undefined ? String(r.body || '').length : r.bytes, why: r.why });
  };
  vm.createContext(b);
  vm.runInContext(HELPERS, b);
  return b;
}

const LONG = 'نص الصفحة الحقيقية. '.repeat(30);
const HTML_LONG = '<html><head><title>صفحة عادية</title></head><body><p>' + LONG + '</p></body></html>';
const HTML_JS = '<html><head><title>تطبيق</title></head><body><div id="root"></div>' + ' '.repeat(400) + '</body></html>';

async function open(b, url, opts) {
  vm.runInContext('var __open = async ' + sliceFn('openUrl'), b);
  b.__url = url; b.__opts = opts || {};
  return vm.runInContext('__open(__url, __opts)', b);
}

test('قراية ناجحة بترجع الدليل: كود الحالة وحجم الرد والعنوان والنص', async () => {
  const b = box({ 'https://example.com/a': { ok: true, status: 200, body: HTML_LONG } });
  const r = await open(b, 'https://example.com/a');
  assert.equal(r.error, undefined);
  assert.equal(r.status, 200);
  assert.equal(r.title, 'صفحة عادية');
  assert.ok(r.chars >= 200);
  assert.ok(r.text.includes('نص الصفحة الحقيقية'));
  const proof = vm.runInContext('nvPageProofLine(' + JSON.stringify(r) + ')', b);
  assert.match(proof, /HTTP 200/);
  assert.match(proof, /صفحة عادية/);
});

test('403: فشل بكود الحالة الحقيقي، ومن غير أي نص صفحة', async () => {
  const b = box({ 'https://example.com/locked': { ok: false, status: 403, body: '<html><body>Forbidden</body></html>' } });
  const r = await open(b, 'https://example.com/locked');
  assert.equal(r.code, 'http_error');
  assert.equal(r.status, 403);
  assert.match(r.error, /403/);
  assert.equal(r.text, undefined, 'مفيش نص صفحة لما الجلب يفشل');
});

test('صفحة بتبني نفسها بالجافاسكريبت: سبب حقيقي، ومفيش نص يتلخص', async () => {
  const b = box({ 'https://example.com/app': { ok: true, status: 200, body: HTML_JS } });
  const r = await open(b, 'https://example.com/app');
  assert.equal(r.code, 'js_only');
  assert.match(r.error, /جافاسكريبت/);
  assert.equal(r.text, undefined);
});

test('محتوى فاضي: بيقول فاضي، مش «اتقرت»', async () => {
  const b = box({ 'https://example.com/void': { ok: true, status: 200, body: '<html><body></body></html>' } });
  const r = await open(b, 'https://example.com/void');
  assert.equal(r.code, 'empty');
  assert.equal(r.text, undefined);
});

test('مضيف ممنوع ومهلة: كل واحد بسبب مختلف ومعروف', async () => {
  const b = box({
    'https://blocked.example/x': { ok: false, status: 0, body: 'مضيف ممنوع: blocked.example' },
    'https://slow.example/x': { ok: false, status: 0, body: 'انتهت مهلة الاتصال' }
  });
  const blocked = await open(b, 'https://blocked.example/x');
  assert.equal(blocked.code, 'blocked_host');
  const slow = await open(b, 'https://slow.example/x');
  assert.equal(slow.code, 'timeout');
});

test('نسخة مفيهاش جسر قراية: بتقول كده، وماتدعيش إنها فتحت', async () => {
  const b = box({}, {});
  const r = await open(b, 'https://example.com/a');
  assert.equal(r.code, 'no_bridge');
});

test('«فتحت نتيجة البحث» من غير جلب: الجملة بتتشال وسطر الحقيقة بيقف مكانها', () => {
  const b = box({});
  vm.runInContext('nvPageTurnReset()', b);
  const out = vm.runInContext('nvPageClaimGate("أنا فتحت نتيجة البحث عشان أوريك المصدر اللي جبت منه المعلومات.")', b);
  assert.doesNotMatch(out, /فتحت/);
  assert.match(out, /مقدرتش أفتح الصفحة/);
});

test('ادعاء قراية مع سبب فشل حقيقي: السطر بيقول السبب مش كلام عام', async () => {
  const b = box({ 'https://example.com/locked': { ok: false, status: 403, body: '<html><body>Forbidden</body></html>' } });
  const r = await open(b, 'https://example.com/locked');
  vm.runInContext('nvPageTurnReset()', b);
  b.__r = r;
  vm.runInContext('nvPageNote(__r)', b);
  const out = vm.runInContext('nvPageClaimGate("قريت الصفحة ولخصت لك أهم نقطتين.")', b);
  assert.doesNotMatch(out, /قريت الصفحة/);
  assert.match(out, /403/);
});

test('بعد جلب ناجح: الكلام عن الصفحة بيفضل زي ما هو', async () => {
  const b = box({ 'https://example.com/a': { ok: true, status: 200, body: HTML_LONG } });
  const r = await open(b, 'https://example.com/a');
  vm.runInContext('nvPageTurnReset()', b);
  b.__r = r;
  vm.runInContext('nvPageNote(__r)', b);
  const reply = 'فتحت الصفحة ولخصت لك أهم نقطتين.';
  assert.equal(vm.runInContext('nvPageClaimGate(' + JSON.stringify(reply) + ')', b), reply);
});

test('باقي الرد بيفضل: بنشيل الادعاء مش الفقاعة كلها', () => {
  const b = box({});
  vm.runInContext('nvPageTurnReset()', b);
  const out = vm.runInContext('nvPageClaimGate("أنا فتحت نتيجة البحث عشان أوريك المصدر. الموضوع كله عن أسعار الشحن.")', b);
  assert.doesNotMatch(out, /فتحت/);
  assert.match(out, /أسعار الشحن/);
});

test('الصفحة نفسها: الفحص قبل الرسم والحفظ، والنتيجة فيها الدليل', () => {
  const gateAt = page.indexOf('reply=nvPageClaimGate(reply)');
  const renderAt = page.indexOf('var _final=nvTruthFirst(reply);');
  assert.ok(gateAt > 0, 'فحص الادعاء مش موجود في مسار الرد');
  assert.ok(renderAt > gateAt, 'الفحص لازم يكون قبل بناء الفقاعة النهائية');
  const saveAt = page.indexOf("await DB.add('model',_final)");
  if (saveAt > 0) { assert.ok(gateAt < saveAt, 'وقبل ما الرد يتخزن'); }
  const handler = page.slice(page.indexOf("if(name==='open_url')"), page.indexOf("if(name==='build_app')"));
  assert.match(handler, /nvPageNote\(_ou\)/, 'نتيجة open_url لازم تتسجل كدليل للدور');
  assert.match(handler, /nvPageProofLine\(_ou\)/, 'والدليل لازم يوصل للموديل جوه نتيجة الأداة');
});
