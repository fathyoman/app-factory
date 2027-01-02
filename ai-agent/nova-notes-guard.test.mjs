/* حارس البنود ما يوقفش البناء لما مفيش سطر Note: (٢ يناير، طلب فتحي عبر Main).
 *
 * القصة: البناء 53212109989 على `1498a82b` وقف على `nova-notes: مفيش بنود للنسخة 1471 — البناء
 * بيقف`، والسبب الوحيد إن كوميتات الإصلاح مكتوبة بالعربي من غير سطور `Note:`. يعني أي دفعة
 * إصلاحات من غير بنود بتقفل مسار الـAPK كله (العادي والاختياري للصوت).
 *
 * القاعدة الجديدة: مفيش بنود = بند افتراضي صريح + البناء يكمّل. البند بيقول الحقيقة (مفيش بنود
 * مكتوبة) وما بيخترعش تغيير.
 *
 *   node ai-agent/nova-notes-guard.test.mjs
 */
import { execFileSync } from 'node:child_process';
import { mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const gen = join(here, 'nova-notes.gen.mjs');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

function run(vc, logText) {
  const dir = mkdtempSync(join(tmpdir(), 'nova-notes-'));
  const logFile = join(dir, 'log.txt');
  const out = join(dir, 'nova-notes.js');
  writeFileSync(logFile, logText);
  let code = 0;
  let stdout = '';
  let stderr = '';
  try {
    stdout = execFileSync(process.execPath, [gen, '--vc', String(vc), '--log-file', logFile, '--out', out], { encoding: 'utf8' });
  } catch (e) {
    code = e.status == null ? 1 : e.status;
    stdout = String(e.stdout || '');
    stderr = String(e.stderr || '');
  }
  const written = (() => { try { return readFileSync(out, 'utf8'); } catch { return ''; } })();
  return { code, stdout, stderr, written };
}

function notesFrom(source) {
  const sandbox = { window: {} };
  vm.createContext(sandbox);
  vm.runInContext(source, sandbox);
  return sandbox.window.NOVA_NOTES_AUTO || {};
}

/* ١) كوميت من غير Note: — البناء بيكمّل، وفيه بند واحد افتراضي بيقول الحقيقة. */
const plain = 'إصلاح ٥: كل الأدوات بقت توصل للموديل افتراضيًا\n\nالدليل من شاشة فا على ١٤٧٠.\n\u0001';
const a = run(1471, plain);
check(a.code === 0, 'من غير Note: البناء بيكمّل (exit 0) — كان بيقف بـ1 قبل كده');
const aNotes = notesFrom(a.written);
check(Array.isArray(aNotes['1471']) && aNotes['1471'].length === 1, 'بند افتراضي واحد للنسخة');
const aText = String((aNotes['1471'] || [{}])[0].t || '');
check(aText.includes('مفيش بنود مكتوبة'), 'البند بيقول إن مفيش بنود مكتوبة، مش بيخترع تغيير');
check(/مفيش خطوة تجربة/.test(String((aNotes['1471'] || [{}])[0].try || '')), 'وسطر التجربة بيقول إنه مفيش خطوة مكتوبة');

/* ٢) كوميت فيه Note: — البند الحقيقي هو اللي بيتكتب، ومفيش بند افتراضي زيادة. */
const withNote = 'بنود ١٤٧١\n\nNote: الأدوات بقت مفتوحة افتراضيًا.\nTry: اسألني إيه الأدوات اللي عندك.\n\u0001';
const b = run(1471, withNote);
check(b.code === 0, 'مع Note: البناء بيكمّل');
const bNotes = notesFrom(b.written);
check(Array.isArray(bNotes['1471']) && bNotes['1471'].length === 1, 'بند واحد حقيقي، مفيش افتراضي زيادة');
check(String((bNotes['1471'] || [{}])[0].t || '').includes('الأدوات بقت مفتوحة'), 'النص هو اللي في Note: بالحرف');

/* ٣) المولّد بيكتب ملف صالح حتى لما مفيش بنود (عشان NOVA_NOTES_AUTO تفضل موجودة للصفحة). */
check(/window\.NOVA_NOTES_AUTO\s*=/.test(a.written), 'الملف المكتوب فيه NOVA_NOTES_AUTO');



/* ٤) كوميتات النسخة القديمة معلّمة بـNotes-for — البنود بتتسجّل على النسخة القديمة،
 *    والنسخة الجديدة بتاخد اللي ليها بس. */
const mixed = 'ترقيع\n\nNotes-for: 1475\nNote: بند قديم مالوش علاقة بالنسخة دي\nTry: افتح القديم.\n\u0001'
  + 'شغل جديد\n\nNote: بند النسخة الجديدة\nTry: جرّب الجديد.\n\u0001';
const m = run(1476, mixed);
check(m.code === 0, 'بنود مختلطة: البناء بيكمّل');
const mNotes = notesFrom(m.written);
check(Array.isArray(mNotes['1476']) && mNotes['1476'].length === 1, 'النسخة الجديدة واخدة بندها هي بس');
check(String((mNotes['1476'] || [{}])[0].t || '').includes('بند النسخة الجديدة'), 'ونصه هو الصح');
check(Array.isArray(mNotes['1475']) && mNotes['1475'].length === 1, 'والبند القديم اتسجّل على ١٤٧٥');

/* ٥) كل البنود في المدى معلّمة لنسخة قديمة — البناء بيقف، مش بيورّث بنود غيرها. */
const onlyOld = 'بنود ١٤٧٥ بعد النشر\n\nNotes-for: 1475\nNote: بند قديم\nTry: جرّب.\n\u0001';
const o = run(1476, onlyOld);
check(o.code !== 0, 'لو كل البنود لنسخة قديمة البناء بيقف (مش بند افتراضي)');
check(/نسخة قديمة/.test(String(o.stderr || '')), 'والرسالة بتقول إن البنود لنسخة قديمة');
check(o.written === '', 'وما بيكتبش ملف بنود للنسخة الجديدة');

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('كل فحوص حارس البنود تمام');
