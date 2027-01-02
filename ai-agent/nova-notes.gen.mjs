/* Version notes, generated from the commits at build time.
 *
 * Fathy asked for "إيه الجديد" that Nova can answer, and the reason it went wrong before is that
 * the list was written by hand: version 1291 shipped and had no entry, so Nova said it did not
 * know. This reads the commits that went into the version being built and writes one item per
 * commit, so a version can never come out blank.
 *
 * The item text is the commit subject with its conventional prefix stripped. The "how to try it"
 * line comes from a "Try:" line in the commit body when the commit has one; when it does not, the
 * item says so plainly instead of inventing a test. Hand-written notes in the page (NOVA_NOTES)
 * win for any version they cover.
 *
 *   node ai-agent/nova-notes.gen.mjs --vc 1292 [--since nova-1291] [--log-file fake.txt]
 */
import { execFileSync } from 'node:child_process';
import { readFileSync, writeFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));

function arg(name, fallback) {
  const i = process.argv.indexOf('--' + name);
  return i > 0 && process.argv[i + 1] ? process.argv[i + 1] : fallback;
}

const vc = Number(arg('vc', '0'));
const since = arg('since', '');
const logFile = arg('log-file', '');
const out = arg('out', join(here, 'nova-notes.js'));

/* The item text has to be what Fathy reads, in his language, so it is not taken from the commit
 * subject (that is for us, and it is usually English). A commit writes its own line:
 *
 *   Note: الكلام اللي يتقال لفتحي عن التغيير
 *   Try: إزاي يجرّبه بنفسه
 *
 * A commit without a Note line adds nothing to the list. That is on purpose: an invented line is
 * worse than a missing one, and the notes test fails the build until the version has real items.
 */
function parse(raw) {
  const items = [];
  const other = new Map();
  for (const block of raw.split('\u0001')) {
    const body = String(block || '');
    if (!body.trim()) { continue; }
    const notes = [...body.matchAll(/^\s*Note:\s*(.+)$/gim)].map((m) => m[1].trim()).filter(Boolean);
    if (!notes.length) { continue; }
    const tries = [...body.matchAll(/^\s*Try:\s*(.+)$/gim)].map((m) => m[1].trim()).filter(Boolean);
    /* كوميت بيكتب بنود نسخة قديمة (backfill) لازم يقول كده: Notes-for: 1475.
     * من غير العلامة دي بنود النسخة القديمة بتتكتب على النسخة الجديدة، وده اللي حصل في ١٤٧٦. */
    const forMatch = [...body.matchAll(/^\s*Notes-for:\s*(\d+)\s*$/gim)].map((m) => Number(m[1])).filter(Boolean);
    const target = forMatch.length ? forMatch[0] : 0;
    notes.forEach((t, i) => {
      const item = { t, try: tries[i] || tries[0] || 'لسه مفيش خطوة تجربة مكتوبة للبند ده — قول كده بصراحة لو اتسألت' };
      if (target) {
        if (!other.has(target)) { other.set(target, []); }
        other.get(target).push(item);
      } else {
        items.push(item);
      }
    });
  }
  return { items, other };
}

function log() {
  if (logFile) { return readFileSync(logFile, 'utf8'); }
  const range = since ? since + '..HEAD' : '-40';
  return execFileSync('git', ['log', '--pretty=format:%s%n%b%x01', range], { cwd: join(here, '..'), encoding: 'utf8' });
}

const parsed = parse(log());
const items = parsed.items;
const other = parsed.other;
// المراجع (٣٠ ديسمبر): المولّد مابيرميش استثناء لما مفيش بنود — بيكتب NOVA_NOTES_AUTO={} وبيخرج
// بـ0. فشيل `|| true` من الـworkflow بيوقف البناء لو المولّد كراش بس؛ لو رجع بقايمة فاضية (وده
// بالظبط «نسخة بلا إيه جديد») البناء بيفضل أخضر والـAPK بيطلع من غير بنود. القاعدة: مفيش بنود =
// مفيش بناء.
//
// فتحي ٢ يناير (بعد 1471): الحارس ده كان بيوقف مسار الـAPK كله على كوميت من غير سطر `Note:` —
// وده ضرر أكبر من بنود ناقصة، لأن البناء نفسه هو اللي بيتقفل. بقى: مفيش بنود = بند افتراضي
// صريح بيقول الحقيقة (مفيش بنود مكتوبة للنسخة دي)، والبناء بيكمّل. مش بنخترع تغيير مش موجود.
if (!items.length) {
  /* لو كل سطور Note: في المدى بتاعة نسخة قديمة (Notes-for)، النسخة دي هتطلع ببنود مش بتاعتها.
   * ده مش «مفيش بنود» — ده غلط، والبناء لازم يقف. */
  if (other.size) {
    const versions = [...other.keys()].sort().join(', ');
    console.error('nova-notes: كل البنود في المدى معلّمة لنسخة قديمة (' + versions + ') — النسخة ' + vc + ' هتورّث بنود مش بتاعتها، والبناء بيقف');
    process.exit(1);
  }
  console.warn('nova-notes: مفيش بنود للنسخة ' + vc + ' — بند افتراضي والبناء بيكمّل');
  items.push({
    t: 'تحديثات داخلية في النسخة ' + vc + ' — مفيش بنود مكتوبة للنسخة دي',
    try: 'مفيش خطوة تجربة مكتوبة للبند ده — قول كده بصراحة لو اتسألت',
  });
}
const table = {};
for (const [v, list] of [...other.entries()].sort((a, b) => a[0] - b[0])) {
  if (v > 0 && list.length) { table[v] = list; }
}
if (vc > 0 && items.length) { table[vc] = items; }
const body = '/* Generated at build time by ai-agent/nova-notes.gen.mjs — do not edit by hand. */\n'
  + 'window.NOVA_NOTES_AUTO=' + JSON.stringify(table, null, 1) + ';\n';
writeFileSync(out, body);
console.log('nova-notes.js: version ' + vc + ', ' + items.length + ' items' + (other.size ? ', plus ' + other.size + ' older version(s)' : ''));
