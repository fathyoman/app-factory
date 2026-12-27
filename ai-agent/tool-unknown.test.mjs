/* G-02: أداة مش موجودة مش نجاح.
 *
 * قبل الإصلاح: `runToolCoreBody` كانت بتنده `runToolInner`، والـfallback في آخرها بيرجّع نص
 * «أداة غير معروفة: X». `nvToolOutcomeOf` بتحسب أي نص غير فاضي `ok`، و`TASKLEDGER` (لأن
 * `gateKind` بترجّع `compensatable`) بتسجّلها «اتعملت خلاص» — يعني أداة مش موجودة كانت
 * بتتسجل ناجحة، وتمنع المحاولة التانية بعد ما الاسم يتصلّح في نفس المهمة.
 *
 *   node ai-agent/tool-unknown.test.mjs [page.html]
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const pagePath = process.argv[2] || join(here, 'index.html');
const page = readFileSync(pagePath, 'utf8');
console.log('الصفحة اللي بتتفحص: ' + pagePath);

let failures = 0;
const check = (c, m) => { if (c) console.log('PASS: ' + m); else { failures++; console.log('FAIL: ' + m); } };

function fn(name) {
  const at0 = page.indexOf('function ' + name + '(');
  if (at0 < 0) return null;
  /* الدالة async، والكلمة قبلها جزء منها. من غيرها vm بيرمي «await in non-async». */
  const at = at0 >= 6 && page.slice(at0 - 6, at0) === 'async ' ? at0 - 6 : at0;
  const i = page.indexOf('{', at);
  let depth = 0;
  for (let k = i; k < page.length; k++) {
    if (page[k] === '{') depth++;
    else if (page[k] === '}') { depth--; if (depth === 0) return page.slice(at, k + 1); }
  }
  return null;
}

/* v180 قسّمت runToolCore لجسم منفصل: الحارس والمهلة في runToolCore، والليدجر والتنفيذ في
   runToolCoreBody. فحص الاسم لازم يبقى في الجسم، قبل أي كتابة ليدجر. */
const core = fn('runToolCoreBody');
check(core !== null, 'runToolCoreBody موجودة');

/* ١. الفحص قبل الليدجر، مش بعده. */
if (core) {
  const guardAt = core.indexOf('_knownTool');
  const ledgerAt = core.indexOf('TASKLEDGER[_lk]=true');
  check(guardAt > -1, 'فحص الاسم موجود في runToolCoreBody');
  check(ledgerAt > -1, 'كتابة الليدجر لسه موجودة للمسار العادي');
  check(guardAt > -1 && ledgerAt > -1 && guardAt < ledgerAt, 'الفحص بيحصل قبل ما الليدجر يتكتب');
  check(/unknown_tool/.test(core), 'التسجيل بيقول unknown_tool');
  check(/أداة غير معروفة/.test(core), 'الرد للموديل صريح: «أداة غير معروفة»');
  check(/THINK\.failed/.test(core), 'الأداة المرفوضة بتظهر في سطر «الخطوات دي فشلت» (THINK.failed)');
}

/* ٢. سلوك فعلي: الاسم الغلط مايتسجلش نجاح ومايدخلش الليدجر. */
if (core) {
  const calls = { records: [], notes: [], gates: [], inner: 0 };
  const sandbox = {
    console,
    Date,
    JSON,
    window: { TOOLS: [{ function_declarations: [{ name: 'clock' }] }] },
    TOOLS: [{ function_declarations: [{ name: 'clock' }] }],
    TASKLEDGER: {},
    GATEKIND: {},
    GATECHECK: {},
    DRYSIDE: {},
    DRYREAD: {},
    NVContract: null,
    gateKind: () => 'compensatable',
    ledgerKey: (n, a) => n + ':' + JSON.stringify(a || {}),
    dryOn: () => false,
    nvRecord: (name, args, out, meta) => calls.records.push({ name, out, meta }),
    nvToolbookNote: (name, out, code) => calls.notes.push({ name, out, code }),
    gateNote: (name, kind, ok, why) => calls.gates.push({ name, kind, ok, why }),
    gateSnap: () => ({}),
    gateRestore: () => true,
    gateBroken: () => '',
    nvToolOutcomeOf: (out) => (out === undefined || out === null ? { outcome: 'fail', code: 'not_found' } : { outcome: 'ok', code: '' }),
    runToolInner: async () => { calls.inner++; return 'should not run'; },
    nvLog: () => {},
  };
  sandbox.globalThis = sandbox;
  const ctx = vm.createContext(sandbox);
  const run = vm.runInContext('(' + core + ')', ctx);
  const out = await run('tool_that_does_not_exist', {}, {});
  check(calls.inner === 0, 'الأداة المجهولة مااتنفذتش');
  check(Object.keys(sandbox.TASKLEDGER).length === 0, 'الأداة المجهولة مااتحطتش في ليدجر المهمة');
  check(calls.notes.some((n) => n.out === 'fail' && n.code === 'unknown_tool'), 'سجل الأدوات بيقول fail/unknown_tool');
  check(calls.records.some((r) => r.meta && r.meta.code === 'unknown_tool'), 'سجل التشغيل بيقول unknown_tool');
  check(typeof out === 'string' && out.includes('أداة غير معروفة'), 'الرد النهائي بيقول «أداة غير معروفة»');
}

/* ٣. الأداة المعروفة لسه بتعدّي للتنفيذ. */
if (core) {
  const calls = { inner: 0 };
  const sandbox = {
    console, Date, JSON,
    window: { TOOLS: [{ function_declarations: [{ name: 'clock' }] }] },
    TOOLS: [{ function_declarations: [{ name: 'clock' }] }],
    TASKLEDGER: {}, GATEKIND: {}, GATECHECK: {}, DRYSIDE: {}, DRYREAD: {}, NVContract: null,
    gateKind: () => 'read',
    ledgerKey: (n, a) => n + ':' + JSON.stringify(a || {}),
    dryOn: () => false,
    nvRecord: () => {}, nvToolbookNote: () => {}, gateNote: () => {},
    gateSnap: () => ({}), gateRestore: () => true, gateBroken: () => '',
    nvToolOutcomeOf: () => ({ outcome: 'ok', code: '' }),
    runToolInner: async () => { calls.inner++; return '12:00'; },
    /* v180: الجسم بيرجّع عبر nvToolNorm — استبناها لهوية عشان نقيس التنفيذ نفسه. */
    nvToolNorm: (v) => v,
    nvToolOk: (t) => t, nvToolFail: (c, t) => t, nvToolClassify: (n, r) => r,
    nvLog: () => {},
  };
  sandbox.globalThis = sandbox;
  const ctx = vm.createContext(sandbox);
  const run = vm.runInContext('(' + core + ')', ctx);
  const out = await run('clock', {}, {});
  check(calls.inner === 1, 'الأداة المعروفة بتتنفذ');
  check(out === '12:00', 'نتيجة الأداة المعروفة بتوصل زي ما هي');
}

console.log(failures ? ('FAILURES: ' + failures) : 'ALL PASS');
process.exit(failures ? 1 : 0);
