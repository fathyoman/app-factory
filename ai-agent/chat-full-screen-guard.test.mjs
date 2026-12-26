// حارس «الشات بيملا الشاشة»: الكومبوزر ملزوق تحت، والطول مايفضلش معلّق على نص الشاشة.
//
// العيب (فتحي، ٢٥ ديسمبر ٥:٤٥م، سكرين شوت /downloads/image-7baa24a1.jpg): «نص الشاشة يعلق» —
// الكومبوزر واقف عند حوالي ٦٢٪ من الشاشة وتحتيه فراغ. اتصارح قبل كده (١٣٥٣: الطول من
// visualViewport) ورجع تاني. السبب إن كل الإصلاح كان معتمد على حدث: لو الكيبورد اتقفل من كود
// أندرويد (أو من غير resize على جهاز معين) القيمة القديمة بتفضل في --nv-vh، والحدث اللي
// المفروض يصحّحها مابيجيش — فالصفحة بتفضل قصيرة للأبد.
//
// الحل اللي بيتحرس هنا: قياس دوري (مسح كل ثانية) بيرجّع الطول الصح من غير ما يستنى حدث،
// والقيمة القديمة في الفيوبورت المرئي مابتتحسبش كيبورد إلا لو فيه حقل نص متظبّط فعلًا.
//
// التشغيل: node --test ai-agent/chat-full-screen-guard.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const css = page.slice(page.indexOf('<style>'), page.indexOf('</style>'));

function rule(selector) {
  const at = css.indexOf(selector + '{');
  assert.ok(at >= 0, 'قاعدة ' + selector + ' مش موجودة');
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

/* شاشة موبايل ١٢٨٠: نافذة الويب كاملة، والكيبورد بياخد ٩٠٠ لما يفتح. */
function screen({ vh, ih = 1280, dh = 1280, focused = false, tag = 'TEXTAREA' }) {
  const sets = [];
  const win = {
    innerHeight: ih,
    addEventListener: () => {},
    visualViewport: { height: vh, addEventListener: () => {} },
  };
  const doc = {
    hidden: false,
    activeElement: focused ? { tagName: tag, isContentEditable: false } : { tagName: 'BODY' },
    documentElement: {
      clientHeight: dh,
      style: { setProperty: (k, v) => sets.push([k, v]) },
    },
    addEventListener: () => {},
  };
  const timers = [];
  const intervals = [];
  const sb = {
    console, Math, Number, String, Object,
    window: win,
    document: doc,
    setTimeout: (f) => timers.push(f),
    setInterval: (f, ms) => { intervals.push([f, ms]); return intervals.length; },
  };
  win.window = win;
  win.document = doc;
  vm.createContext(sb);
  vm.runInContext(measureSource(), sb);
  return { sets, win, doc, timers, intervals, applied: () => (sets.length ? sets[sets.length - 1][1] : null) };
}

test('the chat fills the screen and the composer is the last flex child', () => {
  const chat = rule('#chat');
  assert.ok(/flex:1/.test(chat), '#chat مش بيملا المساحة الفاضية: ' + chat);
  assert.ok(/min-height:0/.test(chat), '#chat من غير min-height:0 بيمدّد الصفحة: ' + chat);
  const row = rule('#inputRow');
  assert.ok(/flex-shrink:0/.test(row), '#inputRow ممكن ينضغط: ' + row);
  const chatAt = page.indexOf('<div id="chat"></div>');
  const rowAt = page.indexOf('<div id="inputRow">');
  assert.ok(chatAt > 0 && rowAt > chatAt, 'الكومبوزر مش بعد الشات في الصفحة');
  assert.ok(!/<div id="inputRow">[\s\S]{0,4000}<div id="chat"><\/div>/.test(page), 'الترتيب اتقلب');
});

test('the page height is the measured viewport, not a fixed dvh', () => {
  const body = css.slice(css.indexOf('body{font-family'), css.indexOf('}', css.indexOf('body{font-family')) + 1);
  const plain = body.indexOf('height:100dvh');
  const varAt = body.indexOf('height:var(--nv-vh,100dvh)');
  assert.ok(plain >= 0 && varAt > plain, 'المتغيّر لازم يجي بعد 100dvh عشان يكسب: ' + body);
});

test('with the keyboard open the page is short, so the composer sits above it', () => {
  const f = screen({ vh: 380, focused: true });
  assert.equal(f.applied(), '380px', 'الطول مش بيتبع الكيبورد');
});

test('the stuck half-screen recovers on its own, with no event at all', () => {
  /* الحالة اللي في السكرين شوت بالظبط: الكيبورد فتح (٣٨٠)، وبعدين اتقفل من غير أي حدث. */
  const f = screen({ vh: 380, focused: true });
  assert.equal(f.applied(), '380px', 'الحالة الأولية مش كيبورد');
  assert.equal(f.intervals.length, 1, 'مفيش مسح دوري — العيب يقدر يفضل للأبد');
  f.win.visualViewport.height = 1280;
  f.doc.activeElement = { tagName: 'BODY' };
  f.intervals[0][0](); /* المسح بيرجّع الطول الصح من غير حدث */
  assert.equal(f.applied(), '1280px', 'الصفحة فضلت واقفة على نص الشاشة');
});

test('a stale visual viewport number is not taken as a keyboard', () => {
  /* الفيوبورت المرئي نفسه عالق على ٣٨٠ ومفيش حقل متظبّط: مقاس النافذة هو الحقيقة. */
  const f = screen({ vh: 380, focused: false });
  assert.equal(f.applied(), '1280px', 'رقم قديم اتحسب كيبورد والصفحة فضلت قصيرة');
});

test('the sweep rewrites the height every time, so an outside overwrite cannot stick', () => {
  /* بوابة الجودة (٢٦ ديسمبر): حطّت --nv-vh: 380 واستنت، والمسح شاف الرقم الصح ومانكتبش
     لأنه كان مساوي لآخر رقم الدالة نفسها كتبته — فالطول فضل ٣٨٠ للأبد. */
  const f = screen({ vh: 726, ih: 726, dh: 726 });
  assert.equal(f.applied(), '726px', 'أول قياس');
  const writes = f.sets.length;
  f.intervals[0][0]();
  assert.equal(f.sets.length, writes + 1, 'المسح مابيكتبش لو الرقم مساوي لآخره هو');
  assert.equal(f.applied(), '726px');
});

test('a stale height with no event at all is back within one sweep', () => {
  /* السيناريو اللي طلبته البوابة بالحرف: ٣٨٠ من غير حدث → بعد ثانية يبقى ٧٢٦. */
  const f = screen({ vh: 726, ih: 726, dh: 726 });
  assert.equal(f.applied(), '726px');
  f.doc.documentElement.style.current = '380px'; /* حد تاني كتب الرقم الغلط */
  f.intervals[0][0]();
  assert.equal(f.applied(), '726px', 'الطول فضل ٣٨٠ بعد المسح');
});

test('the sweep runs about once a second', () => {
  const f = screen({ vh: 1280 });
  assert.equal(f.intervals[0][1], 1000, 'معدل المسح مش ثانية');
});
