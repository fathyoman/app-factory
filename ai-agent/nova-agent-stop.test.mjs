/* «وقف» في التحكم في الموبايل: لازم يفتح القفل حتى لو الطبقة الأصلية ماردّتش.
 * اللي مابيتأكدش منه: سلوك الخدمة الأصلية نفسها — ده محتاج جهاز.
 * التشغيل: node ai-agent/nova-agent-stop.test.mjs */
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

function fn(src, name) {
  const start = src.indexOf('function ' + name + '(');
  if (start < 0) { return null; }
  const end = src.indexOf('\n}', start);
  return end < 0 ? null : src.slice(start, end + 2);
}
const body = fn(page, 'agStop');
check(!!body, 'agStop موجودة');
check(/AG\.on=false/.test(body || ''), '«وقف» بيفتح قفل المهمة');
check(/DG\.add\('agent','stop'\)/.test(body || ''), 'وبيسجّل الوقفة في التشخيص');
check(/Android\.agentStop/.test(body || ''), 'وبيبلغ الطبقة الأصلية تقف');

/* سلوكيًا: قفل مفتوح + جسر بيرمي استثناء → القفل بيتفتح برضه */
const sandbox = { AG: { on: true }, dg: [], note: '' };
const run = new Function('window', 'Android', 'AG', 'DG', 'agNote', body + '\nreturn agStop;');
const stop = run({}, { agentStop: () => { throw new Error('dead'); } }, sandbox.AG,
  { add: (k, v) => sandbox.dg.push(k + ':' + v) }, (t) => { sandbox.note = t; });
stop();
check(sandbox.AG.on === false, 'لو الجسر رمى استثناء القفل بيتفتح');
check(sandbox.note === 'وقفت.', 'والمستخدم بيشوف «وقفت.»');
check(sandbox.dg.length === 1, 'وسطر تشخيص واحد: ' + JSON.stringify(sandbox.dg));

/* ---- نهاية المهمة: خطأ بيبان كخطأ، مش «خلصت من غير رد» ---- */
const doneIdx = page.indexOf('window.__onAgentDone=function');
const doneEnd = page.indexOf('\n};', doneIdx);
const doneBody = doneIdx < 0 || doneEnd < 0 ? null : page.slice(doneIdx, doneEnd + 3);
check(!!doneBody, '__onAgentDone موجودة');
{
  const msgs = [];
  const win = {};
  const run = new Function('window', 'AG', 'addMsg', 'DB', 'HIST', 'agNote', 'DG', 'JSON', doneBody + '\nreturn window.__onAgentDone;');
  const f = run(win, { on: true }, (who, t) => msgs.push(t), { add: () => {} }, [],
    () => {}, { add: () => {} }, JSON);
  f(JSON.stringify({ error: 'خدمة إمكانية الوصول مقفولة' }));
  check(msgs.some((m) => /وقفت/.test(m) && /إمكانية الوصول/.test(m)), 'الخطأ بيظهر كخطأ: ' + JSON.stringify(msgs));
  check(!msgs.some((m) => /خلصت من غير رد/.test(m)), 'ومابيقولش «خلصت» لما فيه خطأ');
  const msgs2 = [];
  const f2 = run({}, { on: true }, (who, t) => msgs2.push(t), { add: () => {} }, [], () => {}, { add: () => {} }, JSON);
  f2(JSON.stringify({}));
  /* ٢٧ ديسمبر: الرسالة القديمة «خلصت من غير رد.» كانت بتوهم إن المهمة خلصت. بقت تقول الحقيقة،
     والفحص بقى إن مفيش ادّعاء نجاح بدل ما يثبّت النص القديم. */
  check(msgs2.some((m) => /من غير نص/.test(m)), 'ومن غير خطأ ولا نص، مفيش نص بيقول الحقيقة');
  check(!msgs2.some((m) => /خلصت من غير رد/.test(m)), 'لسه بيقول «خلصت من غير رد»');
  check(/__agLastStep=''/.test(doneBody), 'ونهاية المهمة بتصفّر آخر خطوة عشان المهمة الجاية تبتدي صح');
}

/* ---- الموافقة على المهمة بتقول شرط القائمة المسموحة قبل ما يبدأ ---- */
const taskIdx = page.indexOf('async function runPhoneTask');
const taskSrc = taskIdx < 0 ? '' : page.slice(taskIdx, taskIdx + 1200);
check(/تحكم نوفا/.test(taskSrc) && /مسموح/.test(taskSrc), 'نص الموافقة بيقول شرط التطبيق المسموح');
check(/الفلوس والباسوردات ممنوعة/.test(taskSrc), 'ولسه بيقول ممنوع الفلوس والباسوردات');

/* ---- خطوات المهمة: مفيش تكرار حرف بحرف، ومفيش خطوات بعد الوقف ---- */
const stepIdx = page.indexOf('window.__onAgentStep=function');
const stepEnd = page.indexOf('\n};', stepIdx);
const stepBody = stepIdx < 0 ? '' : page.slice(stepIdx, stepEnd + 3);
check(!!stepBody, '__onAgentStep موجودة');
{
  const shown = [];
  const win = {};
  const run = new Function('window', 'addStep', 'DG', 'JSON', stepBody + '\nreturn window.__onAgentStep;');
  const f = run(win, (t) => shown.push(t), { add: () => {} }, JSON);
  f(JSON.stringify({ step: 'بيدوس على بحث' }));
  f(JSON.stringify({ step: 'بيدوس على بحث' }));
  check(shown.length === 1, 'الخطوة المتكررة مابتتعرضش مرتين: ' + shown.length);
  f(JSON.stringify({ step: 'بيكتب' }));
  check(shown.length === 2, 'والخطوة الجديدة بتتعرض');
  win.__agStopAt = Date.now();
  f(JSON.stringify({ step: 'بيدوس تاني' }));
  check(shown.length === 2, 'وبعد الوقف مفيش خطوات جديدة بتتعرض: ' + shown.length);
}

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
