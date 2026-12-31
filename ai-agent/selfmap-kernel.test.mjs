// نواة الخريطة وأداة التفتيش: اللي بتخلي نوفا تجاوب من اللي عندها بدل ما تخترع.
//
// اللي بيتأكد منه هنا: النواة بتشيل الهوية والواجب والحدود، وأداة التفتيش بتلاقي عنصر موجود،
// وبترجّع «مش في الخريطة» لعنصر مش موجود، وبتقول إن الخريطة مش متاحة بدل ما تخمّن.
// اللي ما بيتأكدش منه: إن الموديل المحلي بيستخدمها صح — ده بيتقاس بالأسئلة العشرة على الجهاز.
//
// التشغيل: node --test ai-agent/selfmap-kernel.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

const ENVSRC = page.slice(page.indexOf('var NV_TOOL_CODES='), page.indexOf('function nvToolNorm('));
function fnSource(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, name + ' is gone from the page');
  let depth = 0;
  const start = page.indexOf('{', at);
  for (let i = start; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(at, i + 1); }
  }
  assert.fail(name + ' has no closing brace');
}

const MAP = {
  identity: {
    name: 'نوفا',
    who: 'مساعد على موبايل فتحي.',
    duty: ['يرد بالعربي المصري', 'يقول مش عندي بدل ما يخترع'],
  },
  counts: { screens: 9, buttons: 119, bridges: 6, permissions: 29, settings: 105, models: 3, boundaries: 1 },
  screens: [
    { id: 'dgBox', label: 'dgBox', where: 'سجل التشخيص', buttons: ['dgClose', 'dgSend'] },
    { id: 'main', label: 'الشاشة الرئيسية', where: 'أول الصفحة', buttons: ['sendBtn', 'menu'] },
  ],
  buttons: [{ id: 'sendBtn', label: '➤', handler: "send('typed')", where: 'ai-agent/index.html:458' }],
  bridges: [{ id: 'NovaBand', ar: 'الشريط الحيّ', java: 'com.builder.htmlapp.band.NovaBandBridge', where: 'x:1', methods: ['start', 'step', 'end'] }],
  permissions: [{ id: 'CAMERA', label: 'android.permission.CAMERA', where: 'm:1' }],
  settings: [{ id: 'aiProvider' }],
  models: [{ id: 'arz-esp.zip', label: 'صوت مصري' }],
  boundaries: [{ id: 'no-reader-in-release', short: 'قراية الصور', label: 'قراءة الصور مش في نسخة الإصدار', because: 'build-native مابينزّلش الموديل' }],
};

function load(map) {
  const src = 'var SELFMAP=' + JSON.stringify(map) + ';\n' + fnSource('selfMapReady') + '\n' +
    fnSource('selfKernel') + '\n' + fnSource('nvSelfAbout') + '\n' + fnSource('nvSelfSay') + '\n' + fnSource('selfLookup') + '\n' + ENVSRC + '\nvar __sl=selfLookup;selfLookup=function(){return String(__sl.apply(null,arguments));};\nreturn {selfKernel, selfLookup, selfMapReady};';
  return new Function(src)();
}

test('the kernel says who she is, her duty, what she has and what she does not', () => {
  const k = load(MAP).selfKernel();
  assert.match(k, /نوفا/);
  assert.match(k, /واجبك/);
  assert.match(k, /واجبك/);
  assert.match(k, /مش عندك: /, 'the boundary list has to be in the always-on kernel');
  assert.match(k, /selfmap/, 'the kernel has to point at the inspector tool');
});

test('no screen or button names in the kernel: they live in the tool', () => {
  const k = load(MAP).selfKernel();
  assert.doesNotMatch(k, /dgClose/, 'a button id leaked into the kernel');
  assert.doesNotMatch(k, /شاشة dgBox/, 'a screen line leaked into the kernel');
  assert.match(k, /selfmap/, 'the kernel must point at the tool that holds the details');
});

test('the kernel stays short enough for a small local model', () => {
  const k = load(MAP).selfKernel();
  assert.ok(k.split('\n').length <= 6, 'kernel grew to ' + k.split('\n').length + ' lines');
  assert.ok(k.length <= 600, 'kernel grew to ' + k.length + ' characters');
});

test('a thing that exists is found and named in Arabic, without code paths', () => {
  /* تعليم الأب (٢٦ ديسمبر): الجواب نص للمستخدم — ممنوع مسار ملف أو رقم سطر. */
  const out = load(MAP).selfLookup('sendBtn');
  assert.match(out, /زرار: /);
  assert.doesNotMatch(out, /index\.html|:\d+/);
});

test('a bridge is found and named in Arabic', () => {
  const out = load(MAP).selfLookup('NovaBand');
  assert.match(out, /جسر: الشريط الحيّ/);
  assert.doesNotMatch(out, /NovaBand/);
});

test('a thing that does not exist says so instead of guessing', () => {
  const out = load(MAP).selfLookup('طيران');
  assert.match(out, /مش في الخريطة/);
});

test('with no map the answer is that there is no map, not an invention', () => {
  const box = load(null);
  assert.equal(box.selfMapReady(), false);
  assert.match(box.selfLookup('sendBtn'), /مش متاحة/);
  assert.equal(box.selfKernel(), '');
});

test('the page keeps the kernel out of the local prompt and registers the tool', () => {
  /* ٣١ ديسمبر (فا على ١٤٤٩): البرومبت المحلي كان ≈ ٢١٠٠ توكن، وprefill على جهازه ≈ ٧.٦ توكن/ث
     → الرد بيتقطع قبل أول كلمة. القاعدة الجديدة: المحلي مختصر، والـkernel للسحابي بس. */
  const at = page.indexOf('function nvLocalShortSys(');
  assert.ok(at > 0, 'the short local prompt builder is missing');
  let depth = 0, body = '';
  for (let j = page.indexOf('{', at); j < page.length; j++) {
    if (page[j] === '{') depth++;
    else if (page[j] === '}') { depth--; if (depth === 0) { body = page.slice(at, j + 1); break; } }
  }
  assert.ok(!/selfKernel\(\)/.test(body), 'the kernel is back in the local system prompt');
  assert.match(page, /selfKernel\(\)/, 'the kernel disappeared from the online path too');
  assert.match(page, /name:'selfmap'/, 'the selfmap tool is not in the tool list');
  assert.match(page, /if\(name==='selfmap'\)\{return nvToolOk\(selfLookup/, 'the selfmap tool has no implementation');
  assert.match(page, /selfmap\.json/, 'the page never loads the generated map');
});
