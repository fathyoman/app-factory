// الشات: ارتفاع الصفحة من الفيوبورت المرئي، مش من رقم اتقرا مرة واحدة.
//
// العيب (٢٥ ديسمبر، فتحي، سكرين شوت): الكومبوزر واقف في نص الشاشة وتحته فراغ أسود، وقال
// «ظهرت قبل كده ورجعت تاني». السبب: body بارتفاع 100dvh، والـWebView على أندرويد بيغيّر
// ارتفاعه مع لوحة المفاتيح؛ الرقم بيتقري في لحظة، فلو الرسمة حصلت والكيبورد مفتوح (أو المقاس
// اتأخر) الحاوية بتفضل عند نص الشاشة بعد ما الكيبورد يقفل.
//
// التشغيل: node --test ai-agent/chat-viewport-height.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const css = page.slice(page.indexOf('<style>'), page.indexOf('</style>'));

function bodyRule() {
  /* القاعدة المقصودة هي body نفسها، مش html,body اللي قبلها. */
  const at = css.indexOf('body{font-family');
  assert.ok(at >= 0, 'قاعدة body مش موجودة');
  return css.slice(at, css.indexOf('}', at) + 1);
}

function measureSource() {
  const end = page.indexOf('window.__nvMeasureVH=measure;');
  assert.ok(end > 0, 'دالة قياس الارتفاع مش موجودة');
  const start = page.lastIndexOf('(function(){', end);
  assert.ok(start > 0, 'بداية دالة القياس مش موجودة');
  let depth = 0;
  for (let i = page.indexOf('{', start); i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') {
      depth--;
      if (depth === 0) return page.slice(start, page.indexOf(';', i) + 1);
    }
  }
  throw new Error('دالة القياس مش مقفولة');
}

function run(fake) {
  const sb = {
    console,
    window: fake.win,
    document: fake.document,
    setTimeout: fake.setTimeout,
    Math,
    Number,
    String,
    Object,
  };
  sb.window.window = sb.window;
  sb.window.document = sb.document;
  vm.createContext(sb);
  vm.runInContext(measureSource(), sb);
  return sb;
}

function fakeDom(height) {
  const sets = [];
  const handlers = {};
  const win = {
    innerHeight: height,
    addEventListener: (n, f) => { (handlers['w:' + n] = handlers['w:' + n] || []).push(f); },
    visualViewport: {
      height,
      addEventListener: (n, f) => { (handlers['v:' + n] = handlers['v:' + n] || []).push(f); },
    },
  };
  const docHandlers = {};
  const document = {
    hidden: false,
    documentElement: { style: { setProperty: (k, v) => sets.push([k, v]) } },
    addEventListener: (n, f) => { (docHandlers[n] = docHandlers[n] || []).push(f); },
  };
  const timers = [];
  return { sets, handlers, docHandlers, win, document, timers, setTimeout: (f) => timers.push(f) };
}

test('the body height is the measured viewport, and it wins over the plain dvh', () => {
  const rule = bodyRule();
  assert.ok(/height:var\(--nv-vh,100dvh\)/.test(rule), 'الارتفاع مش مربوط بالمتغيّر: ' + rule);
  const plain = rule.indexOf('height:100dvh');
  const varAt = rule.indexOf('height:var(--nv-vh,100dvh)');
  assert.ok(plain >= 0 && varAt > plain, 'المتغيّر لازم يجي بعد 100dvh عشان يكسب');
  /* المطلق لوحده هو العيب: لازم يكون فيه بديل وراه. */
  assert.ok(!/body\{[^}]*height:100dvh;\s*position:fixed/.test(rule), 'لسه فيه ارتفاع ثابت لوحده');
});

test('the height is measured from the visual viewport on every change', () => {
  const f = fakeDom(800);
  run(f);
  assert.deepEqual(f.sets[0], ['--nv-vh', '800px'], 'المقاس الأول مش من الفيوبورت');
  for (const n of ['resize', 'orientationchange']) {
    assert.ok((f.handlers['w:' + n] || []).length > 0, 'مفيش متابعة لـ' + n);
  }
  assert.ok((f.handlers['v:resize'] || []).length > 0, 'مفيش متابعة لتغيّر الفيوبورت المرئي');
  assert.ok((f.handlers['v:scroll'] || []).length > 0, 'مفيش متابعة لتمرير الفيوبورت');
  assert.ok((f.docHandlers['visibilitychange'] || []).length > 0, 'مفيش قياس عند الرجوع للتطبيق');
  assert.ok((f.docHandlers['focusin'] || []).length > 0, 'مفيش قياس بعد ما الكيبورد يفتح');
  assert.ok((f.docHandlers['focusout'] || []).length > 0, 'مفيش قياس بعد ما الكيبورد يقفل');
});

test('the keyboard closing puts the height back to the whole screen', () => {
  /* نفس العيب بالظبط: الصفحة اتقاست والكيبورد مفتوح (٣٨٠)، ولما يقفل لازم ترجع ٨٠٠. */
  const f = fakeDom(380);
  run(f);
  assert.deepEqual(f.sets[f.sets.length - 1], ['--nv-vh', '380px']);
  f.win.visualViewport.height = 800;
  for (const h of f.handlers['v:resize']) h();
  assert.deepEqual(f.sets[f.sets.length - 1], ['--nv-vh', '800px'], 'الارتفاع ماتصححش بعد قفل الكيبورد');
});

test('a focus out measures again after the keyboard animation', () => {
  const f = fakeDom(380);
  run(f);
  f.win.visualViewport.height = 800;
  for (const h of f.docHandlers['focusout']) h();
  assert.ok(f.timers.length >= 2, 'مفيش قياس بعد الكيبورد ما يقفل: ' + f.timers.length);
  for (const t of f.timers) t();
  assert.deepEqual(f.sets[f.sets.length - 1], ['--nv-vh', '800px']);
});
