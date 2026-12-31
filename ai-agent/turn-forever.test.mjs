// «بيفكر» بيفضل للأبد — التست ده بيشغّل الحارس فعلًا، مش بيتأكد من وجود المهلة في الكود وبس.
//
// فتحي ٢٣ ديسمبر ٢:٠٩م (229772450): الشاشة بتتعلّق، اللي تحت ثابت واللي فوق بيتحرك، و«بيفكر»
// بيفضل للأبد من غير رد ولا رسالة فشل.
//
// السبب الحقيقي: الإغلاق كان مستني الوعد بتاع المزوّد يفتح (أو يرفض). لو المزوّد مابيحترمش
// الإلغاء — أو الموديل المحلي واقف — الوعد مايفتحش خالص، والرسالة اللي مكتوبة بعد الحلقة عمرها
// ما بتوصل، و«بيفكر» يفضل على الشاشة. وكمان المشي على الكتب كان بينادي askBooks وهي بتستنى
// جوّه الجسر، فالصفحة كلها تتجمد (مفيش مؤقت ولا مهلة ولا رسم).
//
// التشغيل: node --test ai-agent/turn-forever.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const PAGE = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function fnSource(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at >= 0, 'الدالة ' + name + ' مش موجودة');
  let i = page.indexOf('{', at);
  let d = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') d++;
    else if (page[i] === '}') {
      d--;
      if (d === 0) { i++; break; }
    }
  }
  return page.slice(at, i);
}

function varFnSource(name) {
  const at = page.indexOf('var ' + name + '=function(');
  assert.ok(at >= 0, 'الدالة ' + name + ' مش موجودة');
  let i = page.indexOf('{', at);
  let d = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') d++;
    else if (page[i] === '}') {
      d--;
      if (d === 0) { i++; break; }
    }
  }
  const semi = page.indexOf(';', i);
  return page.slice(at, semi + 1);
}

const NV_TURN_MAX_MS = Number(/var NV_TURN_MAX_MS=(\d+);/.exec(page)[1]);
/* v159: السقف بقى رقمًا صريحًا (٣٠٠٠٠٠ = ٥ دقايق)، مش مضاعف لمهلة الدور. */
const NV_TURN_HARD_MS = Number(/var NV_TURN_HARD_MS=(\d+);/.exec(page)[1]);

/* المنطق الحقيقي من الصفحة: nvTurnStep + nvTurnWatchdog + nvTurnFailText. */
function logicSandbox() {
  const sb = {
    console, Math, Number, String, Object, Date,
    NV_TURN_MAX_MS, NV_TURN_HARD_MS,
    nvWhyHuman: (e) => {
      const s = String(e == null ? '' : e);
      if (!s || s === '__nvDeadline') return 'مفيش تفاصيل من المزود';
      if (/timeout|مهلة|deadline/i.test(s)) return 'مهلة الشبكة خلصت قبل الرد';
      return s.slice(0, 160);
    },
  };
  sb.window = sb;
  vm.createContext(sb);
  /* ٢٦ ديسمبر: رسالة الفشل بقت بتاخد الرقم من nvTryWindowMs (الرقم المعروض = المفروض)،
     فالساندبوكس لازم يعرّفها مع ميزانية الدور. ده مش تغيير في اللي بيتقاس. */
  const a = PAGE.indexOf('var NV_REQ_BUDGET_MS=');
  const b = PAGE.indexOf('async function chatGeminiInner(');
  vm.runInContext(String(PAGE).slice(a, b), sb);
  vm.runInContext('nvBudgetInit();', sb);
  vm.runInContext(fnSource('nvTrySummary') + '\n' + fnSource('nvTurnStep') + '\n' + fnSource('nvTurnFailText') + '\n' + fnSource('nvTurnWatchdog'), sb);
  return sb;
}

/* ساعة وهمية: المؤقتات بتتسجّل وبتمشي بالأمر. */
function clock() {
  let t = 0;
  let seq = 0;
  const timers = new Map();
  return {
    now: () => t,
    setT: (fn, ms) => { const id = ++seq; timers.set(id, { at: t + Math.max(0, ms || 0), fn }); return id; },
    clearT: (id) => timers.delete(id),
    advance(ms) {
      const target = t + ms;
      for (;;) {
        let next = null;
        for (const [id, x] of timers) if (x.at <= target && (!next || x.at < next[1].at)) next = [id, x];
        if (!next) break;
        timers.delete(next[0]);
        t = next[1].at;
        next[1].fn();
      }
      t = target;
    },
  };
}

function hang({ stream = false, reason = 'الموديل المحلي واقف' } = {}) {
  const c = clock();
  const sb = logicSandbox();
  const events = [];
  let lastByte = 0;
  let done = false;
  const wd = sb.nvTurnWatchdog({
    idleMs: NV_TURN_MAX_MS,
    hardMs: NV_TURN_HARD_MS,
    startAt: 0,
    setT: c.setT,
    clearT: c.clearT,
    now: c.now,
    isDone: () => done,
    idleFor: () => (stream ? 0 : c.now() - lastByte),
    onRetry: () => events.push('retry'),
    onHard: () => { done = true; events.push('hard:' + reason); },
  });
  return { c, sb, wd, events, stop: () => { done = true; } };
}

test('a turn that never settles is closed by the watchdog, not by the answer', () => {
  /* كل المزوّدين فشلوا، والموديل المحلي معلّق: الوعد عمره ما بيفتح. */
  const h = hang();
  h.wd.start();
  h.c.advance(NV_TURN_MAX_MS - 1);
  assert.deepEqual(h.events, [], 'الحارس ضرب قبل المهلة');
  h.c.advance(1);
  assert.deepEqual(h.events, ['retry'], 'مفيش محاولة تانية تلقائية');
  h.c.advance(NV_TURN_MAX_MS);
  assert.equal(h.events.length, 2, 'الدور ماقفلش بعد المحاولتين');
  assert.ok(h.events[1].startsWith('hard:'), 'الإغلاق مش من الحارس: ' + JSON.stringify(h.events));
});

test('a stream of bytes cannot keep the turn open past the hard cap', () => {
  /* نص فضل يوصل كل شوية: السكون صفر، فالمهلة العادية عمرها ما تضرب. السقف المطلق لازم يقطع. */
  const h = hang({ stream: true });
  h.wd.start();
  h.c.advance(NV_TURN_HARD_MS - 1);
  assert.deepEqual(h.events.filter((e) => e.startsWith('hard')), [], 'قطع قبل السقف');
  h.c.advance(1);
  assert.deepEqual(h.events.filter((e) => e.startsWith('hard')).length, 1, 'السقف المطلق ماقطعش الدور');
});

test('the real close code empties «بيفكر» and writes the reason', () => {
  /* بنشغّل nvTurnClose نفسها من الصفحة على فقاعة وهمية. */
  const classes = new Set(['bot', 'think']);
  const bubble = {
    textContent: 'بيفكر',
    classList: {
      remove: (c) => classes.delete(c),
      contains: (c) => classes.has(c),
      add: (c) => classes.add(c),
    },
  };
  let aborted = false;
  let busy = null;
  const sb = {
    console, Math, Number, String, Object,
    window: {}, turnGen: 1, CHATGEN: 1, nvTurnPrompt: 'طلب تجريبي', nvFailedTurnSave: () => {},
    __nvCtl: { abort: () => { aborted = true; } }, __nvFirstTimer: 7,
    tint: 1, thinking: bubble, NV_TURN_MAX_MS,
    clearInterval: () => {}, clearTimeout: () => {},
    novaSetBusy: (v) => { busy = v; },
    nvLog: () => {},
    nvTurnFailText: (why, maxMs, kept) => 'حاولت مرتين على كل مزود (كل محاولة لحد ' + Math.round(maxMs / 1000) + ' ثانية) وماوصلش رد. اللي منعها: ' + why + '.' + (kept ? ' محفوظ.' : ''),
  };
  vm.createContext(sb);
  vm.runInContext(varFnSource('nvTurnClose'), sb);
  vm.runInContext('nvTurnClose("الموديل المحلي واقف", true)', sb);
  assert.equal(classes.has('think'), false, '«بيفكر» لسه شغال');
  assert.match(String(bubble.textContent), /حاولت مرتين على كل مزود/, 'مفيش رسالة فشل: ' + bubble.textContent);
  assert.match(String(bubble.textContent), /الموديل المحلي واقف/, 'الرسالة من غير السبب');
  assert.equal(aborted, true, 'الطلب ماتلغاش');
  assert.equal(busy, false, 'التطبيق فضل مشغول');
  /* نداء تاني مابيكتبش فوق الرسالة */
  bubble.textContent = 'اتغير';
  vm.runInContext('nvTurnClose("تاني", false)', sb);
  assert.equal(bubble.textContent, 'اتغير', 'الإغلاق اتنفّذ مرتين');
});

test('the failure message states the reason and never asks him to send again', () => {
  const sb = logicSandbox();
  const t1 = sb.nvTurnFailText('__nvAbort__ مهلة الشبكة خلصت', NV_TURN_MAX_MS, true);
  assert.match(t1, /حاولت على |ماوصلش رد في/);
  assert.match(t1, /مهلة الشبكة خلصت/);
  assert.doesNotMatch(t1, /ابعت تاني|حاول تاني|جرّب تاني/, 'الرسالة بتطلب منه يعيد: ' + t1);
  const t2 = sb.nvTurnFailText('', NV_TURN_MAX_MS, false);
  assert.match(t2, /مفيش رد وصل في الوقت المحدد/, 'الرسالة من غير سبب مفهوم: ' + t2);
});

test('send() is wired to the watchdog and cannot leave «بيفكر» open on any exit', () => {
  assert.match(page, /window\.__nvTurnTimer=__nvWatch\.start\(\);/, 'المراقب مش متوصّل بالدور');
  const sendAt = page.indexOf('async function send(source){');
  const finAt = page.indexOf('}finally{try{if(window.__nvProviderAbort===__nvCtl)', sendAt);
  const fin = page.slice(finAt, finAt + 1200);
  assert.match(fin, /__nvWatch\.stop\(\)/, 'المراقب مش بيتوقف في نهاية الدور');
  assert.match(fin, /if\(turnGen===CHATGEN\)/, 'تنظيف الدور مش محمي بملكية الدور الحالي');
  assert.match(fin, /classList\.contains\('think'\)/, 'مفيش ضمانة أخيرة تقفل «بيفكر» على طريق خروج غريب');
  assert.match(fin, /nvTurnFailText\(/, 'الضمانة الأخيرة مابتكتبش السبب');
});

test('a local model that keeps writing tokens is not cut by the idle deadline', () => {
  /* الموديل المحلي بيرسم توكن ورا توكن من غير ما ينادي __nvStream. من غير تصفير السكون هنا،
     الدور كان بيتقطع وهو شغال فعلًا. */
  const at = page.indexOf('function offlineJob(');
  assert.ok(at > 0, 'offlineJob مش موجودة');
  /* ٣١ ديسمبر: الشريحة بقت لحد آخر الدالة بدل ٣٠٠٠ حرف — إضافة تنظيف وسوم التفكير في نفس
     الدالة كانت بتزحزح السطر بره الشريحة، والتست كان بيفشل على تغيير مش بيمسّه. */
  const body = page.slice(at, page.indexOf('function abandonJob(', at));
  assert.match(body, /if\(_tk>0\)\{window\.__nvLastByteAt=Date\.now\(\);\}/, 'التوكنز مابتصفّرش السكون');
});

test('the books walk never runs through the blocking bridge call', () => {
  /* askBooks بتستنى جوّه الجسر لحد ما المشي يخلص، والصفحة كلها بتتجمد معاها. */
  assert.doesNotMatch(page, /NovaBrain\.askBooks\(/, 'لسه فيه نداء بيجمّد الصفحة');
  assert.match(page, /await offlineJob\('books'/, 'المشي مش على مسار الـjob');
  const at = page.indexOf("if(!att&&bookAsked&&window.NovaBrain&&");
  assert.ok(at > 0, 'بلوك الكتب مش موجود');
  const head = page.slice(at, at + 160);
  assert.match(head, /NovaBrain\.jobStart&&NovaBrain\.jobPoll/, 'بلوك الكتب مش مشروط بجسر الـjob: ' + head);
});
