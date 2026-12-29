/* الأداتين لازم يوصلوا للموديل فعلًا — مش بس موجودين كدوال في الصفحة.
 *
 * المشكلة اللي التست ده بيقفلها: على 1323 نوفا قالت «connect_phone و phone_control مش في
 * قائمة الأدوات المتاحة». السبب إن التوجيه بالنية (NV_ROUTE_GROUPS) كان لسه بيبعت
 * phone_task و open_app بس، فالأداتين مكانوش في اللي الموديل بيشوفه أصلًا.
 *
 *   node ai-agent/control-route.test.mjs
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failures++; console.log('FAIL: ' + m); } };

function varArray(name) {
  const at = page.indexOf('var ' + name + '=');
  if (at < 0) { throw new Error('no var ' + name); }
  let i = page.indexOf('=', at) + 1;
  const open = page[i];
  const close = open === '[' ? ']' : '}';
  let depth = 0;
  for (let j = i; j < page.length; j++) {
    if (page[j] === open) { depth++; }
    else if (page[j] === close) { depth--; if (depth === 0) { return page.slice(i, j + 1); } }
  }
  throw new Error('unbalanced ' + name);
}
function fn(from, to) {
  const a = page.indexOf('function ' + from + '(');
  const b = page.indexOf('function ' + to + '(');
  if (a < 0 || b < 0 || b <= a) { throw new Error('no ' + from + '..' + to); }
  return page.slice(a, b);
}

const route = new Function(
  'var NV_ROUTE_ALWAYS=' + varArray('NV_ROUTE_ALWAYS') + ';' +
  'var NV_ROUTE_CAP=' + (/var NV_ROUTE_CAP=(\d+);/.exec(page)[1]) + ';' +
  'var NV_ROUTE_GROUPS=' + varArray('NV_ROUTE_GROUPS') + ';' +
  'var NV_ROUTE_GENERAL=' + varArray('NV_ROUTE_GENERAL') + ';' +
  'var TOOLS=' + varArray('TOOLS') + ';' +
  'var window={};\n' +
  fn('nvRouteNorm', 'nvRouteHit') + '\n' + fn('nvRouteHit', 'nvRoutePick') + '\n' +
  fn('nvRoutePick', 'nvToolRoute') + '\n' + fn('nvToolRoute', 'nvNotComposeName') + '\n' +
  fn('nvNotComposeName', 'nvToolDecls') + '\n' + fn('nvToolDecls', 'nvToolCount') + '\n' +
  'return {route:nvToolRoute, decls:nvToolDecls};'
)();

/* ---- ١) الإعلان موجود في TOOLS ---- */
const declared = new Set(route.decls([{ role: 'user', text: 'وصّل نوفا بالموبايل' }])[0].function_declarations.map((d) => d.name));
check(declared.has('connect_phone'), 'connect_phone فعلًا في قايمة الأدوات اللي بتتبعت للموديل');
check(declared.has('phone_control'), 'phone_control فعلًا في القايمة');

/* ---- ٢) كلام فتحي بيوصلهم ---- */
const cases = [
  ['وصّل نوفا بالموبايل', 'connect_phone'],
  ['اربط التصحيح اللاسلكي', 'connect_phone'],
  ['اقرن الموبايل', 'connect_phone'],
  ['شغل التصحيح اللاسلكي', 'phone_control'],
  ['افتح خيارات المطور', 'phone_control'],
  ['وريني القدرات', 'capabilities']
];
for (const [q, want] of cases) {
  const r = route.route(q, []);
  check(r.names.includes(want), '«' + q + '» بتوصل لـ' + want + ' (النية: ' + r.intent + ')');
  check(r.names.length <= Number(/var NV_ROUTE_CAP=(\d+);/.exec(page)[1]), '«' + q + '» شايفة ' + r.names.length + ' أداة (فوق السقف)');
}

/* طلبات اللمس والكتابة والتمرير لازم تشوف phone_task حتى لو مفيش اسم تطبيق. */
/* كلمة «اكتب» لوحدها مش كفاية: كتابة كود أو مذكرة ماينفعش تتفسر كلمس شاشة. */
const codeRequest = route.route('اكتبلي كود جافاسكريبت يحسب المتوسط', []);
check(!codeRequest.names.includes('phone_task'), 'طلب كتابة كود لا يتوجّه للتحكم في الهاتف');
const noteRequest = route.route('اكتبلي مذكرة عن المشروع', []);
check(!noteRequest.names.includes('phone_task'), 'طلب كتابة مذكرة لا يتوجّه للتحكم في الهاتف');

for (const q of ['اضغط على زر البحث', 'اكتب اسم الشخص في الخانة', 'مرر الشاشة لتحت', 'اختار أول نتيجة', 'افتح واتساب وبعدها افتح المحادثة']) {
  const r = route.route(q, []);
  check(r.names.includes('phone_task'), '«' + q + '» بتعرض phone_task');
  const sent = new Set(route.decls([{ role: 'user', text: q }])[0].function_declarations.map((d) => d.name));
  check(sent.has('phone_task'), '«' + q + '» بتبعت تعريف phone_task للموديل فعلًا');
}

/* ---- ٣) الأدوات القديمة لسه موجودة (مفيش حاجة اتشالت) ---- */
const old = route.route('افتح تطبيق الكاميرا', []);
check(old.names.includes('open_app') || old.names.includes('take_photo'), 'فتح التطبيقات لسه شغال');
/* phone_task لازم تفضل في مجموعة واحدة على الأقل — الجملة نفسها ممكن تتوجّه لنية تانية،
   والمهم إنها لسه متاحة للموديل ومش اتشالت في التوسيع. */
const inSomeGroup = /tools:\[[^\]]*'phone_task'/.test(JSON.stringify(varArray('NV_ROUTE_GROUPS')));
check(inSomeGroup, 'phone_task لسه في مجموعات التوجيه');
check(route.route('وصّل نوفا بالموبايل', []).names.includes('phone_task'), 'والمجموعة الجديدة نفسها فيها phone_task كطريق قديم');

console.log(failures ? 'FAILURES: ' + failures : 'كل التستات نجحت');
process.exit(failures ? 1 : 0);
