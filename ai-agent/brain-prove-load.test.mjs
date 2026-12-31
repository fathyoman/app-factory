/* بطاقة الموديل: الزرار بيحمّل الأول ويقول المرحلة، مش «مش بيرد».
 *   node ai-agent/brain-prove-load.test.mjs
 *
 * السبب: التحميل بيحصل جوه أول سؤال، فالضغط على «جرّب» قبل ما يخلص كان بيرجع «مشغول» ويطلع
 * للمستخدم كأن الموديل مش شغال. الفحص ده بيثبت تلات حالات: منزّل ومش محمّل، بيحمّل دلوقتي، وفشل.
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

function fnSource(name) {
  const at = page.indexOf('function ' + name + '(');
  if (at < 0) { return ''; }
  let i = page.indexOf('{', at), d = 0;
  for (; i < page.length; i++) { if (page[i] === '{') { d++; } else if (page[i] === '}') { d--; if (d === 0) { i++; break; } } }
  return page.slice(at, i);
}

function run(statusSeq, loadReply) {
  const calls = [];
  const seq = statusSeq.slice();
  const sb = {
    console, JSON, String, Number, Object, Date, Math,
    window: {},
    setTimeout: (f) => { calls.push('tick'); },
    catMsg: (id, m) => calls.push('msg:' + m),
    catRefresh: () => calls.push('refresh'),
    personaLead: () => '',
    /* ٣١ ديسمبر: nvCatProve بقى بينادي البرومبت المحلي المختصر زي باقي المسارات المحلية. */
    nvLocalShortLead: () => 'إنت نوفا، مساعدة فتحي على موبايله.',
    nvLocalShortSys: () => 'إنت نوفا، مساعدة فتحي على موبايله.',
    localBudget: () => ({}),
    offlineJob: () => { calls.push('ask'); return Promise.resolve({ ok: true, text: 'أه' }); },
    brainB: () => ({
      statusJson: () => JSON.stringify(seq.length > 1 ? seq.shift() : seq[0]),
      loadTest: () => { calls.push('load'); return JSON.stringify(loadReply || {}); },
      jobStart: () => '{}', jobPoll: () => '{}',
    }),
  };
  vm.createContext(sb);
  for (const f of ['nvCatProve', 'nvProveWait']) {
    const src = fnSource(f);
    check(src.length > 0, 'الدالة ' + f + ' موجودة');
    vm.runInContext(src, sb);
  }
  sb.nvCatProve('qwen3-5-0-8b');
  return calls;
}

/* ١) منزّل، مش محمّل: يبدأ تحميل ويعرض «بيتحمّل» — ومابيسألش لسه. */
let calls = run([{ state: 'NOT_LOADED', engine: 'NOT_LOADED', engineReady: false, fileBytes: 532517120, loadingMs: 0 }],
                { started: true, ramFits: true });
check(calls.includes('load'), 'الزرار بيبدأ تحميل المحرك');
check(calls.some((c) => c.indexOf('msg:بيتحمّل') === 0), 'الرسالة بتقول إنه بيتحمّل');
check(!calls.includes('ask'), 'مابيسألش الموديل وهو لسه بيتحمّل');
check(calls.includes('tick'), 'بيعيد القراية كل ثانية (عدّاد ظاهر)');

/* ٢) المحرك خلص تحميل: بيكمّل الاختبار فعلًا. */
calls = run([
  { state: 'LOADING', engine: 'LOADING', engineReady: false, fileBytes: 532517120, loadingMs: 9000 },
  { state: 'LOADING', engine: 'READY', engineReady: true, fileBytes: 532517120, loadingMs: 12000 },
], { started: false, why: 'already_loading' });
check(calls.some((c) => c.indexOf('msg:المحرك جاهز') === 0), 'لما يبقى جاهز بيقول إنه بيجرّب');
check(calls.includes('ask'), 'وبعدها بيسأل الموديل فعلًا');

/* ٣) التحميل فشل: السبب من المحرك، مش «مش بيرد». */
calls = run([{ state: 'NOT_LOADED', engine: 'ERROR', engineReady: false, fileBytes: 532517120, lastError: 'ram' }], {});
check(calls.some((c) => c.indexOf('msg:التحميل فشل: ram') === 0), 'فشل التحميل بيقول السبب الحرفي');
check(!calls.includes('ask'), 'ومابيسألش بعد فشل التحميل');

/* ٤) التحميل عدّى دقيقتين: سقف، ورسالة تقول الحقيقة بدل انتظار مفتوح. */
calls = run([{ state: 'NOT_LOADED', engine: 'LOADING', engineReady: false, fileBytes: 532517120, loadingMs: 121000 }], { started: false, why: 'already_loading' });
check(calls.some((c) => c.indexOf('msg:التحميل واخد وقت أكتر من الطبيعي') === 0), 'التحميل اللي عدّى دقيقتين بيقول اقفل وافتح');
check(!calls.includes('ask'), 'ومابيسألش الموديل بعد ما التحميل علّق');

if (failed) { console.log('\n' + failed + ' فحص فشل'); process.exit(1); }
console.log('\nكل الفحوص نجحت');
