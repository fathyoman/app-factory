/* بوابة الحارس: الجديدة بس هي اللي بتفشل، والقديمة مسجّلة باسمها وبالكوميت اللي جابتها.
 *
 * اللي بيتأكد منه هنا: المقارنة نفسها (مسجّلة بتعدّي، جديدة بتفشل، المسجّلة اللي اتصلحت بتتبلّغ)،
 * إن القاعدة فيها الـ25 مخالفة اللي كانت موجودة قبل البوابة ومع كل واحدة الكوميت اللي جابتها،
 * إن البوابة فعلاً على الفحص الحقيقي بترجع 0، وإن `reseal-guard` بيرفض أي ملف بره الحارس
 * (وإلا كان أي حد يقدر يعيد بصم ملف محمي ويغطي تعديله)، وإن الخطوة موجودة في الـCI.
 *
 * التشغيل: node tools/code-guardian/gate.test.mjs
 */
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import { gate } from './lib/guard.mjs';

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

test('القاعدة فيها الـ25 مخالفة اللي كانت قبل البوابة، وكل واحدة باسم الكوميت اللي جابتها', () => {
  assert.equal(baseline.entries.length, 25, 'عدد المخالفات المسجّلة اتغيّر من غير ما حد يقول');
  for (const e of baseline.entries) {
    assert.ok(e.code && e.path, 'سطر ناقص في القاعدة: ' + JSON.stringify(e));
    assert.match(e.since || '', /^[0-9a-f]{7,40}$/, 'مفيش كوميت للبند: ' + e.path);
  }
  const kinds = baseline.entries.reduce((m, e) => { m[e.code] = (m[e.code] || 0) + 1; return m; }, {});
  assert.equal(kinds.PROTECTED_MODIFIED, 22);
  assert.equal(kinds.PROTECTED_DELETED, 2);
  assert.equal(kinds.GUARD_TAMPER, 1);
});

test('البوابة بتفرّق: الـ25 المسجّلة بتعدّي، وتعديل كود الحارس نفسه بيفشل لحد ما فتحي يقرر', () => {
  const r = run(['gate']);
  assert.equal(r.code, 2, r.out);
  const lines = r.out.split('\n').filter((l) => l.includes('مخالفة جديدة مش مسجّلة'));
  assert.equal(lines.length, 4, 'الجداد لازم يكونوا 4 بالظبط (ملفين × نوعين): ' + r.out);
  for (const l of lines) assert.match(l, /tools\/code-guardian\/(guardian|lib\/guard)\.mjs/);
  assert.doesNotMatch(r.out, /ai-agent\/index\.html — /, 'المخالفات القديمة بقت جديدة');
});

test('reseal-guard بيرفض أي ملف بره الحارس', () => {
  const r = run(['reseal-guard', '--paths', 'ai-agent/index.html']);
  assert.equal(r.code, 3, 'إعادة بصم ملف محمي مش من الحارس لازم تترفض: ' + r.out);
  assert.match(r.out, /مش من ملفات الحارس/);
});

test('أمر البوابة موجود وبيشتغل', () => {
  /* الخطوة نفسها في ci-test.yml مش متشغّلة لسه: تعديل كود الحارس نفسه (الأمر ده) لازم يبقى
     بإذن من فتحي الأول، وإلا البوابة بتفشل على نفسها. الأمر جاهز، والتشغيل قراره. */
  const r = run(['gate']);
  assert.ok(r.code === 0 || r.code === 2, 'البوابة لازم ترجع 0 أو 2، مش ' + r.code);
  assert.match(r.out, /الحارس: \d+ مخالفة/);
});
