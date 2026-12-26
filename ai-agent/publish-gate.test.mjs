/* Test: بوابة النشر ماتقفلش الكوميت بسبب محاولة نشر قديمة فاشلة، والتاج لازم يطابق versionCode.
 * ٢٦ ديسمبر: محاولة نشر بالتاج الافتراضي الغلط (v1.0-1018) فشلت، فبقى على الكوميت check-run
 * «publish => failure»، والمحاولة الصح بعده اترفضت بـ«checks ... are not green».
 * Run: node --test ai-agent/publish-gate.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { execFileSync } from 'node:child_process';

const here = dirname(fileURLToPath(import.meta.url));
const wf = readFileSync(join(here, '..', '.github', 'workflows', 'publish-release.yml'), 'utf8');

function jqProgram() {
  const at = wf.indexOf('jq -r --arg me "$GITHUB_RUN_ID" \'');
  assert.ok(at > 0, 'برنامج jq مش موجود');
  const start = wf.indexOf("'", at + 30) + 1;
  const end = wf.indexOf("' /tmp/checks.json", start);
  assert.ok(end > start, 'نهاية برنامج jq مش موجودة');
  return wf.slice(start, end);
}

function run(checks, me) {
  const out = execFileSync('jq', ['-r', '--arg', 'me', String(me), jqProgram()],
    { input: JSON.stringify({ total_count: checks.length, check_runs: checks }), encoding: 'utf8' });
  return out.split('\n').filter(Boolean);
}

const failedPublish = { name: 'publish', conclusion: 'failure', details_url: 'https://x/actions/runs/111/' };
const failedCi = { name: 'CI unit tests', conclusion: 'failure', details_url: 'https://x/actions/runs/222/' };
const okCi = { name: 'CI unit tests', conclusion: 'success', details_url: 'https://x/actions/runs/333/' };
const currentRun = { name: 'publish', conclusion: null, details_url: 'https://x/actions/runs/999/' };

test('فشل نشر قديم على نفس الكوميت مايقفلش النشر', () => {
  const bad = run([failedPublish, okCi, currentRun], 999);
  assert.deepEqual(bad, [], 'محاولة نشر قديمة فاشلة لسه بتوقف النشر: ' + JSON.stringify(bad));
});

test('فشل CI على نفس الكوميت لسه بيوقف النشر', () => {
  const bad = run([failedPublish, failedCi, okCi], 999);
  assert.equal(bad.length, 1, 'المفروض فشل واحد بس: ' + JSON.stringify(bad));
  assert.match(bad[0], /CI unit tests => failure/);
});

test('التشغيل الحالي (لسه شغال) مايتحسبش فشل', () => {
  const bad = run([okCi, { name: 'publish', conclusion: null, details_url: 'https://x/actions/runs/999/' }], 999);
  assert.deepEqual(bad, []);
});

test('التاج إجباري ومن غير افتراضي مضلّل', () => {
  const block = wf.slice(wf.indexOf('      tag:'), wf.indexOf('      title:'));
  assert.ok(/required:\s*true/.test(block), 'التاج مش إجباري');
  assert.ok(!/default:/.test(block), 'لسه فيه default للتاج (كان v1.0-1018 الغلط)');
  assert.ok(/versionCode/.test(block), 'الوصف مش بيقول إن التاج لازم يحمل رقم النسخة');
});

test('العنوان بيرجع للتاج لو فاضي', () => {
  assert.ok(/--title "\$\{\{ inputs\.title \|\| inputs\.tag \}\}"/.test(wf), 'العنوان مش بيرجع للتاج');
});
