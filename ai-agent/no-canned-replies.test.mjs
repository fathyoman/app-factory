/* مفيش رد جاهز على كلمة (٢٤ ديسمبر).
 * فتحي: «لما كلمتها في رسالة تانية لقيتها فاهمة السياق… بس الوحش لما تكون في موضوع
 * وتلاقي كلمة مثبتة عليها، ترد رد جاهز وتخرجني بره الموضوع. عايز كل رسالة تفكر فيها».
 * الحل: البوابات الأربع بقت تحقن الحالة الحقيقية في السياق، والموديل يرد. */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

test('بوابة الحزم مابتردش رد جاهز — بتحقن الحالة', () => {
  const at = page.indexOf("if(_t&&!pendingAttach&&nvOtaAsk(_t)){");
  assert.ok(at > 0, 'البوابة مش موجودة');
  const seg = page.slice(at, at + 1200);
  assert.ok(!/addMsg\('bot',_oa\)/.test(seg), 'لسه بيرد رد جاهز');
  assert.match(seg, /NV_FACTS\.push\('حالة الحزم/, 'مش بيحقن الحالة');
});

test('بوابة الفحص والإصلاح والتشخيص كمان بتحقن', () => {
  assert.match(page, /NV_FACTS\.push\('قدرة فحص الحزمة/);
  assert.match(page, /NV_FACTS\.push\('حالة الإصلاح/);
  assert.match(page, /NV_FACTS\.push\('نتيجة التشخيص/);
  assert.ok(!/addMsg\('bot',_grep\)/.test(page), 'رد فحص جاهز لسه موجود');
  assert.ok(!/addMsg\('bot',_fx\)/.test(page), 'رد إصلاح جاهز لسه موجود');
  assert.ok(!/addMsg\('bot',_sd\)/.test(page), 'رد تشخيص جاهز لسه موجود');
});

test('الحقائق بتتحقن في السياق اللي الموديل بيشوفه', () => {
  assert.match(page, /if\(NV_FACTS\.length\)\{sys\+='\\n\\nحالة حقيقية من الجهاز/);
  assert.match(page, /متسيبش الموضوع اللي المستخدم فيه عشانها/);
});

test('البوابات مابتمنعش الدور: مفيش return جواها', () => {
  for (const marker of [
    "if(_t&&!pendingAttach&&nvOtaAsk(_t)){",
    "if(_t&&!pendingAttach&&nvGateAsk(_t)){",
    "if(_t&&!pendingAttach&&selfFixAsk(_t)){",
    "if(_t&&!pendingAttach&&selfDiagAsk(_t)){",
  ]) {
    const at = page.indexOf(marker);
    assert.ok(at > 0, 'مش لاقي ' + marker);
    let depth = 0, i = at, end = -1;
    for (; i < page.length; i++) {
      if (page[i] === '{') depth++;
      else if (page[i] === '}') { depth--; if (depth === 0) { end = i; break; } }
    }
    const body = page.slice(at, end);
    assert.ok(!/\breturn\b/.test(body), 'فيه return جوه ' + marker + ' — الدور بيتقطع');
  }
});
