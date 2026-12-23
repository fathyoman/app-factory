/* project_task: المهمة بتتسجل فعلًا وبتترجع نتيجتها.
 * العطل الحقيقي (سجل فتحي، v48): nvProjAddTask/nvProjDoneTask بينادوا day() وهي معرّفة var جوه novaY،
 * فكل نداء كان بيرمي day is not defined.
 *
 *   node ai-agent/project-task.test.mjs
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

function fnSource(name){
  const at = page.indexOf('function ' + name + '(');
  if (at < 0) { return ''; }
  let i = page.indexOf('{', at), d = 0;
  for (; i < page.length; i++) { if (page[i] === '{') { d++; } else if (page[i] === '}') { d--; if (d === 0) { i++; break; } } }
  return page.slice(at, i);
}

const ctx = vm.createContext({ console, Date, Math, JSON, String, Number, Object });
vm.runInContext(fnSource('nvDayKey'), ctx);
vm.runInContext(fnSource('nvProjAddTask'), ctx);
vm.runInContext(fnSource('nvProjDoneTask'), ctx);

/* ١) مفتاح اليوم بصيغة صحيحة */
const k = vm.runInContext("nvDayKey(new Date(2026,11,23).getTime())", ctx);
check(/^\d{4}-\d{2}-\d{2}$/.test(k), 'nvDayKey بيرجّع YYYY-MM-DD (' + k + ')');

/* ٢) إضافة مهمة فعلًا */
const p = { tasks: [], log: [] };
const t = vm.runInContext('nvProjAddTask(__p,"راجع التقرير","المستخدم")', Object.assign(ctx, { __p: p }));
check(!!t && t.t === 'راجع التقرير', 'المهمة اترجعت بالاسم');
check(p.tasks.length === 1, 'والمهمة اتضافت للقائمة');
check(p.log.length === 1 && /^\d{4}-\d{2}-\d{2}$/.test(p.log[0].d), 'والسجل اتكتب بتاريخ صحيح');

/* ٣) إتمام مهمة */
const done = vm.runInContext('nvProjDoneTask(__p,1,"المستخدم")', Object.assign(ctx, { __p: p }));
check(!!done && done.done === true, 'المهمة اتقفلت');
check(p.tasks[0].done === true, 'والحالة اتسجلت في القائمة');

/* ٤) مفيش day() من غير تعريف في الدالتين */
const addSrc = fnSource('nvProjAddTask') + fnSource('nvProjDoneTask');
check(!/\bday\(\)/.test(addSrc), 'مفيش نداء لـday() من برّه نطاقها');
check(/nvDayKey\(\)/.test(addSrc), 'وبيستخدموا nvDayKey');
check(/var day=nvDayKey;/.test(page), 'والنسخ المحلية جوه novaY بقت على نفس الدالة');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
