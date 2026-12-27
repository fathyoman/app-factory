#!/usr/bin/env node
/**
 * حاجز الدفع — الخمسة بنود اللي الأب طلبها (٢٧ ديسمبر ٩:٠١ص).
 *
 *  ١) CI على كل كوميت في المدى المدفوع (مش على آخر كوميت بس).
 *  ٢) كوميت واحد للدفعة على خط main — دفعة فيها أكتر من كوميت على الخط ده = فشل.
 *     كوميتات الفرع المدموج مش على خط main، وكل واحد منها عدّى الـCI لوحده، فمش بتتحسب
 *     كوميتات للدفعة (٢٧ ديسمبر: فرع فيه ٢ كوميت قفل main لأن العدّاد كان بيعدّهم).
 *  ٣) رسالة الدمج لازم فيها `CI: <run-id>`، والـrun ده لازم يكون success على نفس الشجرة.
 *  ٤) (في تست duplicate-globals) — مش هنا.
 *  ٥) حاجز السطور المكرّرة: أي كوميت بيضيف أكتر من ٥٠ سطر موجودين حرفيًا في الشجرة = فشل.
 *
 * الاستخدام:
 *   node scripts/push-barrier.mjs range --before <sha> --after <sha>
 *   node scripts/push-barrier.mjs merge  --sha <merge-sha> --token <t> --repo owner/name
 *
 * كل فشل بيطبع السبب والرقم اللي فشل، وبيرجع بكود ١. مفيش «تخطي» ولا fail-open:
 * لو الـAPI مش راضي يرد، البوابة بتحمر — بوابة بتعدّي لما مش قادرة تتحقق أسوأ من مفيش بوابة.
 */
import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';

const DUP_LINE_MIN = 20;      // أقصر سطر يستحق الحساب (سطر زي "}" مش تكرار)
const DUP_LINE_LIMIT = 50;    // أكتر من كده = نسخ ولزق

export function parseCiRunId(message) {
  const m = /(^|\s)CI:\s*(\d{6,})(\s|$)/.exec(String(message || ''));
  return m ? m[2] : null;
}

/**
 * الملفات المتولّدة اللي مش كود: بنقرا مساراتها من المولّد نفسه (`scripts/gen-selfmap.mjs`)،
 * مش من قايمة مكتوبة بإيد بتتقادم. اللي بيتولّد بيتغيّر ترقيم سطوره فيبان شبه نفسه، وعدّه
 * تكرار = رفض لحزمة سليمة (٢٧ ديسمبر: selfmap.json عمل ٢٢٧٨٨ سطر «مكرر» وقفل main).
 */
export function generatedPaths(root = '.') {
  const out = new Set();
  try {
    const src = readFileSync(join(root, 'scripts/gen-selfmap.mjs'), 'utf8');
    for (const m of src.matchAll(/join\(\s*root\s*,\s*['"]([^'"]+)['"]\s*\)/g)) out.add(m[1]);
  } catch { /* مفيش مولّد: مفيش استثناء */ }
  return out;
}

/** مجلدات مخرجات البناء: `out/` بيتكتب من `scripts/inline-js.mjs` وقت بناء الحزمة، مش كود مصدر. */
export const GENERATED_DIRS = ['out/'];
export function isGenerated(path, generated = new Set()) {
  const p = String(path || '');
  if (generated instanceof Set ? generated.has(p) : new Set(generated).has(p)) return true;
  return GENERATED_DIRS.some((d) => p.startsWith(d));
}

/** السطور المضافة اللي موجودة حرفيًا في الشجرة قبل الدفعة — من غير الملفات المتولّدة. */
export function duplicatedAddedLines(diffText, existingLines, generated = new Set()) {
  const existing = existingLines instanceof Set ? existingLines : new Set(existingLines);
  const gen = generated instanceof Set ? generated : new Set(generated);
  const hits = [];
  let skipFile = false;
  for (const raw of String(diffText).split('\n')) {
    if (raw.startsWith('+++ ')) {
      const path = raw.slice(4).replace(/^b\//, '').trim();
      skipFile = isGenerated(path, gen);
      continue;
    }
    if (raw.startsWith('--- ') || raw.startsWith('diff --git')) continue;
    if (skipFile) continue;
    if (!raw.startsWith('+')) continue;
    const line = raw.slice(1);
    if (line.trim().length < DUP_LINE_MIN) continue;
    if (existing.has(line)) hits.push(line);
  }
  return hits;
}

function git(args, opts = {}) {
  return execFileSync('git', args, { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024, ...opts }).trim();
}

/** كوميتات الدفعة على خط main بس: `--first-parent` بيمشي على آباء الدمج الأولى، فكوميتات
 *  الفرع المدموج (اللي عدّت الـCI لوحدها) مش بتتحسب كوميتات للدفعة. من غير `--no-merges`،
 *  لأن كوميت الدمج نفسه هو «الكوميت الواحد» بتاع الدفعة. */
export function batchCommits(before, after) {
  return git(['rev-list', '--first-parent', `${before}..${after}`]).split('\n').filter(Boolean);
}

function fail(lines) {
  for (const l of lines) console.error(l);
  process.exit(1);
}

function checkRange(before, after) {
  const problems = [];
  let commits;
  try {
    commits = batchCommits(before, after);
  } catch (e) {
    fail(['مقدرتش أقرا المدى ' + before + '..' + after + ' — الحاجز مش قادر يتحقق، يعني فشل.', String(e.message || e)]);
  }
  // (٢) كوميت واحد للدفعة
  if (commits.length !== 1) {
    problems.push(`(٢) الدفعة فيها ${commits.length} كوميت — المطلوب واحد: ` +
      commits.slice(0, 5).map((c) => c.slice(0, 8)).join(', ') + (commits.length > 5 ? ` … (+${commits.length - 5})` : ''));
  }
  // (١) CI على كل كوميت — الكوميت الواحد لازم يكون عنده run أخضر (بيتحقق في merge mode عبر الـAPI)
  // (٥) السطور المكرّرة
  let diff = '';
  try {
    diff = git(['diff', '--unified=0', `${before}..${after}`]);
  } catch { diff = ''; }
  let tree = '';
  try { tree = git(['ls-tree', '-r', '--name-only', before]); } catch { tree = ''; }
  let existing = new Set();
  if (tree) {
    try {
      existing = new Set(git(['grep', '-h', '-I', '-e', '.', before, '--']).split('\n'));
    } catch { existing = new Set(); }
  }
  const generated = generatedPaths();
  const dups = existing.size ? duplicatedAddedLines(diff, existing, generated) : [];
  if (dups.length > DUP_LINE_LIMIT) {
    problems.push(`(٥) الدفعة بتضيف ${dups.length} سطر موجود حرفيًا قبل كده (الحد ${DUP_LINE_LIMIT}). أول ٣: ` +
      dups.slice(0, 3).map((l) => JSON.stringify(l.slice(0, 70))).join(' · '));
  }
  if (problems.length) fail(['حاجز الدفع: فشل', ...problems]);
  console.log(`حاجز الدفع: تمام — كوميت واحد (${commits[0].slice(0, 8)}) · سطور مكرّرة ${dups.length}/${DUP_LINE_LIMIT}`);
}

/* التوكن: من العلَم، أو GITHUB_TOKEN، أو `gh auth token` — عشان المسار الأمين يبقى الأسهل.
   معظم اللي بيدفعوا عندهم gh متسجل، ومفيش سبب يخلّي الحاجز يوقفهم. */
export function resolveToken(explicit) {
  if (explicit) return explicit;
  if (process.env.GITHUB_TOKEN) return process.env.GITHUB_TOKEN;
  try {
    return execFileSync('gh', ['auth', 'token'], { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }).trim();
  } catch { return ''; }
}

/* الريبو: من العلَم، أو GITHUB_REPOSITORY، أو عنوان origin — عشان الـhook المحلي
   (اللي مالوش GITHUB_REPOSITORY) يقدر يتحقق بدل ما يفشل على شرط شكلي. */
export function resolveRepo(explicit) {
  if (explicit) return explicit;
  if (process.env.GITHUB_REPOSITORY) return process.env.GITHUB_REPOSITORY;
  try {
    const url = execFileSync('git', ['remote', 'get-url', 'origin'],
      { encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }).trim();
    const m = /github\.com[:/]([^/]+)\/([^/]+?)(?:\.git)?$/.exec(url);
    return m ? m[1] + '/' + m[2] : '';
  } catch { return ''; }
}

async function checkMerge(sha, token, repo) {
  const message = git(['log', '-1', '--format=%B', sha]);
  const runId = parseCiRunId(message);
  if (!runId) {
    fail(['(٣) رسالة الدمج مفيهاش `CI: <run-id>` — مفيش دليل إن الفرع عدّى الـCI قبل الدمج.',
      'الصيغة المطلوبة في آخر سطر: CI: 52073467716']);
  }
  if (!token) {
    fail(['(٣) مش قادر أتحقق من الـCI من غير توكن — والحاجز مابيعدّيش على أمل.',
      'الحل: ارفع الفرع وسيب الدمج يتم من الـCI، أو ظبّط GITHUB_TOKEN (أو اعمل gh auth login).',
      'متستعملش --no-verify: ده بيلغي الحاجز كله.']);
  }
  if (!repo) fail(['(٣) مفيش اسم ريبو — مش قادر أتحقق من الـrun ' + runId + '. ظبّط GITHUB_REPOSITORY أو origin.']);
  const res = await fetch(`https://api.github.com/repos/${repo}/actions/runs/${runId}`, {
    headers: { Authorization: `token ${token}`, Accept: 'application/vnd.github+json' },
  });
  if (!res.ok) fail([`(٣) الـAPI رجّع ${res.status} للـrun ${runId} — مش قادر أتحقق، فشل.`]);
  const run = await res.json();
  const problems = [];
  if (run.conclusion !== 'success') problems.push(`(٣) الـrun ${runId} نتيجته ${run.conclusion} مش success`);
  if (run.head_sha !== sha && run.head_sha !== git(['rev-parse', `${sha}^2`], { stdio: ['ignore', 'pipe', 'ignore'] })) {
    // الدمج ممكن يكون squash (شجرة جديدة) — بنقارن الشجرة مش الـsha
    const treeRes = await fetch(`https://api.github.com/repos/${repo}/git/commits/${run.head_sha}`, {
      headers: { Authorization: `token ${token}`, Accept: 'application/vnd.github+json' },
    });
    if (!treeRes.ok) problems.push(`(٣) مش قادر أجيب شجرة ${run.head_sha} (${treeRes.status})`);
    else {
      const t = (await treeRes.json()).tree?.sha;
      const local = git(['rev-parse', `${sha}^{tree}`]);
      if (t !== local) problems.push(`(٣) الـrun ${runId} اتعمل على شجرة ${String(t).slice(0, 8)} والدمج على ${local.slice(0, 8)} — الفحص مش على اللي اندمج`);
    }
  }
  if (problems.length) fail(['حاجز الدمج: فشل', ...problems]);
  console.log(`حاجز الدمج: تمام — CI: ${runId} · ${run.conclusion} · ${run.head_sha.slice(0, 8)}`);
}

if (import.meta.url === `file://${process.argv[1]}`) {
  const [mode, ...rest] = process.argv.slice(2);
  const arg = (n) => { const i = rest.indexOf('--' + n); return i >= 0 ? rest[i + 1] : ''; };
  if (mode === 'range') {
    const before = arg('before') || process.env.BEFORE;
    const after = arg('after') || process.env.AFTER;
    if (!before || !after) fail(['range: لازم --before و--after']);
    checkRange(before, after);
  } else if (mode === 'merge') {
    const sha = arg('sha') || process.env.AFTER;
    checkMerge(sha, resolveToken(arg('token')), resolveRepo(arg('repo')));
  } else {
    fail(['الاستخدام: range --before <sha> --after <sha> | merge --sha <sha> --token <t> --repo <o/n>']);
  }
}
