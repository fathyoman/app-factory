/* تست فتح تطبيق بالاسم وقراءة ملف من الموبايل.
 * التشغيل:  node ai-agent/app-and-file.test.mjs
 *
 * اللي بيتأكد منه فعليًا: قرار الصفحة — بالاسم ولا بالباكدج، والفشل بيقول إيه، وإيه اللي بيوصل
 * للموديل من قراءة الملف. وإن الأجزاء موصولة في الطبقة الأصلية (مطابق الأسماء، قائمة التطبيقات،
 * الجسر، منتقي الملفات، فرع النتيجة).
 * اللي مابيتأكدش منه: إن المطابقة بتختار التطبيق الصح على موبايل فتحي، وإن أندرويد هيدّي وصول
 * لكل الملفات — دول محتاجين جهاز.
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');
const JAVA = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');
const CMDS = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/engine/ArabicCommands.kt'), 'utf8');
const ROUTER = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/ArabicRouter.kt'), 'utf8');

let failed = 0;
const ok = m => console.log('PASS: ' + m);
const bad = m => { failed++; console.log('FAIL: ' + m); };

/* ---------- open_app: the decision, lifted out of runToolInner as it is written ---------- */
const oStart = PAGE.indexOf("if(name==='open_app'&&Android.openApp){");
if (oStart < 0) { bad('the open_app branch is not in the page'); process.exit(1); }
let depth = 0, oEnd = -1;
for (let p = PAGE.indexOf('{', oStart); p < PAGE.length; p++) {
  const c = PAGE[p];
  if (c === '{') depth++;
  else if (c === '}') { depth--; if (depth === 0) { oEnd = p + 1; break; } }
}
if (oEnd < 0) { bad('the open_app branch does not close'); process.exit(1); }
const openCode = PAGE.slice(oStart, oEnd);
/* ٢٧ ديسمبر: الغلاف ({ok,code,text}) لازم يكون محمّل قبل أي eval/Function لسlices من الصفحة. */
const __ENV = (() => {
  const ci = PAGE.indexOf('var NV_TOOL_CODES=');
  const ni = PAGE.indexOf('function nvToolNorm(');
  let d = 0, end = -1;
  for (let k = PAGE.indexOf('{', ni); k < PAGE.length; k++) {
    if (PAGE[k] === '{') d++;
    else if (PAGE[k] === '}') { d--; if (d === 0) { end = k + 1; break; } }
  }
  return PAGE.slice(ci, end);
})();
(0, eval)(__ENV);
const openWith = (Android, args) => new Function('name', 'args', 'Android', __ENV + '\n' + openCode + '\nreturn null;')('open_app', args, Android);

{
  let opened = null;
  const out = openWith({ openApp: p => { opened = p; }, findApp: () => JSON.stringify({ ok: true, pkg: 'com.whatsapp', label: 'واتساب' }) }, { name: 'واتس' });
  if (opened !== 'com.whatsapp') { bad('a resolved name did not open the package: ' + opened); }
  else { ok('a name resolves and opens the right package'); }
  if (out.indexOf('مفيش تطبيق') === 0) { bad('a successful resolve is reported as a failure'); } else { ok('a successful resolve is not a failure'); }
  if (out.indexOf('مش تأكيد') < 0) { bad('the result claims the app opened'); } else { ok('the result does not claim the app opened'); }
}
{
  let opened = null;
  const out = openWith({ openApp: p => { opened = p; }, findApp: () => JSON.stringify({ ok: false, why: 'مفيش تطبيق متسطب اسمه قريب من «واتساب٢»', suggestions: ['واتساب|com.whatsapp', 'واتساب بزنس|com.whatsapp.w4b'] }) }, { name: 'واتساب٢' });
  if (opened !== null) { bad('an unresolved name still opened something: ' + opened); }
  else if (out.indexOf('مفيش تطبيق') !== 0) { bad('an unresolved name is not the fixed failure shape: ' + out); }
  else if (out.indexOf('com.whatsapp') < 0) { bad('the closest names are not handed to the model'); }
  else if (out.indexOf('ما تخترعش') < 0) { bad('the failure does not forbid inventing a package'); }
  else { ok('an unresolved name returns the fixed shape with the closest installed names'); }
}
{
  const out = openWith({ openApp: () => {} }, { name: 'واتس' });
  if (out.indexOf('مفيش تطبيق') !== 0) { bad('an old build without findApp is not reported honestly: ' + out); } else { ok('an old build without findApp says so'); }
}
{
  let opened = null;
  const out = openWith({ openApp: p => { opened = p; }, findApp: () => '{"ok":false}' }, { package_name: 'com.google.android.youtube' });
  if (opened !== 'com.google.android.youtube') { bad('an explicit package no longer opens'); } else { ok('an explicit package still opens without a lookup'); }
}
{
  const out = openWith({ openApp: () => {} }, {});
  if (out.indexOf('مفيش تطبيق') !== 0) { bad('an empty request is not refused: ' + out); } else { ok('an empty request is refused with the fixed shape'); }
}

/* ---------- read_file: the page half ---------- */
const A = '/* ===== قراءة ملف من الموبايل =====';
const B = '/* ===== نهاية قراءة الملف ===== */';
const i = PAGE.indexOf(A), j = PAGE.indexOf(B);
if (i < 0 || j < 0) { bad('the read_file block is not in the page'); process.exit(1); }
globalThis.window = globalThis;


(0, eval)(PAGE.slice(i, j));

{
  globalThis.Android = { pickFile: () => '{"ok":true}', readFile: () => '{"ok":true,"name":"notes.txt","chars":11,"text":"hello world"}' };
  setTimeout(() => { if (globalThis.__onPickedFile) globalThis.__onPickedFile('{"ok":true,"name":"notes.txt","chars":11,"text":"hello world"}'); }, 5);
  const out = await globalThis.nvReadFile('');
  if (out.indexOf('notes.txt') < 0 || out.indexOf('hello world') < 0) { bad('a picked file does not reach the model: ' + out); } else { ok('a picked file is handed back with its name and text'); }
}
{
  globalThis.NV_PICK_WAIT = 40;
  globalThis.Android = { pickFile: () => '{"ok":true}', readFile: () => '{}' };
  const out = await globalThis.nvReadFile('');
  if (out.indexOf('مفيش قراءة ملف') !== 0) { bad('a cancelled picker is not the fixed shape: ' + out); }
  else if (out.indexOf('محدش اختار') < 0) { bad('a cancelled picker does not say nobody picked: ' + out); }
  else { ok('a cancelled picker is reported: ' + out.slice(0, 60)); }
}
{
  globalThis.Android = { readFile: () => JSON.stringify({ ok: false, can: false, why: 'التطبيق مش عنده وصول لكل الملفات', hint: 'اسمح «الوصول لكل الملفات»' }) };
  const out = await globalThis.nvReadFile('/storage/emulated/0/Download/x.txt');
  if (out.indexOf('مفيش قراءة ملف') !== 0) { bad('a refused path is not the fixed shape: ' + out); }
  else if (out.indexOf('الوصول لكل الملفات') < 0) { bad('the refusal does not name the switch to turn on'); }
  else { ok('a refused path names the permission to grant'); }
}
{
  globalThis.Android = { readFile: () => '{"ok":false,"why":"الملف ده مش نص (فيه بيانات ثنائية)"}' };
  const out = await globalThis.nvReadFile('/storage/emulated/0/Download/a.pdf');
  if (out.indexOf('مش نص') < 0) { bad('a binary refusal is not passed through: ' + out); } else { ok('a binary file is refused by name'); }
}
{
  globalThis.Android = null;
  const out = await globalThis.nvReadFile('x');
  if (out.indexOf('مفيش قراءة ملف') !== 0) { bad('no bridge is not reported: ' + out); } else { ok('no bridge is reported'); }
}

/* ---------- the native half: reuse, wiring, and the honest switch ---------- */
[['the app matcher is reused', JAVA, 'ArabicParser.INSTANCE.matchApp'],
 ['the installed apps come from the router', JAVA, 'ArabicRouter.INSTANCE.appsFor'],
 ['the candidate list exists', CMDS, 'fun appCandidates('],
 ['the router exposes its app list', ROUTER, 'fun appsFor(ctx: Context)'],
 ['the findApp bridge exists', JAVA, '@JavascriptInterface public String findApp('],
 ['the readFile bridge exists', JAVA, '@JavascriptInterface public String readFile('],
 ['the picker bridge exists', JAVA, '@JavascriptInterface public String pickFile('],
 ['all-files access is checked, not assumed', JAVA, 'Environment.isExternalStorageManager()'],
 ['the picker result comes back to the page', JAVA, 'window.__onPickedFile && window.__onPickedFile('],
 ['the picker has its own request code', JAVA, 'private static final int READ_FILE_REQUEST'],
 ['the read passes the gate', JAVA, 'NovaGate.invoke("read_file"'],
 ['the file cap is 12000 characters', JAVA, 'READ_FILE_CHARS = 12000'],
 ['read_file is declared to the model', PAGE, "{name:'read_file'"],
 ['open_app asks for a name', PAGE, 'App name as he says it, Arabic or English'],
].forEach(([what, src, needle]) => {
  if (src.indexOf(needle) < 0) { bad('missing: ' + what); } else { ok(what); }
});

/* the honest one-liner the parent asked for: it is in the description, not only in the report */
if (PAGE.indexOf('only works when the app has All-files access') < 0) { bad('the read_file description does not state the permission condition'); } else { ok('the read_file description states the permission condition'); }

/* ---------- «افتح <تطبيق>»: قرار حتمي قبل الموديل (فتحي، ٢٤ ديسمبر) ---------- */

/* الدالة الحقيقية من الصفحة. */
const nameStart = PAGE.indexOf('function nvAppName(txt){');
if (nameStart < 0) { bad('nvAppName مش موجودة في الصفحة'); }
let nameEnd = -1, nd = 0;
for (let p = PAGE.indexOf('{', nameStart); p < PAGE.length; p++) {
  if (PAGE[p] === '{') nd++;
  else if (PAGE[p] === '}') { nd--; if (nd === 0) { nameEnd = p + 1; break; } }
}
const fillerLines = PAGE.split('\n').filter(l => l.indexOf('var NV_APN_FILLER=') === 0 || l.indexOf('var NV_APN_ADDR=') === 0).join('\n');
const appName = new Function('txt', fillerLines + '\n' + PAGE.slice(nameStart, nameEnd) + '\nreturn nvAppName(txt);');

if (appName('افتح يوتيوب') !== 'يوتيوب') { bad('«افتح يوتيوب» → ' + JSON.stringify(appName('افتح يوتيوب'))); }
if (appName('يا نوفا افتح Runway') !== 'Runway') { bad('«يا نوفا افتح Runway» → ' + JSON.stringify(appName('يا نوفا افتح Runway'))); }
if (appName('شغّل واتساب') !== 'واتساب') { bad('«شغّل واتساب» → ' + JSON.stringify(appName('شغّل واتساب'))); }
if (appName('افتح الرابط') !== '') { bad('«افتح الرابط» اتحسب تطبيق'); }
if (appName('افتح الإعدادات') !== '') { bad('«افتح الإعدادات» اتحسب تطبيق'); }
if (appName('فيه تحديث على السيرفر') !== '') { bad('جملة مش طلب فتح اتحسبت تطبيق'); }

/* الترتيب: البلوك قبل الموديل، وبيرجع قبل ما الموديل يتنده. */
{
  const blk = PAGE.indexOf("var _apn=nvAppName(_t);");
  const model = PAGE.indexOf('res=await chatGemini(');
  if (blk < 0) { bad('بلوك «افتح تطبيق» مش في الصفحة'); }
  else {
    if (!(blk < model)) { bad('بلوك «افتح تطبيق» بعد الموديل'); }
    /* النافذة اتوسّعت ٢٦ ديسمبر: بلوك التطبيق بقى أطول بعد ما اتضاف فرع «تقصد أنهي واحد؟».
       ٢٨ ديسمبر: اتضاف فرع «تحب أفتح أنهي تطبيق؟» لما الطلب مفيهوش اسم تطبيق، فالنافذة بقت ٥٢٠٠.
       التأكيدات نفسها ماتغيّرتش. */
    const body = PAGE.slice(blk, blk + 5200);
    if (!/Android\.findApp\(_apn\)/.test(body)) { bad('البلوك مش بيسأل الجسر عن الاسم'); }
    if (!/Android\.openApp\(_afr\.pkg\)/.test(body)) { bad('البلوك مش بيفتح التطبيق'); }
    if (!/suggestions/.test(body)) { bad('البلوك مش بيعرض الأقرب'); }
    if (!/return;/.test(body)) { bad('البلوك مش بيرجع قبل الموديل'); }
  }
}


/* ---------- مطابقة الأسماء العربية للتطبيقات الإنجليزية + عرض القايمة ---------- */
const helperStart = PAGE.indexOf('var NV_APP_ALIAS=');
const helperEnd = PAGE.indexOf('function nvAppName(txt){');
if (helperStart < 0 || helperEnd < helperStart) { bad('بلوك مطابقة التطبيقات مش في الصفحة'); }
const APP = new Function(PAGE.slice(helperStart, helperEnd) +
  '\nreturn {match:nvMatchApp,ask:function(t){return nvAppsIntent(t,\'\')===\'list\';},skel:nvLatSkel};')();
const FIX = [
  { label: 'ColorNote', pkg: 'com.socialnmobile.dictapps.notepad.color.note' },
  { label: 'YouTube', pkg: 'com.google.android.youtube' },
  { label: 'WhatsApp', pkg: 'com.whatsapp' },
  { label: 'Instagram', pkg: 'com.instagram.android' },
  { label: 'Telegram', pkg: 'org.telegram.messenger' },
];
[
  ['كلر نوت', 'com.socialnmobile.dictapps.notepad.color.note'],
  ['يوتيوب', 'com.google.android.youtube'],
  ['واتس', 'com.whatsapp'],
  ['انستجرام', 'com.instagram.android'],
  ['تليجرام', 'org.telegram.messenger'],
].forEach(([spoken, pkg]) => {
  const r = APP.match(spoken, FIX);
  if (!r.ok || !r.app || r.app.pkg !== pkg) { bad('«' + spoken + '» ما وصلش لـ' + pkg + ' (طلع: ' + JSON.stringify(r.ok ? r.app : r.top && r.top.map(a => a.label)) + ')'); }
});
{
  const miss = APP.match('زورق شراعي', FIX);
  if (miss.ok) { bad('اسم مش موجود اتطابق مع ' + JSON.stringify(miss.app)); }
  if (!miss.top || !miss.top.length) { bad('الاسم المش موجود ما رجّعش أقرب أسماء'); }
}
if (!APP.ask('اعرض التطبيقات')) { bad('«اعرض التطبيقات» ما اتعرفتش'); }
/* الجملة اللي فتحي قالها بالحرف — كانت بتروح للموديل */
/* نية من الكلام العادي، مش جملة محفوظة (فتحي: «الطريقة اللي تختلف مش ده ذكاء اصطناعي») */
const INTENT = new Function(PAGE.slice(PAGE.indexOf('var NV_APP_ALIAS='),
  PAGE.indexOf('function nvAppName(txt){')) + '\nreturn nvAppsIntent;')();
[
  'إيه التطبيقات اللي عندي', 'تعرف التطبيقات الموجودة', 'قولي عندك إيه تطبيقات',
  'وريني التطبيقات', 'الجديد اى تعرف التطبيقات الموجوده',
].forEach(t => { if (INTENT(t, '') !== 'list') { bad('نية القايمة ما اتعرفتش من: «' + t + '»'); } });
if (INTENT('اعرضهم', 'عندك ٥٤٢ تطبيق على الموبايل') !== 'list') { bad('«اعرضهم» بعد كلام عن التطبيقات ما اتعرفتش'); }
if (INTENT('التطبيقات دي حلوة', '') !== 'ask') { bad('جملة غامضة عن التطبيقات ما طلبتش توضيح'); }
if (!APP.ask('تعرفي التطبيقات اللي على الهاتف؟')) { bad('«تعرفي التطبيقات اللي على الهاتف» ما اتعرفتش'); }
if (!APP.ask('قايمة التطبيقات')) { bad('«قايمة التطبيقات» ما اتعرفتش'); }
if (!APP.ask('إيه التطبيقات اللي عندي')) { bad('«إيه التطبيقات اللي عندي» ما اتعرفتش'); }
if (INTENT('افتح يوتيوب', '') === 'list') { bad('«افتح يوتيوب» اتحسبت طلب عرض قايمة'); }

/* الترتيب: عرض القايمة وفتح التطبيق قبل الموديل، والقايمة الكاملة بتتقرا من الجسر. */
{
  /* v128 (أمر الأب): فرع «اعرض التطبيقات» اللي كان بياخد الكلمة ويرد من الكود اتشال.
     بديله أداة list_apps — الموديل يناديها، وهي بترجّع نفس القايمة من الجسر. */
  if (PAGE.indexOf("_appIntent==='list'") >= 0) { bad('فرع عرض التطبيقات لسه موجود'); }
  if (!/name==='list_apps'/.test(PAGE)) { bad('أداة list_apps مش موجودة'); }
  if (!/Android\.listApps/.test(PAGE)) { bad('الصفحة مش بتقرا listApps من الجسر'); }
  const openBlk = PAGE.indexOf('var _full=nvAppsList();');
  if (openBlk < 0) { bad('مسار «افتح» مش بيجرّب القايمة الكاملة الأول'); }
  else if (!/nvMatchApp\(_apn,_full\)/.test(PAGE.slice(openBlk, openBlk + 400))) { bad('المسار مش بيستخدم مطابقة القايمة'); }
  if (!/Android\.findApp\(_apn\)/.test(PAGE)) { bad('مسار الرجوع لـfindApp اتشال'); }
}


/* ---------- الفحص الذاتي للحزمة: بينزّل بس لما فيه أحدث، وبيقوله في الشات ---------- */
{
  const start = PAGE.indexOf('var NV_AUTOOTA_BUSY');
  const end = PAGE.indexOf('async function nvUpCheck(){');
  if (start < 0 || end < start) { bad('بلوك الفحص الذاتي مش في الصفحة'); }
  /* nvVc() بتنادي من nvAutoOta؛ بنضم مصدرها الحقيقي بدل ما نعمل stub. */
  const fnSrc = (name) => {
    const at = PAGE.indexOf('function ' + name + '(');
    const e = PAGE.indexOf('\n}\n', at);
    return PAGE.slice(at, e + 2);
  };
  /* nvVc() بتنادي nvInstalledVc() (النظام الأول والختم بديل)، فمصدرها بينضم زي nvVcStamp. */
  const src = fnSrc('nvVcStamp') + '\n' + fnSrc('nvInstalledVc') + '\n' + fnSrc('nvVc') + '\n'
    + PAGE.slice(start, end).replace(/try\{\s*setTimeout[\s\S]*$/, '');
  const make = (remoteVer, installed) => {
    const store = { nvOtaArt: installed ? String(installed) : null };
    const said = [];
    const box = {
      window: { __nvVC: 1324 }, navigator: { onLine: true }, Date, JSON, Number, String, Array, Math,
      localStorage: { getItem: k => (k in store ? store[k] : null), setItem: (k, v) => { store[k] = String(v); } },
      addMsg: (who, t) => said.push(t), fmtVer: (vc, seq) => vc + '.' + seq,
      nvVerLabel: (info) => 'نسخة ' + Number(info && info.ver), nvLog: () => {},
      nvOtaRemote: async () => ({ ver: remoteVer, seq: 9, path: 'x.zip', size: 1, sha: 'a', base: 1324, min: 1321 }),
      nvOtaDownload: async () => { said.push('__download__'); },
    };
    vm.createContext(box);
    vm.runInContext(src, box);
    return { box, said };
  };
  const newer = make(65, 64);
  await newer.box.nvAutoOta(true);
  if (!newer.said.includes('__download__')) { bad('مفيش حزمة أحدث والفحص الذاتي ما نزّلش'); }
  if (!newer.said.some(t => /لقيت نسخة جديدة/.test(t))) { bad('الفحص الذاتي ما قالش في الشات إن فيه نسخة جديدة'); }
  /* الإصدار اللي بيتقال للمستخدم: «نسخة 65» مش «1324.9» (فتحي ٢٤ ديسمبر). */
  if (!newer.said.some(t => /نسخة 65/.test(t))) { bad('الفحص الذاتي مبيقولش «نسخة 65»'); }
  if (newer.said.some(t => /1324\.9/.test(t))) { bad('الفحص الذاتي لسه بيطبع base.seq كإصدار'); }
  const same = make(64, 64);
  await same.box.nvAutoOta(true);
  if (same.said.includes('__download__')) { bad('الفحص الذاتي نزّل حزمة هي هي اللي عنده'); }
  /* مفيش سؤال: مفيش أي نداء لتأكيد في المسار */
  if (/confirmCard|nvRejectChoice\(/.test(src)) { bad('الفحص الذاتي بيسأل قبل التنزيل'); }
  if (!/visibilitychange/.test(PAGE)) { bad('مفيش فحص عند الرجوع للمقدمة'); }
  if (!/setTimeout\(function\(\)\{try\{nvAutoOta\(false\)/.test(PAGE)) { bad('مفيش فحص عند الفتح'); }
}

console.log(failed ? ('FAILURES: ' + failed) : 'ALL PASS');
process.exit(failed ? 1 : 0);
