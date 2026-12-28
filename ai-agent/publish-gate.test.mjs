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

const here = dirname(fileURLToPath(import.meta.url));
const wf = readFileSync(join(here, '..', '.github', 'workflows', 'publish-release.yml'), 'utf8');

function jqProgram() {
  const at = wf.indexOf('jq -r --arg me "$GITHUB_RUN_ID" \'');
  assert.ok(at > 0, 'فلتر استبعاد تشغيل النشر الحالي مش موجود');
  const marker = 'jq -r --arg me "$GITHUB_RUN_ID" \'';
  const start = at + marker.length;
  const end = wf.indexOf("' /tmp/bad-checks.txt", start);
  assert.ok(end > start, 'نهاية فلتر فحوصات النشر مش موجودة');
  return wf.slice(start, end);
}

/* Mirror the small jq filter in JavaScript so this test has no jq binary dependency.
   The assertions below also pin the workflow's actual filter clauses. */
function run(checks, me) {
  const filter = jqProgram();
  for (const clause of [
    'contains("/actions/runs/" + $me + "/") | not',
    'test("publish"; "i") | not',
    '.conclusion != null',
    '.conclusion != "success"',
    '.conclusion != "neutral"',
    '.conclusion != "skipped"'
  ]) assert.ok(filter.includes(clause), 'فلتر النشر ناقص: ' + clause);
  return checks.filter(c => {
    const url = String(c.details_url || '');
    const isCurrent = url.includes('/actions/runs/' + me + '/');
    const isPublish = /publish/i.test(String(c.name || ''));
    const badConclusion = c.conclusion != null &&
      !['success', 'neutral', 'skipped'].includes(c.conclusion);
    return !isCurrent && !isPublish && badConclusion;
  }).map(c => String(c.name || '') + ' => ' + String(c.conclusion));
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
