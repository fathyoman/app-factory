/* تست حارس اسم الأداة: الموديل ماينفّذش أداة مش معروضة عليه، ولا أداة مش موجودة.
 * التشغيل:  node ai-agent/tool-name-guard.test.mjs
 *
 * اللي بيتأكد منه فعليًا: قرار الحارس نفسه (اسم مش موجود / اسم مش في قايمة الدور)، وإن localAnswer
 * بيرفض الطلب ويرجّعه للموديل بدل ما ينفّذه، وإن runTool بيستدعي الحارس قبل أي تنفيذ.
 * اللي مابيتأكدش منه: اختيار الموديل المحلي نفسه للأداة — ده محتاج جهاز وموديل.
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');

let failed = 0;
const ok = m => console.log('PASS: ' + m);
const bad = m => { failed++; console.log('FAIL: ' + m); };

function sliceBraced(startMarker) {
  const i = PAGE.indexOf(startMarker);
  if (i < 0) return '';
  let depth = 0, started = false;
  for (let p = PAGE.indexOf('{', i); p < PAGE.length; p++) {
    if (PAGE[p] === '{') { depth++; started = true; }
    else if (PAGE[p] === '}') { depth--; if (started && depth === 0) return PAGE.slice(i, p + 1); }
  }
  return '';
}

/* ---------- الأدوات المعلنة نفسها، من الصفحة ---------- */
const tStart = PAGE.indexOf('var TOOLS=[{function_declarations:[');
if (tStart < 0) { bad('TOOLS مش في الصفحة'); process.exit(1); }
const tEnd = PAGE.indexOf('\n];', tStart);
const TOOLS_SRC = PAGE.slice(tStart, tEnd + 3);

const wrapStart = PAGE.indexOf('var NV_TOOL_CODES=');
const wrapEnd = PAGE.indexOf('function nvToolWire(');
const constLine = (PAGE.split('\n').filter(l => l.indexOf('var NV_LOCAL_ONLY_TOOLS=') === 0)[0] || '');
const guardSrc = constLine + '\n' + sliceBraced('function nvKnownToolNames(){') + '\n' + sliceBraced('function nvToolNameGuard(name,opts){');
if (!guardSrc.trim() || guardSrc.indexOf('nvToolNameGuard') < 0) { bad('حارس الاسم مش في الصفحة'); process.exit(1); }

const sandbox = {};
sandbox.window = sandbox;
sandbox.console = console;
vm.createContext(sandbox);
vm.runInContext(TOOLS_SRC + '\n' + PAGE.slice(wrapStart, wrapEnd) + '\n' + guardSrc +
  '\nthis.__g={nvToolNameGuard,nvKnownToolNames,TOOLS};', sandbox);
const { nvToolNameGuard, nvKnownToolNames } = sandbox.__g;

const declared = (sandbox.__g.TOOLS[0].function_declarations || []).map(f => f.name);
if (declared.indexOf('open_url') < 0) { bad('open_url مش معلنة — التست مش بيقيس الحالة اللي اتشافت'); }
else ok('open_url معلنة للموديل (' + declared.length + ' أداة)');

/* ---------- اسم مش موجود أصلًا ---------- */
const unknown = nvToolNameGuard('readFile', {});
if (!unknown || unknown.ok !== false || unknown.code !== 'not_found') { bad('اسم مش موجود ماترفضش: ' + JSON.stringify(unknown && unknown.code)); }
else ok('اسم مش موجود → not_found');

/* ---------- اسم موجود بس مش في قايمة الدور ---------- */
sandbox.__nvTurnAllowed = ['recall', 'list_notes', 'capabilities'];
const notOffered = nvToolNameGuard('open_url', { fromModel: true });
if (!notOffered || notOffered.ok !== false || notOffered.code !== 'bad_args') { bad('أداة مش في القايمة ماترفضتش'); }
else if (!String(notOffered.text).includes('list_notes')) { bad('الرفض ماجابش أسماء المتاح'); }
else ok('أداة مش معروضة → رفض بالمُتاح');

/* ---------- اسم في القايمة ---------- */
if (nvToolNameGuard('recall', { fromModel: true }) !== null) { bad('أداة معروضة اترفضت'); }
else ok('أداة معروضة → بتعدي');

/* ---------- مش من الموديل: القايمة مش حاكم ---------- */
if (nvToolNameGuard('open_url', {}) !== null) { bad('نداء داخلي لأداة موجودة اترفض'); }
else ok('نداء داخلي لأداة موجودة → بيعدي');

/* ---------- الحالات الخاصة ---------- */
if (nvToolNameGuard('', {}) === null) { bad('اسم فاضي عدّى'); } else ok('اسم فاضي → رفض');
if (nvToolNameGuard('comp_logic_1', { fromModel: true }) !== null) { bad('أداة منطق مركّب اترفضت'); }
else ok('comp_* → ليها سجلها، مش حارس القايمة');
if (nvToolNameGuard('volume', {}) !== null) { bad('volume (بتتنفذ ومش معلنة) اترفضت'); }
else ok('volume → معروفة رغم إنها مش معلنة');
const known = nvKnownToolNames();
if (!known.capabilities || !known.read_file) { bad('الأدوات المعلنة مش داخلة في المعروف'); }
else ok('المعروف = المعلنة + اللي بتتنفذ من غير عرض');

/* ---------- localAnswer: بيرفض قبل ما ينفّذ ---------- */
const localSrc = sliceBraced('async function localAnswer(lsys,text){');
if (!localSrc) { bad('localAnswer مش في الصفحة'); process.exit(1); }

function runLocal(asked, allowed) {
  const calls = [];
  const asks = [];
  const box = { console };
  box.window = box;
  box.__nvTurnAllowed = allowed;
  box.__nvPrevTools = [];
  box.nvToolRoute = () => ({ names: allowed, intent: 'x', score: 0, weak: false });
  box.brainB = () => ({ jobStart: 1, jobPoll: 1 });
  box.localBudget = () => 1000;
  box.nvDefineToolLocal = async () => 'defined';
  box.nvComposeRunLocal = async () => 'composed';
  box.runTool = async (name, args, opts) => { calls.push({ name, opts }); return { ok: true, code: 'ok', text: 'ran ' + name }; };
  box.nvToolFail = (code, text) => ({ ok: false, code, text: String(text) });
  box.nvToolOk = (text) => ({ ok: true, code: 'ok', text: String(text) });
  box.offlineJob = async (kind, sys, text) => {
    asks.push(text);
    const first = asks.length === 1;
    return first
      ? { ok: true, unknown: false, text: '{"tool":"' + asked + '","args":{}}' }
      : { ok: true, unknown: false, text: 'مش عارف، محتاج أداة تانية' };
  };
  vm.createContext(box);
  /* NV_LOCAL_ONLY_TOOLS معرّفة في الصفحة تحت localAnswer، والـvar بيتهوّس فبيشتغل في الصفحة.
     هنا بنقطّع الدالة لوحدها، فلازم نعرّفها معاها وإلا الرفض بيرمي ReferenceError بدل ما يرد. */
  const src = constLine + '\n' + 'const offlineJob=this.offlineJob, brainB=this.brainB, localBudget=this.localBudget, runTool=this.runTool,' +
    ' nvDefineToolLocal=this.nvDefineToolLocal, nvComposeRunLocal=this.nvComposeRunLocal, nvToolRoute=this.nvToolRoute,' +
    ' nvToolFail=this.nvToolFail, nvToolOk=this.nvToolOk;' +
    localSrc + '\nthis.__r=localAnswer;';
  vm.runInContext(src, box);
  return box.__r('sys', 'افتح اللينك ده واقراه').then((res) => ({ res, calls, asks }));
}

const notOfferedRun = await runLocal('open_url', ['recall', 'list_notes']);
if (notOfferedRun.calls.length !== 0) { bad('localAnswer نفّذ أداة مش في القايمة: ' + JSON.stringify(notOfferedRun.calls)); }
else if (notOfferedRun.asks.length < 2) { bad('localAnswer مارجّعش الطلب للموديل بأسماء المتاح'); }
else if (!notOfferedRun.asks[1].includes('مش متاحة')) { bad('الرد للموديل ماقلش إن الأداة مش متاحة'); }
else ok('localAnswer → مفيش تنفيذ، والطلب رجع للموديل بالمتاح');

const offeredRun = await runLocal('recall', ['recall', 'list_notes']);
if (offeredRun.calls.length !== 1) { bad('localAnswer مانفّذش أداة معروضة'); }
else if (offeredRun.calls[0].name !== 'recall') { bad('localAnswer نفّذ اسم غلط'); }
else if (!offeredRun.calls[0].opts || offeredRun.calls[0].opts.fromModel !== true) { bad('localAnswer مابعتش fromModel — حارس runTool مش هيشتغل'); }
else ok('localAnswer → أداة معروضة بتتنفذ ومعاها fromModel');

/* ---------- runTool بيحرس قبل أي تنفيذ ---------- */
const runToolSrc = sliceBraced('async function runTool(name,args,opts){');
if (!runToolSrc) { bad('runTool مش في الصفحة'); }
else if (runToolSrc.indexOf('nvToolNameGuard(name,opts)') < 0) { bad('runTool مابيستدعيش الحارس'); }
else if (runToolSrc.indexOf('nvToolNameGuard') > runToolSrc.indexOf('runToolCore')) { bad('الحارس متأخر عن التنفيذ'); }
else ok('runTool → الحارس قبل runToolCore');

if (failed) { console.log('\n' + failed + ' FAILED'); process.exit(1); }
console.log('\nكل تستات حارس اسم الأداة عدّت');
