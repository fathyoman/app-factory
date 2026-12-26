/* Test: لما المهمة تقف على تطبيق، الرسالة تقول اللي المستخدم طلبه — مش باكدج وقعت عليه.
 * ٢٦ ديسمبر (فتحي، «كلرنوت»): نوفا قالت «التطبيق com.fathyoman.aiagent مش مسموح لنوفا» —
 * يعني اتهمت نفسها، لأن policyStop كانت بتاخد الباكدج اللي في المقدمة وقت الوقوف.
 * Run: node --test ai-agent/app-target-message.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const core = readFileSync(join(here, '..', 'app/src/main/java/com/builder/htmlapp/engine/AgentCore.kt'), 'utf8');
const ui = readFileSync(join(here, '..', 'app/src/main/java/com/builder/htmlapp/NovaUiController.java'), 'utf8');
const gate = readFileSync(join(here, '..', 'app/src/main/java/com/builder/htmlapp/engine/AppLaunchGate.kt'), 'utf8');

test('policyStop بتستثني شاشة نوفا نفسها', () => {
  const i = core.indexOf('private fun policyStop');
  assert.ok(i > 0, 'policyStop مش موجودة');
  const seg = core.slice(i, i + 1200);
  assert.match(seg, /selfPackage\(\)/, 'مابتفرّقش بين نوفا نفسها وبين تطبيق المستخدم');
  assert.match(seg, /pkg == self\) return null/, 'شاشة نوفا لسه بتوقف المهمة');
});

test('الرسالة بتقول اسم اللي طلبه، ومفيش باكدج من الشاشة لما الاسم معروف', () => {
  const i = core.indexOf('private fun policyStop');
  const seg = core.slice(i, i + 1200);
  assert.match(seg, /targetApp/, 'الرسالة مش بتستخدم اسم التطبيق المطلوب');
  assert.match(seg, /asked\.isNotEmpty\(\) -> "تطبيق «" \+ asked/, 'الاسم مش أولوية في الرسالة');
});

test('«مش موجود» مفصولة عن «مش مسموح»', () => {
  assert.match(core, /private fun notInstalledStop/, 'مفيش رسالة «مالقيتوش»');
  assert.match(core, /private fun notAllowedStop/, 'مفيش رسالة «موجود بس مقفول»');
  assert.match(core, /if \(targetPkg\.isBlank\(\)\) notInstalledStop\(targetApp\) else notAllowedStop\(targetApp\)/,
    'الاتنين مش مفصولين على وجود التطبيق');
});

test('الحزمة بتتحل من غير فلتر «مسموح» عشان نفرّق الحالتين', () => {
  assert.match(gate, /fun installedPackage\(ctx: Context, name: String\): String\?/, 'installedPackage مش موجودة');
  assert.match(gate, /pick\(cands, name, cands\.map \{ it\.pkg \}\.toSet\(\)\)/, 'installedPackage بتفلتر بالمسموح');
  assert.match(ui, /public String packageOf\(String name\)/, 'الواجهة مش موصّلة بـpackageOf');
  assert.match(ui, /public String selfPackage\(\)/, 'الواجهة مش موصّلة بـselfPackage');
});
