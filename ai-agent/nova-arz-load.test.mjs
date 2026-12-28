/* The Egyptian voice has to load itself before it gives up.
 *
 * On 1310 Fathy's phone said "اتنزّل" in the voice row and "مش جاهز" on the line above it: the 27 MB
 * file was on the phone (have=true) and the engine was never loaded (ready=false). speakReply only
 * spoke when ready was already true, and nothing but a second tap on the row ever called ensure().
 * So the voice sat there downloaded and unused, and every reply fell to the phone voice without a word.
 *
 * What this file checks, by running the real speakReply:
 *   1) have && !ready  -> ensure() is called, and the reply is NOT handed to the phone voice yet;
 *   2) the engine comes up while we wait -> the same reply is spoken by tiny-voca;
 *   3) ensure() fails  -> the reason is said in the chat, then the phone voice speaks;
 *   4) ready already   -> no ensure(), spoken straight away;
 *   5) file not there  -> no ensure(), the phone voice as before.
 *
 *   node ai-agent/nova-arz-load.test.mjs
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
/* The page under test is the repo's own page by default; a published bundle's page is passed in as
   the first argument, so the shipped file is checked and not only the source. */
const pagePath = process.argv[2] || join(here, 'index.html');
const page = readFileSync(pagePath, 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

function fn(name) {
  const at = page.indexOf('function ' + name + '(');
  if (at < 0) { return null; }
  let depth = 0;
  const i = page.indexOf('{', at);
  for (let k = i; k < page.length; k++) {
    if (page[k] === '{') { depth++; }
    else if (page[k] === '}') { depth--; if (depth === 0) { return page.slice(at, k + 1); } }
  }
  return null;
}

const parts = ['speakReply', 'arzSt', 'nvArzActive', 'nvArzWhy', 'nvArzLoadThenSpeak'].map(fn);
check(parts.every((p) => p !== null), 'الدوال اللي المسار بيمر بيها موجودة في الصفحة');
const code = parts.join('\n');

function harness(state, onEnsure) {
  const calls = { ensure: 0, arz: [], phone: [], steps: [] };
  const timers = [];
  const box = {
    console, JSON, String, Number, Math, Date,
    setTimeout: (f) => { timers.push(f); return timers.length; },
    clearTimeout: () => {},
    addStep: (m) => calls.steps.push(String(m)),
    DG: { add() {} },
    Voice: { release() {} },
    vpk: () => 'ar',
    gkey: () => '',
    nbSkip: true,
    naturalOn: false,
    liveOn: false,
    setLiveState() {},
    engHold() {},
    nvVoiceStart() {},
    vsNotice() {},
    OFF: { on: false },
    GT: {},
    natFbOn: () => false,
    natReady: () => false,
    cloudVoice: () => '',
    gSpeak: () => Promise.resolve(),
    voiceBudget: (text) => Math.max(15000, 3000 + String(text || '').length * 220),
    Android: { speak: (t) => calls.phone.push(t), speakNatural: (t) => calls.phone.push(t) },
    NativeArz: {
      status: () => JSON.stringify(state.v),
      ensure: () => { calls.ensure++; if (onEnsure) { onEnsure(state); } },
      speak: (t) => calls.arz.push(t),
      report: () => 'rep',
    },
    speakWatch: null, ttsT: null, ttsOn: false, __nvArzWait: null,
  };
  box.window = box;
  vm.createContext(box);
  vm.runInContext(code, box);
  const drain = () => { for (let n = 0; n < 200 && timers.length; n++) { timers.shift()(); } };
  return { box, calls, drain };
}

const base = () => ({ shim: true, data: true, have: true, ready: false, unpacking: false, err: '', install: '', abi: 'arm64-v8a' });

/* 1) the file is there, the engine is not: ask for the load, do not fall through yet */
{
  const st = { v: base() };
  const h = harness(st);
  h.box.speakReply('نص طويل');
  check(h.calls.ensure === 1, 'have && !ready → speakReply نادى ensure() مرة واحدة (اللي كان ناقص)');
  check(h.calls.arz.length === 0 && h.calls.phone.length === 0, 'ومانطقش بصوت الموبايل ولا بالمصري وهو لسه مش محمّل');
  check(h.calls.steps.length === 0, 'وماقالش أي فشل — لسه بيستنى');

  /* 2) the engine comes up while we wait: the same reply is spoken by tiny-voca */
  st.v.ready = true;
  h.drain();
  check(h.calls.arz.length === 1 && h.calls.arz[0] === 'نص طويل', 'المحرك جه بعد الانتظار → نفس الرد اتنطق بالمصري');
  check(h.calls.phone.length === 0, 'ومنطقش بصوت الموبايل خالص في الحالة دي');
}

/* 3) the load fails: say the reason, then speak with the phone voice */
{
  const st = { v: base() };
  const h = harness(st, (s) => { s.v.err = 'java.lang.UnsatisfiedLinkError: libsherpa-onnx-jni.so'; });
  h.box.speakReply('نص تاني');
  h.drain();
  const said = h.calls.steps.join(' | ');
  check(/ما اشتغلش/.test(said), 'ensure() فشل → قال إن الصوت ما اشتغلش');
  check(/UnsatisfiedLinkError/.test(said), 'وقال السبب بالحرف من الجسر (err)');
  check(h.calls.phone.length === 1 && h.calls.phone[0] === 'نص تاني', 'وبعد كده نطق بصوت الموبايل بدل ما يسيبه يضيع');
}

/* 4) already ready: no load, straight to the engine */
{
  const st = { v: base() }; st.v.ready = true;
  const h = harness(st);
  h.box.speakReply('جاهز من الأول');
  check(h.calls.ensure === 0 && h.calls.arz.length === 1, 'ready من الأول → نطق فورًا من غير ensure()');
}

/* 5) the file is not on the phone: nothing to load, the phone voice as before */
{
  const st = { v: base() }; st.v.have = false; st.v.data = false;
  const h = harness(st);
  h.box.speakReply('مش منزّل');
  h.drain();
  check(h.calls.ensure === 0, 'مفيش ملف → مفيش ensure()');
  check(h.calls.phone.length === 1, 'وبيسقط على صوت الموبايل زي الأول');
}

/* 6) the auto load at boot: the same condition, quietly */
{
  const auto = fn('nvArzAutoLoad');
  check(auto !== null, 'nvArzAutoLoad موجودة');
  const st = { v: base() };
  const h = harness(st);
  const called = vm.runInContext('(' + auto + ')()', h.box);
  check(called === true && h.calls.ensure === 1, 'عند الفتح: have && !ready → بيبدأ ensure() في الخلفية');
  const st2 = { v: base() }; st2.v.ready = true;
  const h2 = harness(st2);
  check(vm.runInContext('(' + auto + ')()', h2.box) === false, 'ولو المحرك شغال أصلًا، مابيعملش حاجة');
}

/* 7) the reason has to be readable, not squeezed into the row's narrow column, and copyable */
{
  const vl = fn('vlRender');
  check(vl !== null, 'vlRender موجودة');
  check(/آخر سبب: '\+nvArzWhy/.test(vl || ''), 'الصف بيعرض آخر سبب بالحرف تحت الصوت');
  check(/انسخ التقرير/.test(vl || '') && /copyTxt\('arz status: '/.test(vl || ''), 'وفيه زرار بينسخ تقرير الجسر');
  const afterRow = (vl || '').slice((vl || '').indexOf('p.appendChild(r)'));
  check(/p\.appendChild\(_bw\)/.test(afterRow), 'والسطر بيتحط في البانل بعرض الشاشة، مش جوّه الصف الضيق');
}

/* 8) the default speaking speed is one step slower, and a speed the user chose is left alone */
{
  const fnDef = fn('nvArzSpeedDefault');
  check(fnDef !== null, 'nvArzSpeedDefault موجودة');
  check(/return 0\.8;/.test(fn('arzSpeedCur') || ''), 'الافتراضي في الواجهة بقى 0.8');
  const run = (stored, cur) => {
    const sets = [];
    const box = {
      console, Number, Math, JSON,
      localStorage: { getItem: (k) => (k === 'arzSpeed' ? stored : null) },
      NativeArz: { speed: () => cur, setSpeed: (v) => sets.push(v) },
    };
    box.window = box;
    vm.createContext(box);
    vm.runInContext(fnDef, box);
    const changed = vm.runInContext('nvArzSpeedDefault()', box);
    return { changed, sets };
  };
  const a = run(null, 0.9);
  check(a.changed === true && a.sets.length === 1 && a.sets[0] === 0.8, 'مفيش اختيار محفوظ → الافتراضي بيتحول 0.8');
  const b = run('0.9', 0.9);
  check(b.changed === false && b.sets.length === 0, 'والمستخدم اللي ظبّط السرعة بنفسه ما بيتغيّرش');
  const c = run(null, 0.8);
  check(c.changed === false && c.sets.length === 0, 'ولو هي 0.8 أصلًا مفيش نداء زيادة');
}

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
