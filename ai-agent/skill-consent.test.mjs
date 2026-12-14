import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';

const context = { window: {} };
vm.runInNewContext(readFileSync(new URL('./skill-consent.js', import.meta.url), 'utf8'), context);
const safety = context.window.NovaSkillConsent;

test('does not activate a skill unless the owner approves its exact text', async () => {
  let saved = null, preview = null;
  const result = await safety.saveApproved('ترتيب ملفاتي', 'رتب المجلد حسب النوع.', async draft => {
    preview = draft.instructions;
    return false;
  }, draft => { saved = draft; });
  assert.equal(result.cancelled, true);
  assert.equal(preview, 'رتب المجلد حسب النوع.');
  assert.equal(saved, null);
});

test('saves only after positive approval', async () => {
  let saved = null;
  const result = await safety.saveApproved('تلخيص ملاحظة', 'اعرض النقاط الأساسية فقط.', async () => true, draft => { saved = draft; });
  assert.equal(result.ok, true);
  assert.equal(saved.name, 'تلخيص ملاحظة');
});

test('rejects empty or oversized drafts before asking or writing', async () => {
  let asked = false, wrote = false;
  const confirm = () => { asked = true; return true; };
  const persist = () => { wrote = true; };
  assert.equal((await safety.saveApproved('', 'خطوة', confirm, persist)).ok, false);
  assert.equal((await safety.saveApproved('x'.repeat(41), 'خطوة', confirm, persist)).ok, false);
  assert.equal((await safety.saveApproved('اسم', 'x'.repeat(1501), confirm, persist)).ok, false);
  assert.equal(asked, false);
  assert.equal(wrote, false);
});

test('fails closed when a confirmation surface is unavailable', async () => {
  let wrote = false;
  const result = await safety.saveApproved('مهارة', 'تعليمات', null, () => { wrote = true; });
  assert.equal(result.ok, false);
  assert.equal(wrote, false);
});
