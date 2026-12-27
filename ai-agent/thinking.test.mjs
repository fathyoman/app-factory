/* تستات التفكير: خطة قبل التنفيذ، سقف للبدائل عند الفشل، وتحقق قبل كلمة «تم».
 * التشغيل: node ai-agent/thinking.test.mjs */
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const page = join(here, 'index.html');

const stub = `
import { readFileSync } from 'node:fs';
globalThis.window = globalThis;
const PAGE = readFileSync(${JSON.stringify(page)}, 'utf8');
const A = '/* ===== التفكير:';
const B = 'async function runTool(name,args,opts){';
const i = PAGE.indexOf(A), j = PAGE.indexOf(B, i);
if (i < 0 || j < 0) { console.log('FAIL: the thinking block is not in the page'); process.exit(1); }
const steps = [];
globalThis.addStep = t => { steps.push(String(t)); return { textContent: '' }; };
/* ٢٧ ديسمبر: الكتلة بقت أوسع شوية (الغلاف اتحط جواها)، فمحتاج ستامبات للـDOM. */
globalThis.window.addEventListener = () => {};
globalThis.window.removeEventListener = () => {};
globalThis.document = { addEventListener: () => {}, hidden: false, getElementById: () => null };
globalThis.STEP_LABELS = {
  search_web: a => 'بيدور في الإنترنت عن: ' + (a.query || ''),
  save_note: a => 'بيحفظ ملاحظة: ' + (a.text || ''),
};
/* ٢٧ ديسمبر: الغلاف ({ok,code,text}) لازم يكون محمّل — failCap بقت بتقرا code. */
const __ci = PAGE.indexOf('var NV_TOOL_CODES=');
const __ni = PAGE.indexOf('function nvToolNorm(');
let __d = 0, __end = -1;
for (let k = PAGE.indexOf('{', __ni); k < PAGE.length; k++) {
  if (PAGE[k] === '{') __d++;
  else if (PAGE[k] === '}') { __d--; if (__d === 0) { __end = k + 1; break; } }
}
(0, eval)(PAGE.slice(__ci, __end));
(0, eval)(PAGE.slice(i, j));
const pass = m => { console.log('PASS: ' + m); process.exit(0); };
const fail = m => { console.log('FAIL: ' + m); process.exit(1); };
const sleep = ms => new Promise(r => setTimeout(r, ms));
`;

const tests = {
  t1_plan_line_before_two_steps: `
    const calls = [
      { functionCall: { name: 'search_web', args: { query: 'أسعار' } } },
      { functionCall: { name: 'save_note', args: { text: 'النتيجة' } } },
    ];
    thinkReset();
    const plan = planFor(calls);
    if (!plan) return fail('no plan for a two-step task');
    if (!/^1\\)/.test(plan) || !/2\\)/.test(plan)) return fail('the plan is not numbered: ' + plan);
    if (!steps.some(s => s.indexOf('الخطة') === 0)) return fail('the plan was not shown: ' + JSON.stringify(steps));
    pass('two steps get one numbered plan line first');`,

  t2_single_step_has_no_plan: `
    thinkReset(); steps.length = 0;
    const plan = planFor([{ functionCall: { name: 'search_web', args: { query: 'x' } } }]);
    if (plan) return fail('a single step got a plan: ' + plan);
    if (steps.length) return fail('a single step printed something: ' + JSON.stringify(steps));
    pass('one step runs without a plan line');`,

  t3_failure_tries_once_then_stops: `
    thinkReset();
    const first = failCap('search_web', nvToolFail('tool_error', 'فشل الاتصال'));
    if (first) return fail('stopped on the first failure');
    if (!steps.some(s => /بجرّب طريقة تانية/.test(s))) return fail('no alternative line: ' + JSON.stringify(steps));
    const second = failCap('search_web', nvToolFail('tool_error', 'فشل الاتصال'));
    if (!second) return fail('did not stop on the second failure');
    if (!/وقفت/.test(second)) return fail('the stop line is not honest: ' + second);
    pass('one alternative, then an honest stop instead of a loop');`,

  t4_success_clears_the_cap: `
    thinkReset();
    failCap('search_web', nvToolFail('tool_error', 'فشل'));
    failCap('search_web', 'النتيجة تمام');
    const again = failCap('search_web', nvToolFail('tool_error', 'فشل'));
    if (again) return fail('the cap did not reset after a success');
    pass('a success resets the failure count');`,

  t5_done_is_not_claimed_on_failure: `
    thinkReset();
    failCap('save_note', nvToolFail('tool_error', 'فشل'));
    failCap('save_note', nvToolFail('tool_error', 'فشل'));
    const line = doneLine('');
    /* ٢٧ ديسمبر: سطر الحقيقة بقى «مش تم: الأداة — السبب»، والرد الفاضي مابيقولش «تم». */
    if (!/مش تم/.test(line)) return fail('an empty reply after failures claimed success: ' + line);
    if ((line.match(/مش تم/g) || []).length !== 1) return fail('the same failing tool is repeated: ' + line);
    thinkReset();
    const ok = doneLine('');
    if (/فشلت/.test(ok)) return fail('a clean run reported a failure: ' + ok);
    if (doneLine('كلام الموديل') !== 'كلام الموديل') return fail('the model reply was replaced');
    pass('«تم» is only said when nothing failed, and a real reply is kept');`,

  t6_both_paths_use_it: `
    const src = PAGE;
    const plans = (src.match(/planFor\\(calls\\);/g) || []).length;
    if (plans < 2) return fail('the plan is only wired in ' + plans + ' provider path(s)');
    /* ٢٧ ديسمبر: الحارس بقى على reply نفسه (nvTruthFirst) في المسارين وفي الرسم. */
    const dones = (src.match(/reply:nvTruthFirst\\(reply\\)/g) || []).length;
    if (dones < 2) return fail('the verified done-line is only in ' + dones + ' path(s)');
    if (src.indexOf('var _final=nvTruthFirst(reply);') < 0) return fail('the UI still shows a bare (تم)');
    if (!/taskReset\\(\\);\\s*\\n\\s*thinkReset\\(\\);/.test(src)) return fail('the per-message reset is missing');
    pass('Gemini and OpenAI paths both plan, both verify, and one reset per message');`,

  /* ٢٧ ديسمبر (الأب): القاعدة في الفقاعة لازم تتقرا من العلم اللي المُركّب حطه، مش من صياغة النص.
     الاختبار بيكسرها: نص فيه «مش تم» من غير علم لازم ياخد «خطأ: »، وصياغة جديدة مع علم ماتخدهاش. */
  t7_bubble_reads_the_flag_not_the_wording: `
    const plain = nvErrLine('حاجة غلط حصلت');
    if (plain.indexOf('خطأ: ') !== 0) return fail('a plain error lost its prefix: ' + plain);
    const lookalike = nvErrLine('مش تم: أداة — سبب.');
    if (lookalike.indexOf('خطأ: ') !== 0) return fail('the prefix is decided by matching text: ' + lookalike);
    const composed = { __nvHadTruth: true, message: 'ما اتعملش: أداة — سبب.' };
    if (nvErrLine(composed) !== 'ما اتعملش: أداة — سبب.') return fail('a composed truth line was rewritten: ' + nvErrLine(composed));
    const imageFail = { ok: false, err: 'مفيش اتصال' };
    if (nvErrLine(imageFail).indexOf('خطأ: ') !== 0) return fail('an image failure lost its prefix: ' + nvErrLine(imageFail));
    thinkReset();
    const e2 = nvErrWithTruth('أي كلام');
    if (e2.__nvHadTruth) return fail('an error was flagged with no truth line');
    failCap('search_web', nvToolFail('tool_error', 'فشل الاتصال'));
    const e1 = nvErrWithTruth('أي كلام');
    if (!e1.__nvHadTruth) return fail('the composer did not flag the error it composed');
    if (nvErrLine(e1).indexOf('خطأ: ') === 0) return fail('the flag was ignored and the prefix came back: ' + nvErrLine(e1));
    pass('the bubble reads the flag, not the wording');`,

  /* ٢٧ ديسمبر (الأب): تحت سطر الحقيقة مفيش كلام موديل. رده اتكتب قبل ما يشوف الفشل،
     فوجوده معناه فقاعة بتناقض نفسها («مش تم» وبعدها «ظبطت المنبه»). */
  t8_model_text_is_dropped_on_failure: `
    thinkReset();
    failCap('schedule_reminder', nvToolFail('tool_error', 'مقدرتش أظبط المنبه'));
    const lying = doneLine('تمام يا فتحي، ظبطت المنبه وهيصحّيك ٩ الصبح.');
    if (/ظبطت المنبه/.test(lying)) return fail('the model lie survived under the truth line: ' + lying);
    if (!/^مش تم:/.test(lying)) return fail('the truth line is not first: ' + lying);
    const ui = nvTruthFirst('المنبه اتظبط، بس ممكن يتأخر دقيقة.');
    if (/اتظبط/.test(ui)) return fail('the UI kept the model text: ' + ui);
    if (!/^مش تم:/.test(ui)) return fail('the UI lost the truth line: ' + ui);
    thinkReset();
    if (doneLine('كلام عادي') !== 'كلام عادي') return fail('a clean reply was dropped');
    pass('a failed tool leaves the truth line alone');`,

  /* ٢٧ ديسمبر (الأب): «لو ٣ أدوات فشلت، لازم يكون فيه ٣ سطور». اللي وقفنا قبلها كمان بتاخد سطر. */
  t9_every_tool_gets_a_line: `
    thinkReset();
    failCap('a_tool', nvToolFail('tool_error', 'فشل'));
    failCap('b_tool', nvToolFail('tool_error', 'فشل'));
    THINK.notRun.push('send_telegram');
    const out = nvTruthFirst('');
    const lines = out.split('\\n').filter(Boolean);
    if (lines.length !== 3) return fail('three tools did not get three lines: ' + out);
    if (!/ماتنفّذش: send_telegram/.test(out)) return fail('the tool that never ran is missing: ' + out);
    pass('every tool that did not do its job has a line');`,
};

let bad = 0;
for (const [name, body] of Object.entries(tests)) {
  const src = stub + `
(async () => {
${body}
})();
await sleep(4000); fail('timeout');`;
  try {
    const out = execFileSync(process.execPath, ['--input-type=module', '-e', src], { stdio: 'pipe', timeout: 15000 });
    process.stdout.write('[' + name + '] ' + out.toString());
  } catch (e) {
    bad++;
    const o = e.stdout?.toString() || '';
    process.stdout.write('[' + name + '] ' + o);
    if (!o.length) console.log('FAIL ' + name + ': ' + e.message);
  }
}
console.log(bad ? ('FAILURES: ' + bad) : 'ALL PASS');
process.exit(bad ? 1 : 0);
