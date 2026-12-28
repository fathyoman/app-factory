/* Cross-modality adaptation: same turn cues for keyboard, voice and Live. */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const pageText = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const engineText = readFileSync(new URL('./personality-engine.js', import.meta.url), 'utf8');
const asset = JSON.parse(readFileSync(new URL('../app/src/main/assets/persona.json', import.meta.url), 'utf8'));
const start = pageText.indexOf('function personaLeadForTurn(userText){');
const end = pageText.indexOf('\n/* سياق اليوم:', start);
assert.ok(start >= 0 && end > start, 'personaLeadForTurn boundaries missing');
const helper = pageText.slice(start, end);

const ctx = vm.createContext({
  personaLead: () => 'BASE_PERSONA',
  readPersonalityProfile: () => asset,
  window: {}
});
vm.runInContext(engineText, ctx);
ctx.window.NovaPersonality = ctx.NovaPersonality;
vm.runInContext(helper, ctx);

test('urgency changes response style without changing the task or granting tools', () => {
  const out = ctx.personaLeadForTurn('أنا مستعجل، الوقت بيجري');
  assert.ok(out.startsWith('BASE_PERSONA'));
  assert.ok(out.includes('قدّم المطلوب أو الخطوة الأهم الأول'));
  assert.ok(!out.includes('نفّذ أداة') && !out.includes('صلاحية جديدة'));
});

test('frustration is handled calmly and neutral text is not labeled as frustration', () => {
  const upset = ctx.personaLeadForTurn('أنا جبت آخري من كتر اللف');
  assert.ok(upset.includes('رد بهدوء وادخل في الحل'));
  const neutral = ctx.personaLeadForTurn('هات الساعة');
  assert.ok(!neutral.includes('لو فيه ضيق فعلا'));
});

test('the final send prompt receives the current user turn, including voice and Live paths', () => {
  assert.ok(pageText.includes('lead:personaLeadForTurn(_t)'), 'send() does not use turn-aware persona lead');
  assert.ok(pageText.includes('function typedPersonality(source, voiceReplies, live, text)'), 'typed personality gate disappeared');
  assert.ok(pageText.includes("if(source!=='typed'||voiceReplies||live||!window.NovaPersonality){return null;}"),
    'typed-only gate changed unexpectedly');
  assert.ok(!helper.includes('voiceReplies') && !helper.includes('liveOn'),
    'shared adaptation must not exclude voice or Live');
});
