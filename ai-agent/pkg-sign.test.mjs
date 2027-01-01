/* أداة مفاتيح وتوقيع الحزم: توليد · توقيع · تحقق.
 *
 * التشغيل: node --test ai-agent/pkg-sign.test.mjs
 *
 * اللي بيتأكد منه فعليًا: الأداة بتولّد مفتاح، وبتوقّع بيان، والتحقق بيقبله، وأي تغيير في
 * البيان بعد التوقيع بيترفض. وإن الأمر generate مابيطبعش المفتاح الخاص ومابيكتبش فوق مفتاح موجود.
 *
 * اللي مابيتأكدش منه: إن كوتلن بيقرا نفس التوقيع — ده في PkgSignTest (بيتحقق من بيان موقّع
 * بالأداة دي، فالاتنين بيتقابلوا في الـCI).
 */
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { mkdtempSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import test from 'node:test';

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, '..');
const tool = join(root, 'scripts/pkg-key.mjs');

function run(args) {
    return execFileSync(process.execPath, [tool, ...args], { cwd: root, encoding: 'utf8' });
}

const MANIFEST = `format 1
id design.demo
type design
version 1
min_platform 1400
permission android.permission.INTERNET
file tokens.json 512 0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef
`;

test('توليد مفتاح: بيطبع المفتاح العام بس، والخاص بيتكتب في ملف مقفول', () => {
    const dir = mkdtempSync(join(tmpdir(), 'pkgkey-'));
    const out = join(dir, 'key.pem');
    const printed = run(['generate', '--out', out]);
    assert.ok(!printed.includes('PRIVATE KEY'), 'الأمر طبع المفتاح الخاص!');
    assert.match(printed, /المفتاح العام/);
    const pub = printed.trim().split('\n').pop();
    assert.match(pub, /^[A-Za-z0-9+/=]{40,}$/, 'المفتاح العام مش base64');
    const mode = statSync(out).mode & 0o777;
    assert.equal(mode, 0o600, 'صلاحية ملف المفتاح الخاص مش 600');
    // مفتاح تاني على نفس المسار مرفوض: كل الحزم القديمة هتبقى مرفوضة لو اتغيّر.
    assert.throws(() => run(['generate', '--out', out]));
});

test('توقيع بيان ثم التحقق منه بنفس المفتاح', () => {
    const dir = mkdtempSync(join(tmpdir(), 'pkgkey-'));
    const key = join(dir, 'key.pem');
    const pub = run(['generate', '--out', key]).trim().split('\n').pop();
    const manifest = join(dir, 'm.txt');
    writeFileSync(manifest, MANIFEST);
    run(['sign', manifest, '--key', key]);
    const signed = readFileSync(manifest, 'utf8');
    assert.match(signed, /\nsignature [A-Za-z0-9+/=]+\n$/, 'سطر التوقيع مش موجود أو شكله غلط');
    const out = run(['verify', manifest, '--pub', pub]);
    assert.match(out, /التوقيع سليم/);
});

test('أي تغيير بعد التوقيع بيترفض', () => {
    const dir = mkdtempSync(join(tmpdir(), 'pkgkey-'));
    const key = join(dir, 'key.pem');
    const pub = run(['generate', '--out', key]).trim().split('\n').pop();
    const manifest = join(dir, 'm.txt');
    writeFileSync(manifest, MANIFEST);
    run(['sign', manifest, '--key', key]);
    const tampered = readFileSync(manifest, 'utf8').replace('version 1', 'version 2');
    writeFileSync(manifest, tampered);
    let failed = false;
    try {
        run(['verify', manifest, '--pub', pub]);
    } catch (e) {
        failed = true;
        assert.equal(e.status, 1, 'الأمر خرج بكود غير 1');
        assert.match(String(e.stdout || ''), /التوقيع مش مطابق/, 'السبب مش مكتوب');
    }
    assert.ok(failed, 'التحقق قبل بيان متغيّر');
});

test('البيان التجريبي اللي في الريبو موقّع ومتحقق', () => {
    const pub = readFileSync(join(root, 'qa/pkg-fixtures/test-public.b64'), 'utf8').trim();
    const out = run(['verify', join(root, 'qa/pkg-fixtures/sample.manifest'), '--pub', pub]);
    assert.match(out, /التوقيع سليم/);
});
