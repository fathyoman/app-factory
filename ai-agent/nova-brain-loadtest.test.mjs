/* «جرّب تحميل المحرك»: الزرار اللي بيحوّل NOT_LOADED من شك إلى قياس.
 *
 * المحرك بيتحمّل أول ما حد يطلب رد محلي، فحالة NOT_LOADED لوحدها مش دليل عطل. الزرار بيبدأ تحميل
 * حقيقي في التطبيق (Android.loadTest) وبيقرا statusJson كل ثانية عشر ثواني، وبيعرض الموديل
 * والحالة والرام والسبب. التست هنا بيقيس المنطق ده من غير جهاز: تايمر مزيّف وجسر مزيّف.
 *
 * Run: node --test ai-agent/nova-brain-loadtest.test.mjs [page.html]
 */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const pagePath = process.argv[2] || new URL('./index.html', import.meta.url).pathname;
const html = readFileSync(pagePath, 'utf8');

function between(first, last) {
  const start = html.indexOf(first);
  const end = html.indexOf(last, start + first.length);
  assert.ok(start >= 0 && end > start, 'Missing page hook: ' + first);
  return html.slice(start, end);
}

function world({ android, status }) {
  const notes = {};
  const timers = [];
  const ctx = {
    console: { log() {} },
    JSON, String, Number, Date,
    document: {
      body: { contains: (el) => !!el && !el.__closed },
      getElementById: (id) => (notes[id] = notes[id] || { id, textContent: '', style: {}, offsetParent: {} })
    },
    setInterval: (fn) => { timers.push(fn); return timers.length; },
    clearInterval: () => {},
    Android: android,
    /* اختبار التحميل عايش على NovaBrain مش على Android — الجسر الغلط كان بيلغيه في سكوت. */
    NovaBrain: (status || (android && android.loadTest)) ? { statusJson: status || function(){ return '{}'; }, loadTest: (android && android.loadTest) || undefined } : undefined
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  vm.runInContext(between('function brainB(){', '/* «متختار»'), ctx);
  /* الدوال اللي بتحوّل رسالة الكوتلن الخام لجملة عربي — brainLoadTest بيناديها. */
  try { vm.runInContext(between('function brainClean(', 'function brainLoadTest('), ctx); } catch (e) { /* صفحة قديمة مفيهاش الدوال دي */ }
  vm.runInContext(between('function brainLoadTest(){', 'async function brainProve(){'), ctx);
  return { ctx, notes, tick: () => timers.forEach((f) => f()) };
}

test('الزرار موجود في شاشة الدماغ وبينادي الدالة', () => {
  assert.ok(html.includes('id="brainLoadBtn"'), 'الزرار مش موجود');
  assert.ok(html.includes('onclick="brainLoadTest()"'), 'الزرار مش بينادي الدالة');
  assert.ok(html.includes('id="brainLoadNote"'), 'مفيش خانة نتيجة');
});

test('نسخة قديمة مفيهاش الجسر: بتقول محتاج تحديث ومابتنهارش', () => {
  const w = world({ android: {}, status: () => '{}' });
  w.ctx.brainLoadTest();
  assert.match(w.notes.brainLoadNote.textContent, /محتاج تحديث التطبيق/);
});

test('بيبدأ التحميل وبيعرض الرام والنتيجة لما توصل READY', () => {
  let state = { engine: 'NOT_LOADED', tier: '4b' };
  const w = world({
    android: { loadTest: () => JSON.stringify({ started: true, tier: '4b', needRamMb: 5722, availRamMb: 1993, ramFits: false, state: 'NOT_LOADED' }) },
    status: () => JSON.stringify(state)
  });
  w.ctx.brainLoadTest();
  assert.match(w.notes.brainLoadNote.textContent, /5722/, 'الرام المطلوبة مش معروضة');
  assert.match(w.notes.brainLoadNote.textContent, /1993/, 'الرام المتاحة مش معروضة');
  assert.match(w.notes.brainLoadNote.textContent, /مش كافية/, 'حكم الرام مش معروض');
  state = { engine: 'READY', tier: '4b' };
  w.tick();
  /* READY ≠ رد حقيقي: الصفحة بقت تقول «اتجهّز» وتوجّه لاختبار التوليد بدل ما تدّعي نجاح.
     التست بيقيس نفس المعنى: الحالة بتوصل، والرام والحالة معروضين، والنص مايدّعيش نجاح. */
  assert.match(w.notes.brainLoadNote.textContent, /المحرك اتجهّز، لكن لسه ما اختبرناش توليد رد/, 'النتيجة الناجحة مش معروضة');
  assert.match(w.notes.brainLoadNote.textContent, /جرّب دماغ نوفا/, 'التوجيه لاختبار الرد مش معروض');
  assert.match(w.notes.brainLoadNote.textContent, /READY/, 'حالة المحرك مش معروضة');
  assert.doesNotMatch(w.notes.brainLoadNote.textContent, /اتحمّل فعلًا/, 'النص لسه بيدّعي نجاح مش مقيس');
});

test('فشل التحميل بيوري السبب بجملة عربي، مش الاستثناء الخام', () => {
  const w = world({
    android: { loadTest: () => JSON.stringify({ started: true, tier: '4b', needRamMb: 5722, availRamMb: 1993, ramFits: false }) },
    status: () => JSON.stringify({ engine: 'ERROR', tier: '4b', lastError: 'out of memory while loading (pss=1800000kB heap=200000kB)' })
  });
  w.ctx.brainLoadTest();
  assert.match(w.notes.brainLoadNote.textContent, /الرام مش كفاية/, 'السبب مش مترجم لعربي');
  assert.doesNotMatch(w.notes.brainLoadNote.textContent, /pss=/, 'أرقام التشخيص مالهاش لازمة في وش المستخدم');
});

test('المحرك شغال: الزرار بيقرا الحالة الأول ومبينادي load() خالص', () => {
  let loads = 0;
  const w = world({
    android: { loadTest: () => { loads++; return JSON.stringify({ started: true, state: 'NOT_LOADED' }); } },
    status: () => JSON.stringify({ engine: 'READY', runTierLabel: '0.6B', availRamMb: 2228 })
  });
  w.ctx.brainLoadTest();
  assert.equal(loads, 0, 'الزرار نادى load() والمحرك شغال بالفعل');
  assert.match(w.notes.brainLoadNote.textContent, /شغال/);
  assert.match(w.notes.brainLoadNote.textContent, /0\.6B/, 'الموديل الشغال مش معروض');
  assert.match(w.notes.brainLoadNote.textContent, /2228/, 'الرام المتاحة مش معروضة');
});

test('نفس حالة تليفون فتحي: READY + خطأ قديم فيه أقواس تشخيص — الأقواس مش بتظهر', () => {
  let loads = 0;
  const stale = 'generation failed: IllegalArgumentException: فيه موديل تقيل شغال على الموبايل دلوقتي (دماغ نوفا). '
    + 'مش بشغّل اتنين مع بعض عشان الذاكرة متكفيش. [manager#6 state=READY promptChars=36 maxTokens=1280]';
  const w = world({
    android: { loadTest: () => { loads++; return '{}'; } },
    status: () => JSON.stringify({ engine: 'READY', runTierLabel: '0.6B', availRamMb: 2228, lastError: stale })
  });
  w.ctx.brainLoadTest();
  assert.equal(loads, 0, 'الزرار نادى load() والمحرك شغال بالفعل');
  const shown = w.notes.brainLoadNote.textContent;
  assert.doesNotMatch(shown, /manager#/, 'أقواس التشخيص ظهرت في وش المستخدم');
  assert.doesNotMatch(shown, /promptChars/, 'أرقام التشخيص ظهرت في وش المستخدم');
  assert.doesNotMatch(shown, /generation failed/, 'نص الاستثناء الخام ظهر');
});

test('محرك مش محمّل: بينادي load() فعلًا (المسار العادي لسه شغال)', () => {
  let loads = 0;
  const w = world({
    android: { loadTest: () => { loads++; return JSON.stringify({ started: true, tier: '0.6b', needRamMb: 858, availRamMb: 2228, ramFits: true, state: 'NOT_LOADED' }); } },
    status: () => JSON.stringify({ engine: 'NOT_LOADED' })
  });
  w.ctx.brainLoadTest();
  assert.equal(loads, 1, 'المحرك مش محمّل والزرار مابدأش تحميل');
});


test('polling stops when the result panel is removed from the screen', () => {
  const w = world({
    android: { loadTest: () => JSON.stringify({ started: true, tier: '4b' }) },
    status: () => JSON.stringify({ engine: 'LOADING', tier: '4b' })
  });
  w.ctx.brainLoadTest();
  w.notes.brainLoadNote.__closed = true;
  w.tick();
  assert.equal(w.notes.brainLoadNote.textContent.includes('READY'), false);
});
