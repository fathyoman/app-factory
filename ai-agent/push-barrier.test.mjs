import test from 'node:test';
import assert from 'node:assert/strict';
import { parseCiRunId, duplicatedAddedLines, resolveToken, resolveRepo } from '../scripts/push-barrier.mjs';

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
