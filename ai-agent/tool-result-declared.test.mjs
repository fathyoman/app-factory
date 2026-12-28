/* تست إعلان نتيجة الأداة: الأداة اللي نتيجتها الناجحة نص بترجع نجاح معلن، مش «نص خام».
 * التشغيل:  node ai-agent/tool-result-declared.test.mjs
 *
 * اللي بيتأكد منه فعليًا: recall وlist_notes بيرجّعوا غلاف نجاح من نفس الفرع، وباقي الأدوات اللي
 * نتيجتها نص عادي متصنّفة نجاح بالاسم — فالموديل مايشوفش «رجعت نص من غير ما تعلن نتيجتها» على شغل
 * ناجح. اللي مابيتأكدش منه: إن محتوى الذاكرة أو الملاحظات صح — ده على الموبايل.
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

/* ---------- recall وlist_notes: الغلاف من نفس الفرع ---------- */
const recall = sliceBraced("if(name==='recall'){");
const notes = sliceBraced("if(name==='list_notes'){");
if (!recall || !notes) { bad('فرع recall أو list_notes مش موجود'); process.exit(1); }
if (!recall.includes('return nvToolOk(')) { bad('recall لسه بيرجع نص خام'); } else ok('recall بيرجع غلاف نجاح');
if (!notes.includes('return nvToolOk(')) { bad('list_notes لسه بيرجع نص خام'); } else ok('list_notes بيرجع غلاف نجاح');

/* ---------- التصنيف بالاسم للأدوات اللي نتيجتها نص ---------- */
const wrapStart = PAGE.indexOf('var NV_TOOL_CODES=');
const wrapEnd = PAGE.indexOf('function nvToolWire(');
const sandbox = { console };
sandbox.window = sandbox;
vm.createContext(sandbox);
vm.runInContext(PAGE.slice(wrapStart, wrapEnd) + '\nthis.__c=nvToolClassify;', sandbox);
const classify = sandbox.__c;

const shouldBeOk = ['list_notes', 'asset_list', 'list_apps', 'monte_carlo', 'muhasaba',
  'see_toggle', 'fill_form', 'apply_update', 'download_model', 'download_library'];
for (const name of shouldBeOk) {
  const r = classify(name, 'نتيجة نص عادية');
  if (!r || r.ok !== true) { bad(name + ': النص الخام لسه مش نجاح معلن (' + (r && r.code) + ')'); }
}
if (!failed) ok(shouldBeOk.length + ' أداة نتيجتها نص → نجاح معلن');

/* الحفظ لا ينجح لمجرد أن الأداة أعادت كلامًا؛ النجاح لازم يخرج بغلاف صريح من مسار الكتابة. */
for (const name of ['save_note', 'fact_add']) {
  const raw = classify(name, 'اتحفظت');
  if (!raw || raw.ok !== false || raw.code !== 'tool_error') bad(name + ': النص الخام اتصنف نجاح');
  else ok(name + ': النص الخام غير الموثق → فشل معلن');
}
const noteBranch = sliceBraced("if(name==='save_note'){");
const factBranch = sliceBraced("if(name==='fact_add'){");
if (!noteBranch.includes('return nvToolOk(') || !noteBranch.includes('localStorage.getItem(\'aiNotes\')')) bad('save_note لا يثبت القراءة العكسية');
else ok('save_note يعلن النجاح بعد قراءة عكسية');
if (!factBranch.includes('return nvToolOk(')) bad('fact_add لا يعلن النجاح بغلاف صريح');
else ok('fact_add يعلن النجاح بغلاف صريح');

/* أداة مش متصنّفة لسه بتفشل صريح، مش «لا نجاح ولا فشل» */
const unk = classify('some_new_tool', 'نص');
if (!unk || unk.ok !== false || unk.code !== 'tool_error') { bad('أداة مش متصنّفة مابقتش فشل معلن'); }
else ok('أداة مش متصنّفة → فشل معلن بالكود');

/* المدخل الناقص يفضل bad_args */
const args = classify('stats_summary', 'محتاج رقم');
if (!args || args.code !== 'bad_args') { bad('stats_summary مابقاش bad_args'); } else ok('أداة محتاجة مدخل → bad_args');

if (failed) { console.log('\n' + failed + ' FAILED'); process.exit(1); }
console.log('\nكل تستات إعلان نتيجة الأداة عدّت');
