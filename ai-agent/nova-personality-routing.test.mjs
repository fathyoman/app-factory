/* Shared turn-aware persona routing for keyboard, dictation, voice and Live. */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const html = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const engineText = readFileSync(new URL('./personality-engine.js', import.meta.url), 'utf8');
const asset = JSON.parse(readFileSync(new URL('../app/src/main/assets/persona.json', import.meta.url), 'utf8'));
const start = html.indexOf('function personaLead(){');
const end = html.indexOf('\n/* سياق اليوم:', start);
assert.ok(start >= 0 && end > start, 'turn-aware personaLead boundaries missing');
const helper = html.slice(start, end);

const ctx = vm.createContext({
  console,
  window: {},
  personaCfg: () => asset,
  personaName: () => ctx.personaCfg().name,
  readPersonalityProfile: () => asset,
  capRegistryLine: () => '',
  capRegistry: () => ({ capabilities: [] }),
  TOOLS: [],
  nvSelfKernel: () => ''
});
ctx.window = ctx;
vm.runInContext(engineText, ctx);
ctx.NovaPersonality = ctx.window.NovaPersonality;
vm.runInContext(helper, ctx);

test('execution cues reach the shared persona lead', () => {
  const lead = ctx.personaLead('اعملها انت وابدأ التنفيذ');
  assert.ok(lead.includes('ابدأ بالخطوة العملية'));
  assert.ok(lead.includes('تحقق من النتيجة'));
});

test('explanation questions are not misread as device-action requests', () => {
  const lead = ctx.personaLead('اشرحلي ازاي افتح التطبيق');
  assert.ok(lead.includes('اشرح المعنى والطريقة'));
  assert.ok(!lead.includes('ابدأ بالخطوة العملية'));
});

test('an Egyptian correction changes the shared behavior without repeating the old answer', () => {
  const lead = ctx.personaLead('لا، ده مش قصدي، انت فاهمني غلط');
  assert.ok(lead.includes('عدّل تفسيرك فورًا'));
});

test('legacy native bridges keep their selected persona when structured profile is unavailable', () => {
  ctx.personaCfg = () => ({ ...asset, name: asset.nameOptions[0] });
  ctx.readPersonalityProfile = () => ({});
  const lead = ctx.personaLead('اعملها انت');
  assert.ok(lead.startsWith('أنت "' + asset.nameOptions[0] + '"'));
  assert.ok(lead.includes('ابدأ بالخطوة العملية'));
  ctx.personaCfg = () => asset;
  ctx.readPersonalityProfile = () => asset;
});

test('without a current user turn the shared persona remains stable', () => {
  ctx.personaCfg = () => asset;
  ctx.readPersonalityProfile = () => asset;
  const lead = ctx.personaLead();
  assert.ok(lead.includes('أنت "نوفا"'));
  assert.ok(!lead.includes('المقصود تنفيذ'));
});

test('the actual send path supplies its current text to the shared persona lead', () => {
  assert.ok(html.includes('lead:personaLead(userSaid)'), 'send() is not passing the original user text');
  assert.ok(html.includes('var userSaid=text,visionFieldsTxt='), 'original user text is not captured before attachment enrichment');
  assert.ok(html.includes('var identityTurn=typedPersonality(source,voiceOn,liveOn,rawTyped)'),
    'typed identity route disappeared');
  assert.ok(!helper.includes('runTool(') && !helper.includes('executeTool(') && !helper.includes('requestPermissions(') && !helper.includes('Android.openApp('),
    'personality guidance must not execute tools or change permissions');
});
