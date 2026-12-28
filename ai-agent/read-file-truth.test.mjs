/* تست قراءة ملف وكتابة ملف من الموبايل: النتيجة معلنة، والمسار اللي اتكتب بيترجع.
 * التشغيل:  node ai-agent/read-file-truth.test.mjs
 *
 * اللي بيتأكد منه فعليًا: إن كل حالة من حالات القراءة بتوصل للموديل بكودها الصح (مش موجود،
 * مجلد، صلاحية، ثنائي)، وإن المجلد بيرجع محتوياته كنجاح مش كفشل، وإن create_file بيرجع المسار
 * الكامل اللي الجسر قاله بدل اسم من دماغه.
 * اللي مابيتأكدش منه: إن أندرويد هيدّي وصول للملف ده على موبايل فتحي — ده محتاج جهاز.
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');
const JAVA = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');
const MANIFEST = readFileSync(join(repo, 'app/src/main/AndroidManifest.xml'), 'utf8');

let failed = 0;
const ok = m => console.log('PASS: ' + m);
const bad = m => { failed++; console.log('FAIL: ' + m); };

/* ---------- غلاف نتيجة الأداة + قراءة الملف، مأخوذة من الصفحة زي ما هي ---------- */
const wStart = PAGE.indexOf('var NV_TOOL_CODES=');
const wEnd = PAGE.indexOf('function nvToolWire(');
const fStart = PAGE.indexOf('function nvFileCode(');
const fEnd = PAGE.indexOf('async function nvReadFile(');
if (wStart < 0 || wEnd < 0 || fStart < 0 || fEnd < 0) {
  bad('مش لاقي غلاف النتيجة أو دالة قراءة الملف في الصفحة');
  process.exit(1);
}
const SRC = PAGE.slice(wStart, wEnd) + '\n' + PAGE.slice(fStart, fEnd);
const ctx = { console };
vm.createContext(ctx);
vm.runInContext(SRC + '\nthis.__x={nvFileText,nvToolClassify,nvToolNorm,nvFileCode};', ctx);
const { nvFileText, nvToolClassify, nvToolNorm } = ctx.__x;

/* ---------- كل حالة من الجسر بتوصل بكودها ---------- */
const cases = [
  [{ ok: false, code: 'not_found', why: 'مفيش ملف على المسار ده', hint: 'جرّبت: /storage/emulated/0/Download/notes.txt' },
    'not_found', 'مش موجود'],
  [{ ok: false, code: 'not_readable', why: 'التطبيق مش عنده وصول لكل الملفات', hint: 'اسمح «الوصول لكل الملفات»' },
    'denied', 'صلاحية مرفوضة'],
  [{ ok: false, code: 'bad_path', why: 'محتاج مسار الملف' }, 'bad_args', 'مسار فاضي'],
  [{ ok: false, code: 'binary', why: 'الملف ده مش نص (فيه بيانات ثنائية)' }, 'bad_args', 'ملف مش نص']
];
for (const [input, wantCode, label] of cases) {
  const r = nvFileText(input);
  if (!r || r.ok !== false) { bad(label + ': الفشل ماطلعش فشل'); continue; }
  if (r.code !== wantCode) { bad(label + ': الكود ' + r.code + ' بدل ' + wantCode); continue; }
  if (!String(r.text || '').includes(input.why)) { bad(label + ': السبب اللي الجسر قاله مابانش في النص'); continue; }
  ok(label + ' → ' + wantCode);
}

/* ---------- المجلد: نجاح ومعاه محتوياته ---------- */
const dir = nvFileText({ ok: true, code: 'is_directory', path: '/storage/emulated/0/Download',
  entries: ['notes.txt', 'sub/'], text: 'ده مجلد مش ملف: /storage/emulated/0/Download\nاللي جواه: notes.txt · sub/' });
if (!dir || dir.ok !== true) { bad('المجلد ماطلعش نجاح'); }
else if (!dir.text.includes('notes.txt')) { bad('المجلد ماجابش محتوياته'); }
else if (dir.code !== 'ok') { bad('المجلد خد كود ' + dir.code + ' بدل ok'); }
else ok('مجلد → نجاح ومعاه المحتويات');

/* ---------- الملف: المسار الحقيقي في النتيجة ---------- */
const read = nvFileText({ ok: true, code: 'ok', name: 'notes.txt',
  path: '/storage/emulated/0/Download/notes.txt', chars: 5, cut: false, text: 'hello' });
if (!read || read.ok !== true) { bad('القراءة ماطلعتش نجاح'); }
else if (!read.text.includes('/storage/emulated/0/Download/notes.txt')) { bad('المسار مابانش في نتيجة القراءة'); }
else if (!read.text.includes('hello')) { bad('نص الملف مابانش'); }
else ok('قراءة → نجاح بالمسار والنص');

/* الغلاف الحقيقي: النص الخام من غير إعلان مايفضلش «نجاح ولا فشل» بلا كود */
const raw = nvToolClassify('read_file', 'ملف: notes.txt\nhello');
if (!raw || typeof raw.code !== 'string') { bad('نص خام طلع بلا كود'); }
else ok('نص خام من read_file بيتحوّل لكود معلن (' + raw.code + ')');

/* ---------- create_file: الاسم اللي طلبه والمسار اللي الجسر رجّعه ---------- */
const cStart = PAGE.indexOf("if(name==='create_file'){");
if (cStart < 0) { bad('فرع create_file مش في الصفحة'); process.exit(1); }
let depth = 0, cEnd = -1;
for (let p = PAGE.indexOf('{', cStart); p < PAGE.length; p++) {
  if (PAGE[p] === '{') depth++;
  else if (PAGE[p] === '}') { depth--; if (depth === 0) { cEnd = p + 1; break; } }
}
if (cEnd < 0) { bad('فرع create_file مش مقفول'); process.exit(1); }
const branch = PAGE.slice(cStart, cEnd);
const runCreate = (android) => new Function('name', 'args', 'window', 'Android',
  'nvToolOk', 'nvToolFail', 'nvToolDegraded', branch + '\nreturn null;')(
  'create_file', { name: 'notes.txt', content: 'hello' }, { Android: android }, android,
  ctx.__x.nvToolNorm ? (t) => ctx.__x.nvToolNorm(wrapOk(t)) : null,
  (c, t) => ctx.__x.nvToolNorm(wrapFail(c, t)),
  (t, w) => { const r = ctx.__x.nvToolNorm(wrapOk(t)); r.why = w; return r; });
function wrapOk(t) { return { ok: true, code: 'ok', text: String(t) }; }
function wrapFail(c, t) { return { ok: false, code: c, text: String(t) }; }

let seen = null;
const good = { saveBlobNamed: (b64, mime, name) => { seen = { b64, mime, name }; return JSON.stringify({ ok: true, name: name, path: '/storage/emulated/0/Download/' + name, bytes: 5 }); } };
const r1 = runCreate(good);
if (!r1 || r1.ok !== true) { bad('create_file ماطلعش نجاح'); }
else if (!r1.text.includes('/storage/emulated/0/Download/notes.txt')) { bad('create_file مارجّعش المسار الكامل'); }
else if (!seen || seen.name !== 'notes.txt') { bad('create_file مابعتش الاسم اللي طلبه للجسر'); }
else if (seen.mime !== 'text/plain') { bad('create_file بعت نوع غلط: ' + seen.mime); }
else ok('create_file → الاسم اللي طلبه والمسار الكامل');

const r2 = runCreate({ saveBlobNamed: () => JSON.stringify({ ok: false, why: 'الحفظ فشل: IOException' }) });
if (!r2 || r2.ok !== false) { bad('create_file ماقلش إن الحفظ فشل'); }
else if (!String(r2.text).includes('IOException')) { bad('create_file ماجابش سبب الفشل من الجسر'); }
else ok('create_file → فشل بسبب الجسر');

let legacyCalled = false;
const r3 = runCreate({ saveBlob: () => { legacyCalled = true; } });
if (!r3 || r3.ok !== true) { bad('create_file على جسر قديم ماطلعش نجاح جزئي'); }
else if (!legacyCalled) { bad('create_file مانداش الجسر القديم'); }
else ok('create_file على جسر قديم → نجاح جزئي بيقول إن المسار مش متاح');

/* ---------- الطبقة الأصلية: الجسر والصلاحية موجودين ---------- */
if (JAVA.includes('@JavascriptInterface public String saveBlobNamed(')) { ok('الجسر فيه saveBlobNamed بيرجّع نتيجة'); }
else bad('MainActivity مافيهاش saveBlobNamed');

if (JAVA.includes('"path", shown')) { ok('رد الحفظ فيه المسار الكامل'); } else bad('رد الحفظ مافيهوش مسار');

for (const code of ['not_found', 'is_directory', 'not_readable', 'binary']) {
  if (!JAVA.includes('"' + code + '"')) { bad('الكود ' + code + ' مش في الجسر'); }
}
if (JAVA.includes('com.builder.htmlapp.NovaFilePaths.candidates(')) { ok('readFileNow بيحل المسار قبل ما يفتحه'); }
else bad('readFileNow لسه بيفتح النص زي ما هو');

if (JAVA.includes('READ_EXTERNAL_STORAGE')) { ok('canReadAllFiles بيسأل عن إذن التخزين على أندرويد ١٠ وأقل'); }
else bad('canReadAllFiles لسه بيرجع true من غير فحص');
if (/READ_EXTERNAL_STORAGE"\s+android:maxSdkVersion="29"/.test(MANIFEST)) { ok('المانيفست بيعلن READ_EXTERNAL_STORAGE لأندرويد ١٠'); }
else bad('المانيفست مابيعلنش READ_EXTERNAL_STORAGE');

if (failed) { console.log('\n' + failed + ' FAILED'); process.exit(1); }
console.log('\nكل تستات قراءة وكتابة الملف عدّت');
