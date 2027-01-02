/* The two things Nova has to be able to answer about herself, and the tests that keep them true.
 *
 * 1) The permissions screen. Fathy asked whether everything was open and Nova said "no difference".
 *    The screen does make a difference: a blocked tool does not run at all, and an allowed one still
 *    asks at the moment it acts. If that description is missing from the prompt, the model answers
 *    from its own guess, so the test drives the real capBlock() and reads what comes out.
 *
 * 2) What is new in this version. Every build has to be something Nova can describe, with how to try
 *    each item. The test fails when the version that shipped has no entries.
 *
 *   node ai-agent/nova-notes.test.mjs
 */
import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

/* ---- pull the pieces capBlock() needs out of the page and run them ------------------------- */
function sliceVar(name) {
  const at = page.indexOf('var ' + name + '=');
  if (at < 0) { throw new Error('no var ' + name); }
  const open = page.indexOf('=', at) + 1;
  const openCh = page[open];
  if (openCh !== '[' && openCh !== '{') { throw new Error('var ' + name + ' is not a literal'); }
  const closeCh = openCh === '[' ? ']' : '}';
  let depth = 0;
  for (let i = open; i < page.length; i++) {
    if (page[i] === openCh) { depth++; }
    else if (page[i] === closeCh) { depth--; if (depth === 0) { return page.slice(at, i + 1) + ';'; } }
  }
  throw new Error('unbalanced ' + name);
}
function sliceFn(name) {
  const at = page.indexOf('function ' + name + '(');
  if (at < 0) { throw new Error('no function ' + name); }
  let i = page.indexOf('{', at);
  let depth = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return page.slice(at, i);
}

const code = [
  sliceVar('CAP_GROUPS'),
  sliceVar('CAP_MISSING'),
  sliceVar('NOVA_NOTES_ALIAS'),
  sliceFn('fmtVer'),
  sliceVar('NOVA_NOTES'),
  sliceFn('capGroupLine'),
  sliceFn('NV_PERM_BLOCKED'),
  sliceFn('capPermLine'),
  sliceFn('voiceBlock'),
  sliceFn('selfProfile'),
  sliceFn('selfProfileBlock'),
  sliceFn('novaVersionCode'),
  sliceFn('notesBlock'),
  sliceFn('honestyBlock'),
  sliceFn('capBlock'),
].join('\n');

/* The bridge is a global in the page (window.Android, reachable as bare Android), so both exist here. */
const android = { appVersion: () => 1284 };
const box = { window: { Android: android }, Android: android, console };
vm.createContext(box);
vm.runInContext(code, box);

const block = vm.runInContext('capBlock()', box);

/* ---- 0) the honesty rules: the same failure the permissions answer came from ---------------- */
const rules = vm.runInContext('honestyBlock()', box);
check(/ممنوع تقول إنك عملت حاجة/.test(rules), 'قاعدة: ممنوع تدّعي تنفيذ حاجة ماحصلتش');
check(/من غير نتيجة أداة حقيقية/.test(rules), 'وبتربط التنفيذ بنتيجة أداة حقيقية');
check(/قول «مش عارفة»/.test(rules), 'وقاعدة: تقول مش عارفة بدل التخمين');
check(/ممنوع تخترع رقم أو معلومة أو نتيجة أو مصدر/.test(rules), 'وقاعدة: ممنوع اختراع رقم/معلومة/نتيجة/مصدر');
check(/من وصف متحقق في البرومبت/.test(rules), 'وأسئلة التطبيق بتتجاوب من وصف متحقق أو أداة');
check(block.indexOf(rules) > 0, 'والقواعد دي فعلًا جوه البرومبت اللي بيتبعت للموديل');
check(rules.split('\n').length >= 5, 'القاعدة مش سطر ضعيف: أربع بنود صريحة');

/* ---- 1) the permissions screen is described, correctly ----------------------------------- */
check(/الأدوات والصلاحيات/.test(block), 'وصف شاشة الأدوات والصلاحيات موجود في البرومبت');
check(/مسموحة افتراضيًا/.test(block), 'وبيقول إن الأدوات مسموحة افتراضيًا');
check(/مابيتنفذش خالص/.test(block), 'وبيقول إن الممنوع مابيتنفذش خالص');
check(/بيطلب موافقته وقت التنفيذ/.test(block), 'وبيقول إن المسموح لسه بيطلب موافقة وقت التنفيذ');
check(/ومتقولش «مافيش فرق»/.test(block), 'وبيمنع صراحةً الرد الغلط اللي فتحي سمعه');
check(/الممنوع منها: 0/.test(block), 'وبيقول عدد الممنوع دلوقتي من الحالة الحقيقية مش من التخمين');

/* ٢٧ ديسمبر: الحكم على السلوك، مش على نص الكود.
   الممنوع ما بيتنفذش خالص، وبيرجع غلاف بكود denied، وجملته هي نفس الجملة اللي في البرومبت.
   الاختبار بينادي runTool الحقيقية في صندوق فيه الجسم مرصود: لو الجسم اتنادى، الاختبار بيفشل. */
const toolBox = { console, String, Object, JSON, Error, window: {} };
toolBox.globalThis = toolBox;
vm.createContext(toolBox);
vm.runInContext(
  page.slice(page.indexOf('var NV_TOOL_CODES='), page.indexOf('function nvToolOutcomeOf(')) + '\n'
  + sliceFn('NV_PERM_BLOCKED') + '\n' + 'async ' + sliceFn('runTool') + '\n'
  + 'var __ranCount=0;var __blocks={open_app:true};\n'
  + 'var nvPermIsBlocked=function(n){return !!__blocks[n];};var nvRecord=function(){};var nvLog=function(){};\n'
  + 'var runToolCore=function(){__ranCount++;return "الجسم اتنادى";};\n'
  + 'globalThis.__t=runTool;globalThis.__ran=function(){return __ranCount;};globalThis.__msg=NV_PERM_BLOCKED;',
  toolBox);
const blockedOut = await toolBox.__t('open_app', {});
check(blockedOut && blockedOut.code === 'denied', 'الأداة الممنوعة بترجع غلاف بكود denied مش نص خام');
check(blockedOut && blockedOut.ok === false, 'والغلاف بيقول ok:false مش نجاح');
check(toolBox.__ran() === 0, 'والأداة الممنوعة ما اتنفذتش خالص — الجسم ما اتناداش');
check(block.indexOf('ممنوعة من عندك') > 0, 'رسالة المنع موجودة في الوصف');
check(String(blockedOut) === toolBox.__msg('open_app'),
  'والجملة اللي بترجعها الأداة هي نفس جملة NV_PERM_BLOCKED مش نسخة تانية');
check(block.indexOf(String(blockedOut).replace('open_app', '<اسم الأداة>')) > 0,
  'والجملة اللي في الوصف هي نفس الجملة اللي بتوصل للموديل عن الأداة');

/* ---- 1b) the audio path, described from the live list and not from memory --------------- */
check(/مسار الصوت في التطبيق/.test(block), 'وصف مسار الصوت موجود في البرومبت');
check(/فلتر الهدير تحت 20 هرتز/.test(block), 'الفلتر مذكور باسمه الحقيقي');
check(/ممنوع تقترح إعداد صوت مش في القايمة دي/.test(block), 'مفيش قاعدة بتمنع اقتراح إعداد مش موجود');
check(!/سرعة النطق/.test(block) || /مش موجودة/.test(block), 'البرومبت بيقدّم «سرعة النطق» كأنها موجودة');

/* ---- 2) the release notes ----------------------------------------------------------------- */
check(/إيه الجديد في النسخة 1284/.test(block), 'بنود النسخة الحالية بتوصل للبرومبت');
check(/جرّبها كده:/.test(block), 'وكل بند معاه إزاي يجرّبه');
/* تعليم الأب (٢٦ ديسمبر): البلوك نص للمستخدم، مش تعليمات للموديل. */
{
  /* البلوك كله فيه طبقات برومبت (مسموح فيها تعليمات للموديل)؛ اللي بيتقال للمستخدم هو بنود النسخة. */
  const notesPart = block.slice(block.indexOf('إيه الجديد في النسخة'));
  check(notesPart.length > 0, 'بنود النسخة موجودة في البلوك');
  check(!/لو سألك|قولها لو|قوله يجرّبها/.test(notesPart), 'بنود النسخة نص للمستخدم مش تعليمات للموديل');
}

const notes = vm.runInContext('NOVA_NOTES', box);
const versions = Object.keys(notes).map(Number).sort((a, b) => a - b);
check(versions.length > 0, 'في قايمة ملاحظات: ' + versions.join(', '));
for (const v of versions) {
  const items = notes[v] || [];
  check(items.length > 0, 'النسخة ' + v + ' لها بنود (' + items.length + ')');
  check(items.every((i) => i.t && i.try), 'وكل بند في ' + v + ' معاه عنوان وإزاي يجرّبه');
}

/* The version that actually shipped must have notes: that is the loop that keeps this honest.
   It is read from ota/ota.json first, because that file is in the repository, so CI sees it. The tag
   alone was not enough: 1300 was published with no entry in this list and nothing failed, because a
   CI checkout has no tags to describe. */
let latest = 0;
let latestFrom = '';
try {
  const ota = JSON.parse(readFileSync(join(here, '..', 'ota', 'ota.json'), 'utf8'));
  if (Number(ota.base) > 0) { latest = Number(ota.base); latestFrom = 'ota/ota.json'; }
} catch (e) { /* no ota file in this checkout: the tag below is the fallback */ }
if (!latest) {
  try {
    const tag = execFileSync('git', ['describe', '--tags', '--abbrev=0'], { cwd: join(here, '..'), encoding: 'utf8' }).trim();
    const m = tag.match(/nova-(\d+)/);
    if (m) { latest = Number(m[1]); latestFrom = 'آخر tag'; }
  } catch (e) { /* no tags either: the check below says so instead of passing silently */ }
}
if (latest > 0) {
  /* 1308 اتصدر من المفتاح 1307 (بيلد مدمج)، فبنوده بتتقرا من المفتاح اللي بيشاور عليه. */
  const alias = vm.runInContext('NOVA_NOTES_ALIAS', box) || {};
  check(!!(notes[latest] || notes[alias[latest]]), 'النسخة اللي اتصدرت (' + latest + ' من ' + latestFrom + ') لها بنود في القايمة');
} else {
  console.log('SKIP: مفيش ota.json ولا tag في الشيك أوت ده، فمش قادر أتأكد من آخر نسخة اتصدرت');
}

/* an unknown version must say so rather than invent items */
const android2 = { appVersion: () => 9999 };
const box2 = { window: { Android: android2 }, Android: android2, console };
vm.createContext(box2);
vm.runInContext(code, box2);
const unknown = vm.runInContext('notesBlock()', box2);
check(/مش مسجلة/.test(unknown) && !/يجرّبها كده/.test(unknown),
  'نسخة مش مسجلة → بيقول إنه مش متأكد ومبيخترعش بنود');


/* البنود بتكبر بس: أي نسخة اتكتبت في الجدول لازم تفضل موجودة بعد أي باتش.
 * الباتش اللي شال ١٤٧٥ و١٤٧٦ عدّى من غير ما حد ياخد باله، والتست ده هو اللي يمسكه. */
{
  const baselinePath = join(here, 'nova-notes-versions.json');
  const baseline = JSON.parse(readFileSync(baselinePath, 'utf8')).versions;
  const table = sliceVar('NOVA_NOTES');
  const sandbox = { };
  vm.createContext(sandbox);
  vm.runInContext('var NOVA_NOTES=' + table.replace(/^var NOVA_NOTES=/, ''), sandbox);
  const notes = sandbox.NOVA_NOTES || {};
  for (const v of baseline) {
    const items = notes[v];
    check(Array.isArray(items) && items.length > 0, 'النسخة ' + v + ' لسه في جدول البنود (البنود بتكبر بس)');
    if (Array.isArray(items)) {
      check(items.every((it) => it && it.t && it.try), 'وكل بند في ' + v + ' لسه معاه عنوان وإزاي يجرّبه');
    }
  }
}


/* والاتجاه التاني: مدخل في NOVA_NOTES لنسخة مش في قايمة المنشور بيكسر كمان.
 * ١٤٧٧ اتكتب في الجدول لنسخة عمرها ما اتنشرت (البناء طلع ١٤٧٨)، والجدول كان بيقول تاريخ مش حقيقي. */
{
  const baseline = JSON.parse(readFileSync(join(here, 'nova-notes-versions.json'), 'utf8')).versions.map(Number);
  const table = sliceVar('NOVA_NOTES');
  const sandbox = { };
  vm.createContext(sandbox);
  vm.runInContext('var NOVA_NOTES=' + table.replace(/^var NOVA_NOTES=/, ''), sandbox);
  const notes = sandbox.NOVA_NOTES || {};
  const extra = Object.keys(notes).map(Number).filter((v) => !baseline.includes(v));
  check(extra.length === 0, 'مفيش مدخل بنود لنسخة لسه ماتنشرتش: ' + (extra.length ? extra.join(', ') : 'تمام'));
}

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
