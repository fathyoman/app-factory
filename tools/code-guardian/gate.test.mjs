/* بوابة الحارس: الجديدة بس هي اللي بتفشل، والقديمة مسجّلة باسمها وبالكوميت اللي جابتها.
 *
 * اللي بيتأكد منه هنا: المقارنة نفسها (مسجّلة بتعدّي، جديدة بتفشل، المسجّلة اللي اتصلحت بتتبلّغ)،
 * إن القاعدة فيها الـ25 مخالفة اللي كانت موجودة قبل البوابة ومع كل واحدة الكوميت اللي جابتها،
 * إن البوابة فعلاً على الفحص الحقيقي بترجع 0، وإن تقرير الحارس بيقول الحقيقة عن وصل البوابة
 * بالـCI (مقروء من الوركفلو نفسه، مش وصف مكتوب بالإيد)، وإن `reseal` بيسأل الفحص والبوابة
 * قبل أي بصمة.
 *
 * التشغيل: node tools/code-guardian/gate.test.mjs
 */
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { mkdtempSync, mkdirSync, writeFileSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import test from 'node:test';
import { gate, gateWiring, artifactProblem, resealBaselineEntry } from './lib/guard.mjs';

const here = new URL('.', import.meta.url);
const baseline = JSON.parse(readFileSync(new URL('./baseline.json', import.meta.url), 'utf8'));
const V = (code, path) => ({ code, path });

function run(args) {
  try {
    const out = execFileSync('node', [new URL('./guardian.mjs', import.meta.url).pathname, ...args], { encoding: 'utf8', stdio: 'pipe' });
    return { code: 0, out };
  } catch (e) {
    return { code: e.status, out: String(e.stdout || '') + String(e.stderr || '') };
  }
}

test('مخالفة مسجّلة بتعدّي، وجديدة بتفشل', () => {
  const base = { entries: [V('PROTECTED_MODIFIED', 'a.kt')] };
  assert.equal(gate([V('PROTECTED_MODIFIED', 'a.kt')], base).ok, true);
  const bad = gate([V('PROTECTED_MODIFIED', 'a.kt'), V('PROTECTED_MODIFIED', 'b.kt')], base);
  assert.equal(bad.ok, false);
  assert.deepEqual(bad.unknown.map((u) => u.path), ['b.kt']);
});

test('نوع المخالفة بيفرق: نفس الملف بنوع تاني مخالفة جديدة', () => {
  const base = { entries: [V('PROTECTED_MODIFIED', 'a.kt')] };
  const r = gate([V('PROTECTED_DELETED', 'a.kt')], base);
  assert.equal(r.ok, false, 'حذف ملف مسجّل كتعديل مش نفس الحاجة');
});

test('المسجّلة اللي اتصلحت بتتبلّغ، مش بتعدّي في السكات', () => {
  const base = { entries: [V('PROTECTED_MODIFIED', 'a.kt'), V('PROTECTED_MODIFIED', 'b.kt')] };
  const r = gate([V('PROTECTED_MODIFIED', 'a.kt')], base);
  assert.equal(r.ok, true);
  assert.deepEqual(r.stale.map((s) => s.path), ['b.kt']);
});

test('القاعدة اتجدّدت على main، والعدد القديم محفوظ في الملف', () => {
  // التجديد مشحي مش مخفي: عدد المخالفات اللي كانت قبل التجديد مكتوب، ومفيش سطر ضاع بصمت.
  // سطور RESEAL هي سجل الترقية (مين عملها وبأي كوميت)، مش مخالفة مسجّلة.
  const violations = baseline.entries.filter((e) => e.code !== 'RESEAL');
  assert.equal(violations.length, 0, 'فيه مخالفات مسجّلة تاني بعد التجديد');
  for (const e of baseline.entries.filter((x) => x.code === 'RESEAL')) {
    assert.ok(e.by && e.since, 'سطر RESEAL ناقص: ' + JSON.stringify(e));
  }
  assert.equal(baseline.previous_count, 25, 'عدد المخالفات القديمة اتغيّر من غير ما حد يقول');
  assert.match(String(baseline.renewed_at || ''), /^\d{4}-\d{2}-\d{2}$/, 'مفيش تاريخ تجديد');
  assert.ok(String(baseline.renewed_because || '').length > 30, 'مفيش سبب للتجديد');
});

test('تقرير الحارس بيقول الحقيقة عن وصل البوابة بالـCI', () => {
  /* الدرس (٣٠ ديسمبر): `README` كان بيقول «مربوط بالـCI كبوابة» و`grep` على الوركفلوات مالقاش
     ولا نداء لـ`gate`. الوصف بقى مقروء من ملفات الوركفلو نفسها، فمستحيل يفضل صح وهو غلط. */
  const workflow = readFileSync(new URL('../../.github/workflows/ci-test.yml', import.meta.url), 'utf8');
  const hasStep = /guardian\.mjs['"]?\s+gate\b/.test(workflow);
  const r = run(['check', '--json']);
  const limits = JSON.parse(r.out).limits.join('\n');
  if (hasStep) assert.match(limits, /البوابة موصولة بالـCI/);
  else assert.match(limits, /البوابة مش موصولة/);
});

test('reseal مش بيغطي مخالفة: بيسأل الفحص والبوابة قبل أي بصمة', () => {
  /* الترقية بتبصم الشجرة زي ما هي. لو اشتغلت على مخالفة، بصمة جديدة بتغطي تعديل مش مسموح،
     والحارس يبقى ورق. */
  const src = readFileSync(new URL('./guardian.mjs', import.meta.url), 'utf8');
  const fn = src.slice(src.indexOf('function commandReseal'), src.indexOf('function main'));
  assert.match(fn, /runCheck\(/, 'reseal مش بيفحص قبل ما يبصم');
  assert.match(fn, /gate\(/, 'reseal مش بيستخدم قرار البوابة');
  assert.doesNotMatch(fn, /artifactProblem|resealOwned/, 'reseal لسه بيعمل استثناء بدل ما يرفض كل مخالفة');
  const ota = src.slice(src.indexOf('function commandOtaCheck'), src.indexOf('function commandRecord'));
  assert.match(ota, /artifactProblem/, 'ota-check مش بيتحقق من منشأ الحزمة');
  assert.match(src, /command === 'ota-check'/, 'أمر ota-check مش متسجل في الـ CLI');
  assert.match(fn, /EXIT_VIOLATION/, 'reseal مش بيرفض');
  assert.ok(fn.indexOf('runCheck(') < fn.indexOf('buildRegistry('), 'الفحص لازم يبقى قبل البصمة');
  // سطر RESEAL مايتكتبش لو البصمة زي ما هي: كان بيحرّك main بعد كل إصدار من غير سبب.
  assert.match(fn, /if \(!changed\)/, 'مفيش تفريق بين ترقية بغيّرت البصمة وترقية لا');
});

test('كود الحارس نفسه مش بيعتمد على baseline: لازم إذن guard:true', () => {
  // القاعدة في commandGate: أي مخالفة على مسار جوه tools/code-guardian أو على البصمة،
  // ومش مغطّاة بإذن فيه guard:true، بتفشل البوابة — حتى لو السطر مسجّل في baseline.json.
  const src = readFileSync(new URL('./guardian.mjs', import.meta.url), 'utf8');
  const fn = src.slice(src.indexOf('function commandGate'), src.indexOf('function main'));
  assert.match(fn, /isGuardPath/, 'commandGate مش بيفرّق مسارات الحارس');
  assert.match(fn, /authorizationCovers/, 'commandGate مش بيقرا الأذونات');
  assert.match(fn, /auth\.guard !== true|guard !== true|authorizationCovers\(a,/, 'مفيش شرط guard:true');
  assert.match(fn, /verdict\.ok && unsealed\.length === 0/, 'القرار مش بيعتمد على المخالفات غير المأذونة');
});

test('مفيش أمر بيعيد بصم كود الحارس', () => {
  const src = readFileSync(new URL('./guardian.mjs', import.meta.url), 'utf8');
  assert.doesNotMatch(src, /reseal-guard|resealGuard|commandResealGuard/, 'رجعت قدرة إعادة البصم');
});

test('أمر البوابة موجود وبيشتغل', () => {
  /* الخطوة اللي بتشغّله في الـCI ملك الوركفلو مش الحارس: الحارس بيعرض الأمر، والتقرير بيقول
     إذا كان في وركفلو بيناديه. */
  const r = run(['gate']);
  assert.ok(r.code === 0 || r.code === 2, 'البوابة لازم ترجع 0 أو 2، مش ' + r.code);
  assert.match(r.out, /الحارس: \d+ مخالفة/);
});

test('gateWiring: بيرجع مين بينادي البوابة، ومفيش نداء = فاضي', () => {
  const dir = mkdtempSync(join(tmpdir(), 'nv-wire-'));
  mkdirSync(join(dir, '.github/workflows'), { recursive: true });
  const wf = join(dir, '.github/workflows/ci-test.yml');
  writeFileSync(wf, 'run: node tools/code-guardian/guardian.mjs gate\n');
  assert.deepEqual(gateWiring(dir).wired, ['ci-test.yml']);
  writeFileSync(wf, 'run: echo nothing\n');
  assert.deepEqual(gateWiring(dir).wired, []);
  assert.equal(gateWiring(join(dir, 'nope')).scanned, false, 'مجلد مش موجود لازم يبان إنه مش مقروء');
  rmSync(dir, { recursive: true, force: true });
});

test('artifactProblem: الماتيفست والحزمة اللي هو بيشاور عليها بس', () => {
  // مطابقة البصمة بتبني سلامة البايتات، مش الإذن: لازم الملف يكون هو اللي الماتيفست بيشاور عليه.
  const dir = mkdtempSync(join(tmpdir(), 'nv-art-'));
  mkdirSync(join(dir, 'ota/bundles'), { recursive: true });
  const body = Buffer.from('bundle-bytes');
  writeFileSync(join(dir, 'ota/bundles/b.zip'), body);
  const sha = createHash('sha256').update(body).digest('hex');
  const pointer = (b) => writeFileSync(join(dir, 'ota/ota.json'), JSON.stringify({ bundle: b }));
  pointer({ path: 'ota/bundles/b.zip', size: body.length, sha256: sha });
  // المنشأ بيتقرا من git: كوميت الوركفلو بكاتبه.
  const git = (...a) => execFileSync('git', ['-C', dir, ...a], { encoding: 'utf8' });
  git('init', '-q');
  git('add', '-A');
  git('-c', 'user.name=Nova release', '-c', 'user.email=nova@localhost', 'commit', '-qm', 'OTA: bundle Nova-web-v224-b1429-m1321 (public, read from raw)');
  assert.equal(artifactProblem(dir, 'ota/ota.json'), null, 'ماتيفست مطابق');
  assert.equal(artifactProblem(dir, 'ota/bundles/b.zip'), null, 'الحزمة اللي الماتيفست بيشاور عليها');
  writeFileSync(join(dir, 'ota/bundles/old.zip'), 'x');
  assert.match(String(artifactProblem(dir, 'ota/bundles/old.zip')), /مش الحزمة/);
  assert.match(String(artifactProblem(dir, 'ai-agent/index.html')), /مش من إخراج البناء/);
  pointer({ path: 'ota/bundles/b.zip', size: body.length, sha256: 'a'.repeat(64) });
  assert.match(String(artifactProblem(dir, 'ota/ota.json')), /بصمة الحزمة مش مطابقة/);
  pointer({ path: 'ota/bundles/missing.zip', size: 1, sha256: sha });
  assert.match(String(artifactProblem(dir, 'ota/ota.json')), /مش موجودة/);
  pointer({ path: '../evil.zip', size: 1, sha256: sha });
  assert.match(String(artifactProblem(dir, 'ota/ota.json')), /برّه ota\/bundles/);
  // منشأ غلط: كوميت بكاتب تاني (أو بلا git خالص) مش إخراج بناء معتمد.
  pointer({ path: 'ota/bundles/b.zip', size: body.length, sha256: sha });
  writeFileSync(join(dir, 'ota/ota.json'), JSON.stringify({ bundle: { path: 'ota/bundles/b.zip', size: body.length, sha256: sha }, x: 1 }));
  git('add', '-A');
  git('-c', 'user.name=someone', '-c', 'user.email=s@x', 'commit', '-qm', 'edit the pointer by hand');
  assert.match(String(artifactProblem(dir, 'ota/ota.json')), /مش كوميت بناء حزمة/);
  rmSync(dir, { recursive: true, force: true });
});

test('resealBaselineEntry: سطر ترقية بس لما البصمة تتغيّر', () => {
  assert.equal(resealBaselineEntry({ entries: [{ code: 'RESEAL', path: 'x' }] }, { changed: false, by: 't', head: 'abc' }), null);
  const next = resealBaselineEntry({ entries: [{ code: 'PROTECTED_MODIFIED', path: 'a' }] }, { changed: true, by: 't', head: 'abc', at: 'now' });
  assert.equal(next.entries.filter((e) => e.code === 'RESEAL').length, 1, 'سطر ترقية واحد');
  assert.equal(next.entries.filter((e) => e.code === 'PROTECTED_MODIFIED').length, 1, 'المخالفات المسجّلة بتفضل');
  assert.equal(next.entries.at(-1).by, 't');
  assert.equal(next.entries.at(-1).since, 'abc');
});

test('البصمة فيها ملفات متتبَّعة بس — مش مخرجات بناء محلية', () => {
  // الدرس (23 ديسمبر): البصمة اتبنت من الشجرة المحلية، وفيها libarzphon.so وlibnova_g2p.so
  // اللي بيتولدوا في البناء ومش متتبَّعين، فالـCI شافهم PROTECTED_DELETED والبوابة بقت حمرا
  // وأنا محلي أخضر. البصمة لازم تتبني من ملفات git بس.
  const seal = JSON.parse(readFileSync(new URL('./seal.json', import.meta.url), 'utf8'));
  const paths = [...new Set((seal.files || []).map((f) => f.path))];
  assert.ok(paths.length > 0, 'البصمة فاضية');
  const root = new URL('../../', import.meta.url).pathname;
  const tracked = new Set(
    execFileSync('git', ['-C', root, 'ls-files', '--', ...paths], { encoding: 'utf8', maxBuffer: 16 * 1024 * 1024 })
      .split('\n')
      .filter(Boolean)
  );
  // مكتبات .so مخرجات بناء: مش موجودة في كل نسخة، فغيابها مش عيب في البصمة.
  const untracked = paths.filter((p) => !p.endsWith('.so') && !tracked.has(p));
  assert.deepEqual(untracked, [], 'ملفات في البصمة مش متتبَّعة في git (هتفشل في الـCI): ' + untracked.join(', '));
});
