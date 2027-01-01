/* بناء حزمة ثيم: من JSON لحزمة موقّعة، والفحص قبل الكتابة.
 *
 * التشغيل: node --test ai-agent/pkg-theme.test.mjs
 *
 * اللي بيتأكد منه فعليًا: الثيم الكامل بيطلع منه بيان موقّع بيتحقق منه بنفس أداة التوقيع،
 * والثيم الناقص token بيوقف البناء وباسم المفتاح الناقص، والمعرّف الغلط بيوقف البناء.
 *
 * اللي مابيتأكدش منه: إن الصفحة بترسم الثيم على الموبايل — ده محتاج جهاز.
 */
import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import { mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import test from 'node:test';

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, '..');
const keyTool = join(root, 'scripts/pkg-key.mjs');
const themeTool = join(root, 'scripts/pkg-theme.mjs');
const sample = join(root, 'qa/pkg-fixtures/theme-pack/theme.json');

function run(script, args) {
    return execFileSync(process.execPath, [script, ...args], { cwd: root, encoding: 'utf8' });
}

function failure(fn) {
    try {
        fn();
    } catch (e) {
        return String(e.stdout || '') + String(e.stderr || '') + String(e.message || '');
    }
    return null;
}

function key(dir) {
    const out = join(dir, 'key.pem');
    const printed = run(keyTool, ['generate', '--out', out]);
    return { path: out, pub: printed.trim().split('\n').pop() };
}

test('ثيم كامل بيطلع حزمة موقّعة والتحقق بيقبلها', () => {
    const dir = mkdtempSync(join(tmpdir(), 'pkgtheme-'));
    const k = key(dir);
    const out = join(dir, 'pkg');
    const printed = run(themeTool, [
        'build', sample,
        '--id', 'design.orbit_night',
        '--version', '1',
        '--min-platform', '1400',
        '--key', k.path,
        '--out', out,
    ]);
    assert.match(printed, /design\.orbit_night/);
    const manifest = readFileSync(join(out, 'manifest.txt'), 'utf8');
    assert.match(manifest, /^format 1\nid design\.orbit_night\ntype design\nversion 1\nmin_platform 1400\n/);
    assert.match(manifest, /\nfile theme\.json \d+ [0-9a-f]{64}\n/);
    assert.match(manifest, /\nsignature [A-Za-z0-9+/=]+\n$/);
    const verified = run(keyTool, ['verify', join(out, 'manifest.txt'), '--pub', k.pub]);
    assert.match(verified, /التوقيع سليم/);
});

test('ثيم ناقص token بيوقف البناء وباسم المفتاح', () => {
    const dir = mkdtempSync(join(tmpdir(), 'pkgtheme-'));
    const k = key(dir);
    const broken = join(dir, 'theme.json');
    writeFileSync(broken, readFileSync(sample, 'utf8').replace(/\s*"motion": "240ms",/, ''));
    const why = failure(() => run(themeTool, [
        'build', broken, '--id', 'design.broken', '--version', '1',
        '--min-platform', '1400', '--key', k.path, '--out', join(dir, 'out'),
    ]));
    assert.ok(why, 'البناء نجح وثيم ناقص');
    assert.match(why, /motion/);
});

test('معرّف غلط أو نسخة صفر بيوقفوا البناء', () => {
    const dir = mkdtempSync(join(tmpdir(), 'pkgtheme-'));
    const k = key(dir);
    const badId = failure(() => run(themeTool, [
        'build', sample, '--id', 'orbit', '--version', '1',
        '--min-platform', '1400', '--key', k.path, '--out', join(dir, 'o1'),
    ]));
    assert.ok(badId && /design\./.test(badId), 'معرّف مش على الشكل عدّى');

    const badVersion = failure(() => run(themeTool, [
        'build', sample, '--id', 'design.xtest', '--version', '0',
        '--min-platform', '1400', '--key', k.path, '--out', join(dir, 'o2'),
    ]));
    assert.ok(badVersion && /نسخة الحزمة/.test(badVersion), "نسخة صفر عدّت");
});

test('حزمة الثيم التجريبية المثبتة في الريبو موقّعة ومتحققة', () => {
    const pub = readFileSync(join(root, 'qa/pkg-fixtures/test-public.b64'), 'utf8').trim();
    const out = run(keyTool, ['verify', join(root, 'qa/pkg-fixtures/theme-pack/manifest.txt'), '--pub', pub]);
    assert.match(out, /التوقيع سليم/);
    const manifest = readFileSync(join(root, 'qa/pkg-fixtures/theme-pack/manifest.txt'), 'utf8');
    assert.match(manifest, /id design\.orbit_night/);
});

test('الثيم التجريبي في الريبو فيه كل مفاتيح الثيم المبني', () => {
    const theme = JSON.parse(readFileSync(sample, 'utf8'));
    const src = readFileSync(join(root, 'app/src/main/java/com/builder/htmlapp/theme/NovaThemes.java'), 'utf8');
    const m = src.match(/theme\("classic"[\s\S]*?t\(([\s\S]*?)\)\);/);
    const need = [...m[1].matchAll(/"([a-z0-9-]+)",\s*"/g)].map((x) => x[1]);
    assert.ok(need.length >= 20, 'مفاتيح الثيم اتقرت ناقصة');
    const missing = need.filter((k) => !theme.tokens[k]);
    assert.deepEqual(missing, [], 'الثيم التجريبي ناقص مفاتيح');
});
