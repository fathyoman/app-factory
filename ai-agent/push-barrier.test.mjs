import test from 'node:test';
import assert from 'node:assert/strict';
import { parseCiRunId, duplicatedAddedLines, generatedPaths, isGenerated, resolveToken, resolveRepo } from '../scripts/push-barrier.mjs';

test('رسالة دمج فيها CI: <run-id> بتتقري', () => {
  assert.equal(parseCiRunId('ادمج 396871f5\n\nCI: 52073007437'), '52073007437');
});

test('رسالة دمج مفيهاش run = مفيش دليل', () => {
  assert.equal(parseCiRunId('ادمج 396871f5'), null);
  assert.equal(parseCiRunId('CI: 12'), null); // أقل من ٦ أرقام مش run id
});

test('السطور المضافة الموجودة حرفيًا بتتحسب، والجديدة لأ', () => {
  const diff = [
    'diff --git a/x b/x', '+++ b/x',
    '+const a = "سطر موجود حرفيًا في الشجرة قبل كده";',
    '+const b = "سطر جديد خالص مش موجود";',
    '-const c = "متشال ومش بيتحسب";',
    '+}', // قصير: مش تكرار يستحق
  ].join('\n');
  const hits = duplicatedAddedLines(diff, ['const a = "سطر موجود حرفيًا في الشجرة قبل كده";', 'const c = "متشال ومش بيتحسب";']);
  assert.deepEqual(hits, ['const a = "سطر موجود حرفيًا في الشجرة قبل كده";']);
});

test('التوكن الممرّر بيكسب، ومفيش توكن بيرجع فاضي مش بيخمّن', () => {
  assert.equal(resolveToken('explicit-token'), 'explicit-token');
  const saved = process.env.GITHUB_TOKEN;
  delete process.env.GITHUB_TOKEN;
  const t = resolveToken('');
  assert.ok(t === '' || typeof t === 'string', 'الرجوع لازم يبقى نص فاضي أو توكن من gh، مش استثناء');
  if (saved !== undefined) process.env.GITHUB_TOKEN = saved;
});

test('الريبو بيتعرف من origin لو الإعداد مش موجود (الـhook المحلي)', () => {
  const saved = process.env.GITHUB_REPOSITORY;
  delete process.env.GITHUB_REPOSITORY;
  const r = resolveRepo('');
  assert.match(r, /^[^/]+\/[^/]+$/, 'لازم يرجّع owner/name من origin: ' + r);
  assert.ok(!/\.git$/.test(r), 'من غير .git في الآخر: ' + r);
  if (saved !== undefined) process.env.GITHUB_REPOSITORY = saved;
});

/* ٢٧ ديسمبر: main قفل لأن الحاجز عدّ ٢٢٧٨٨ «سطر مكرر» جايين من selfmap.json المتولّد (ترقيم
   السطور اتغيّر فبقى شبه نفسه). ده ملف متولّد مش كود مكرر — والاستثناء بيتقرا من المولّد نفسه. */
test('الملفات المتولّدة بتتقرا من المولّد مش من قايمة مكتوبة بإيد', () => {
  const gen = generatedPaths();
  assert.ok(gen.has('ai-agent/selfmap.json'), 'selfmap.json لازم يبقى متولّد: ' + [...gen].join(', '));
  assert.ok(gen.has('SELF.md'), 'SELF.md لازم يبقى متولّد: ' + [...gen].join(', '));
});

test('ملف متولّد بسطور شبه متكررة: مش رفض', () => {
  const diff = [
    'diff --git a/ai-agent/selfmap.json b/ai-agent/selfmap.json', '--- a/ai-agent/selfmap.json', '+++ b/ai-agent/selfmap.json',
    '+      "where": "ai-agent/index.html:5889",',
    '+      "where": "ai-agent/index.html:5890",',
  ].join('\n');
  const existing = ['      "where": "ai-agent/index.html:5889",', '      "where": "ai-agent/index.html:5890",'];
  assert.deepEqual(duplicatedAddedLines(diff, existing, generatedPaths()), [], 'ملف متولّد مايتحسبش تكرار');
});

test('كود حقيقي بنفس السطور المكررة: رفض', () => {
  const diff = [
    'diff --git a/app/src/main/java/X.kt b/app/src/main/java/X.kt', '+++ b/app/src/main/java/X.kt',
    '+      "where": "ai-agent/index.html:5889",',
    '+      "where": "ai-agent/index.html:5890",',
  ].join('\n');
  const existing = ['      "where": "ai-agent/index.html:5889",', '      "where": "ai-agent/index.html:5890",'];
  assert.equal(duplicatedAddedLines(diff, existing, generatedPaths()).length, 2, 'الكود الحقيقي لسه بيتعدّ');
});

test('الحالة اللي وقعت النهاردة: ٢٢٧٨٨ سطر selfmap بتعدّي، ولو كانت في ملف كود بترفض', () => {
  const lines = Array.from({ length: 22788 }, (_, i) => '      "where": "ai-agent/index.html:' + (5889 + i) + '",');
  const existing = new Set(lines);
  const genDiff = ['+++ b/ai-agent/selfmap.json', ...lines.map((l) => '+' + l)].join('\n');
  assert.equal(duplicatedAddedLines(genDiff, existing, generatedPaths()).length, 0, 'selfmap مايتحسبش');
  const codeDiff = ['+++ b/app/src/main/java/Big.kt', ...lines.map((l) => '+' + l)].join('\n');
  assert.equal(duplicatedAddedLines(codeDiff, existing, generatedPaths()).length, 22788, 'نفس السطور في كود = رفض');
});

test('مخرجات البناء في out/ متولّدة مش كود', () => {
  assert.ok(isGenerated('out/nova-web.html', generatedPaths()), 'out/nova-web.html مخرج بناء');
  assert.ok(!isGenerated('app/src/main/java/X.kt', generatedPaths()), 'كود المصدر مش متولّد');
  const diff = ['+++ b/out/nova-web.html', '+<html lang="ar" dir="rtl">', '+<meta charset="UTF-8">'].join('\n');
  const existing = ['<html lang="ar" dir="rtl">', '<meta charset="UTF-8">'];
  assert.deepEqual(duplicatedAddedLines(diff, existing, generatedPaths()), []);
});

/* ===== (٢) «كوميت واحد للدفعة» = كوميت واحد على خط main =====
 * ٢٧ ديسمبر: فرع فيه ٢ كوميت مدموج قفل main — العدّاد كان بيعدّ كوميتات الفرع كمان.
 * التستات دي بتشغّل الحاجز نفسه على مستودعات git حقيقية، وبتشوف كود الخروج مش الرسالة بس.
 */
import { execFileSync, spawnSync } from 'node:child_process';
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const BARRIER = join(dirname(fileURLToPath(import.meta.url)), '..', 'scripts', 'push-barrier.mjs');

function newRepo() {
  const d = mkdtempSync(join(tmpdir(), 'pb-'));
  const g = (...a) => execFileSync('git', a, { cwd: d, encoding: 'utf8', stdio: ['ignore', 'pipe', 'ignore'] }).trim();
  g('init', '-q', '-b', 'main');
  g('config', 'user.email', 't@t.invalid');
  g('config', 'user.name', 't');
  g('config', 'commit.gpgsign', 'false');
  const commit = (name, body) => {
    writeFileSync(join(d, name), body);
    g('add', name);
    g('commit', '-q', '-m', 'c ' + name);
    return g('rev-parse', 'HEAD');
  };
  return { d, g, commit };
}

function runRange(dir, before, after) {
  const r = spawnSync(process.execPath, [BARRIER, 'range', '--before', before, '--after', after], { cwd: dir, encoding: 'utf8' });
  return { code: r.status, out: String(r.stdout || '') + String(r.stderr || '') };
}

test('فرع فيه ٢ كوميت مدموج → الدفعة تعدّي (الحالة اللي وقعت النهاردة)', () => {
  const { d, g, commit } = newRepo();
  const base = commit('a.txt', 'السطر الأول في المستودع التجريبي\n');
  g('checkout', '-q', '-b', 'feat');
  commit('b.txt', 'كوميت أول في الفرع\n');
  commit('c.txt', 'كوميت تاني في الفرع\n');
  g('checkout', '-q', 'main');
  g('merge', '-q', '--no-ff', 'feat', '-m', 'دمج فرع فيه كوميتين');
  const merge = g('rev-parse', 'HEAD');
  const r = runRange(d, base, merge);
  assert.equal(r.code, 0, 'المفروض تعدّي: ' + r.out);
});

test('فرع فيه ٥ كوميتات مدموج → الدفعة تعدّي', () => {
  const { d, g, commit } = newRepo();
  const base = commit('a.txt', 'السطر الأول في المستودع التجريبي\n');
  g('checkout', '-q', '-b', 'feat5');
  for (let i = 1; i <= 5; i++) commit('f' + i + '.txt', 'كوميت رقم ' + i + ' في الفرع\n');
  g('checkout', '-q', 'main');
  g('merge', '-q', '--no-ff', 'feat5', '-m', 'دمج فرع فيه خمس كوميتات');
  const merge = g('rev-parse', 'HEAD');
  const r = runRange(d, base, merge);
  assert.equal(r.code, 0, 'المفروض تعدّي: ' + r.out);
});

test('دفعة فيها ٢ كوميت على main نفسه → لسه تفشل', () => {
  const { d, commit } = newRepo();
  const base = commit('a.txt', 'السطر الأول في المستودع التجريبي\n');
  commit('b.txt', 'كوميت مباشر أول على main\n');
  const second = commit('c.txt', 'كوميت مباشر تاني على main\n');
  const r = runRange(d, base, second);
  assert.equal(r.code, 1, 'المفروض تفشل: ' + r.out);
  assert.match(r.out, /\(٢\)/, 'السبب لازم يكون بند (٢): ' + r.out);
});

test('دفعة فيها كوميت واحد على main → تعدّي', () => {
  const { d, commit } = newRepo();
  const base = commit('a.txt', 'السطر الأول في المستودع التجريبي\n');
  const one = commit('b.txt', 'كوميت واحد على main\n');
  const r = runRange(d, base, one);
  assert.equal(r.code, 0, 'المفروض تعدّي: ' + r.out);
});

test('التاريخ الحقيقي: 0e96f3ac..780dc60f (فرع الصور، كوميتين) يعدّي', () => {
  const root = join(dirname(fileURLToPath(import.meta.url)), '..');
  const has = (sha) => {
    try { execFileSync('git', ['cat-file', '-e', sha + '^{commit}'], { cwd: root, stdio: 'ignore' }); return true; } catch { return false; }
  };
  if (!has('0e96f3ac') || !has('780dc60f')) {
    console.log('skipped: الكوميتين مش في النسخة المحلية');
    return;
  }
  const r = runRange(root, '0e96f3ac', '780dc60f');
  assert.equal(r.code, 0, 'المفروض تعدّي: ' + r.out);
});
