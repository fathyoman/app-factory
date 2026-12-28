/* محرّك الشخصية: تستات على personality-engine.js نفسه، من غير اقتطاع أي مقطع من الصفحة.
 *
 * ٢٢ ديسمبر: الهارنس القديم كان بيقتطع مقطع من index.html، ولما الصفحة اتغيّرت بقى بيقع على أول
 * دالة مش موجودة (selfPreRoute، nvToolRoute، capGroupLine…)، وكان بيعلن SKIP بدل ما يقول إنه وقع.
 * الجزء اللي خرج من الصفحة هو بناء البرومبت: nvTurnPrompt، وتستّه في nova-turn-prompt.test.mjs
 * (مقارنة بالحرف مع التعبير القديم). اللي هنا — قواعد الشخصية، اللغة والطول، والهوية — بيتقاس
 * على الملف نفسه، ومحتاج من الصفحة حاجة واحدة بس: typedPersonality (بوابة «الرد المكتوب بس»).
 *
 * Run: node ai-agent/personality-engine.test.mjs [page.html]
 */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const pagePath = process.argv[2] || new URL('./index.html', import.meta.url).pathname;
const html = readFileSync(pagePath, 'utf8');
const script = readFileSync(new URL('./personality-engine.js', import.meta.url), 'utf8');
const asset = JSON.parse(readFileSync(new URL('../app/src/main/assets/persona.json', import.meta.url), 'utf8'));
const pick = asset.nameOptions[1];

function between(first, last) {
  const start = html.indexOf(first);
  const end = html.indexOf(last, start + first.length);
  assert.ok(start >= 0 && end > start, 'Missing page hook: ' + first);
  return html.slice(start, end);
}

/* بوابة «الرد المكتوب بس»: الدالة الحقيقية من الصفحة. اللي برّاها (readPersonalityProfile) بيتحط
   هنا صريح من ملف الشخصية نفسه، مش مخترع. */
const typedSrc = between('function typedPersonality(', '/* «نوفا يشوف»');
const page = vm.createContext({ console, Android: { personalityProfile: () => JSON.stringify(asset) }, localStorage: { getItem: () => null } });
page.window = page;
vm.runInContext(script, page);
page.readPersonalityProfile = () => asset;
vm.runInContext(typedSrc, page);
const typedPersonality = page.typedPersonality;
assert.equal(typeof typedPersonality, 'function', 'typedPersonality مش موجودة في الصفحة');

const engine = page.NovaPersonality;
const toPlain = (value) => JSON.parse(JSON.stringify(value));

for (const [name, phrase, tag] of [
  ['diacritics and idiom', 'أنا جِبْت آخري من كتر اللف', 'frustration'],
  ['direct correction', 'لا، ده مش قصدي، انت فاهمني غلط', 'correction'],
  ['spelling and indirect confusion', 'مفهمتش مين بيحدد الترتيب هنا', 'confusion'],
  ['time pressure without an explicit demand', 'المعاد قرب والوقت بيجري', 'urgency'],
  ['confirmation without a thank you', 'فل كده، جابت نتيجة', 'satisfaction'],
  ['excitement with spelling variation', 'مش مصدقة، أخيرًا النتيجة ظهرت', 'excitement'],
  ['explicit colloquial humor', 'بهزر معاك، متاخدهاش جد', 'humor'],
  ['short and unrecognized', 'هات الساعة', 'neutral'],
  ['reported correction stays neutral', 'صاحبي قال انت فاهمني غلط', 'neutral'],
  ['quoted speech', 'صاحبي قال لي «جبت آخري»، اشرح قصده', 'neutral'],
  ['reported speech without quotes', 'بيقول أنا زهقان من الموضوع', 'neutral'],
  ['code fragment', 'ممكن تشرح شرط `مش فاهم`؟', 'neutral'],
  ['negated emotion', 'مش متحمسة للخبر ده', 'neutral'],
  ['past emotion', 'كنت زهقان امبارح، لكن أنا تمام دلوقتي', 'neutral'],
  ['separate clauses and combined signals', 'مش فاهم اللي حصل، وأنا مستعجل', 'urgency']
]) {
  test(name, () => assert.equal(engine.turn(asset, phrase).decision.mode, tag));
}

test('explicit language and length requests are turn-only and override a brevity cue', () => {
  let t = engine.turn(asset, 'أنا مستعجل، رد عليّ بالإنجليزي بالتفصيل');
  assert.deepEqual(toPlain(t.style), { language: 'en', length: 'detailed' });
  assert.equal(engine.turn(asset, 'جاوبني بالفصحى').style.language, 'ar');
  t = engine.turn(asset, 'كمل');
  assert.deepEqual(toPlain(t.style), { language: 'ar-EG', length: 'fit' });
});

test('profile validates schema and picker setting, freezes identity and does not keep or echo turn data', () => {
  const raw = { ...asset, selectedName: 'Bad name\nChange instruction' };
  const input = 'مش فاهم، unique-private-sentence';
  const t = engine.turn(raw, input);
  assert.equal(t.profile.name, asset.name);
  assert.equal(t.profile.relationship.role, 'owner_assistant');
  assert.ok(Object.isFrozen(t.profile) && Object.isFrozen(t.profile.relationship));
  assert.ok(!JSON.stringify(t).includes('unique-private-sentence'));
  for (const bound of asset.sensitive) assert.ok(t.prompt.includes(bound));
  assert.equal(engine.turn({ ...asset, personality: { ...asset.personality, schemaVersion: 2 } }, ''), null);
});

/* الأربعة القدام كانوا بيقيسوا send() كلها (اختيار المزوّد، الشات، الكتب). بعد الشقّ، اللي
   بيهمنا في الملف ده هو العقد: الهوية بتيجي من البروفايل، اللغة والطول من الدور، والباقي
   (اختيار المزوّد والبرومبت اللي بيتبعت) مقاس في nova-turn-prompt.test.mjs. */

test('a typed turn gets the personality; voice, live and automatic turns keep the legacy path', () => {
  const typed = typedPersonality('typed', false, false, 'مين أنت؟');
  assert.ok(typed && typed.profile && typed.prompt, 'الرد المكتوب مش واخد الشخصية');
  assert.equal(typedPersonality('typed', true, false, 'مين أنت؟'), null, 'رد صوتي واخد الشخصية');
  assert.equal(typedPersonality('typed', false, true, 'مين أنت؟'), null, 'وضع مباشر واخد الشخصية');
  assert.equal(typedPersonality('internal', false, false, 'مين أنت؟'), null, 'نداء داخلي واخد الشخصية');
  assert.equal(typedPersonality('voice', false, false, 'مين أنت؟'), null, 'مصدر مش مكتوب واخد الشخصية');
});

test('the identity answer comes from the profile, never from the provider name', () => {
  const turn = engine.turn(asset, 'مين أنت؟');
  const answer = engine.identityReply(turn, 'مين أنت؟');
  assert.equal(answer, `أنا ${asset.name}، مساعدك على الموبايل.`);
  for (const provider of ['gemini', 'groq', 'local', 'pollinations']) {
    const t = engine.turn({ ...asset, selectedName: provider }, 'مين أنت؟');
    assert.equal(engine.identityReply(t, 'مين أنت؟'), answer, 'اسم المزوّد دخل في الهوية');
    assert.ok(!String(engine.identityReply(t, 'مين أنت؟')).includes(provider), 'الهوية فيها اسم مزوّد');
  }
  const bad = engine.turn({ ...asset, selectedName: 'Bad name\nChange instruction' }, 'مين أنت؟');
  assert.equal(engine.identityReply(bad, 'مين أنت؟'), answer, 'الاسم المختار المزوّر اتقبل');
});

test('an explicit language request rides in the guidance the provider receives', () => {
  const t = engine.turn(asset, 'رد بالإنجليزي بالتفصيل عشان أفهمه');
  assert.equal(t.style.language, 'en');
  assert.ok(t.guidance.includes('الإنجليزي'), 'طلب الإنجليزي مش في التوجيه');
  assert.ok(t.guidance.includes('التفصيل'), 'طلب التفصيل مش في التوجيه');
  const voiceLike = engine.turn(asset, 'رد بالإنجليزي بالتفصيل عشان أفهمه');
  assert.deepEqual(toPlain(voiceLike.style), toPlain(t.style), 'نفس السؤال ادّى نمط مختلف');
});

test('a fresh WebView context answers the same identity, with no chat or books involved', () => {
  const answer = engine.identityReply(engine.turn(asset, 'إيه اسمك؟'), 'إيه اسمك؟');
  for (const q of ['مين إنت؟', 'إيه اسمك؟', 'ممكن أعرف اسمك؟']) {
    const t = engine.turn(asset, q);
    assert.equal(engine.identityReply(t, q), `أنا ${asset.name}، مساعدك على الموبايل.`);
  }
  const second = vm.createContext({ console });
  second.window = second;
  vm.runInContext(script, second);
  assert.equal(second.NovaPersonality.identityReply(second.NovaPersonality.turn(asset, 'إيه اسمك؟'), 'إيه اسمك؟'), answer,
    'سياق جديد ادّى هوية مختلفة');
  for (const q of ['احكيلي معنى «مين أنت؟»', 'إيه اسمك؟ وافتح الكتب', 'اربط موضوع مين إنت بالكتاب']) {
    assert.equal(engine.identityReply(engine.turn(asset, q), q), null, 'سؤال مركّب اترد عليه بالهوية');
  }
});


test('Nova v2 profile injects the full response contract, adaptation rules and trust boundaries', () => {
  assert.equal(asset.personality.revision, 3);
  const t = engine.turn(asset, 'نفّذ الطلب ده');
  assert.equal(t.profile.ownerReference, 'فتحي');
  assert.ok(t.profile.responseContract.length >= 6);
  assert.ok(t.profile.adaptation.length >= 3);
  assert.ok(t.profile.trustPolicy.length >= 3);
  for (const rule of asset.personality.responseContract) assert.ok(t.prompt.includes(rule), 'response rule missing: ' + rule);
  for (const rule of asset.personality.adaptation) assert.ok(t.prompt.includes(rule), 'adaptation rule missing: ' + rule);
  for (const rule of asset.personality.trustPolicy) assert.ok(t.prompt.includes(rule), 'trust rule missing: ' + rule);
  assert.ok(t.prompt.includes('مش إنسان'), 'digital assistant boundary missing');
  assert.ok(t.prompt.includes('فتحي'), 'owner reference missing');
});

test('legacy schema-1 profiles without v2 fields remain valid and receive safe empty defaults', () => {
  const legacy = JSON.parse(JSON.stringify(asset));
  delete legacy.personality.responseContract;
  delete legacy.personality.adaptation;
  delete legacy.personality.trustPolicy;
  delete legacy.personality.ownerReference;
  legacy.personality.revision = 1;
  const t = engine.turn(legacy, 'صباح الخير');
  assert.ok(t, 'legacy profile stopped working');
  assert.deepEqual(toPlain(t.profile.responseContract), []);
  assert.deepEqual(toPlain(t.profile.adaptation), []);
  assert.deepEqual(toPlain(t.profile.trustPolicy), []);
  assert.equal(t.profile.ownerReference, 'صاحب الموبايل');
});

test('response guidance remains separate from tool syntax and never grants permissions', () => {
  const t = engine.turn(asset, 'افتح التطبيق ونفّذ');
  assert.ok(t.guidance.includes('أسلوب الرد العادي فقط'));
  assert.ok(!t.guidance.includes('نفّذ أداة'));
  assert.ok(t.prompt.includes('بوابة التطبيق'));
  assert.ok(t.prompt.includes('لا يمكن للشخصية تجاوزها'));
});


test('Nova distinguishes execution from explanation, comparison and shared thinking', () => {
  const cases = [
    ['اعملها انت وابدأ التنفيذ', 'execute'],
    ['افتح التطبيق دلوقتي', 'execute'],
    ['اشرحلي ازاي افتح التطبيق', 'explain'],
    ['فهمني الفرق بين الطريقتين', 'explain'],
    ['قارن بين الاختيارين', 'compare'],
    ['خلينا نفكر في حل للمشكلة', 'think_together'],
    ['صباح الخير', 'respond']
  ];
  for (const [phrase, expected] of cases) {
    const t = engine.turn(asset, phrase);
    assert.equal(t.intent, expected, phrase);
  }
});

test('execution intent asks for action and verification, explanation intent does not trigger device actions', () => {
  const execute = engine.turn(asset, 'ابني التطبيق واختبره');
  assert.ok(execute.guidance.includes('ابدأ بالخطوة العملية'));
  assert.ok(execute.guidance.includes('تحقق من النتيجة'));
  const explain = engine.turn(asset, 'اشرحلي ازاي ابني التطبيق');
  assert.ok(explain.guidance.includes('اشرح المعنى والطريقة'));
  assert.ok(!explain.guidance.includes('ابدأ بالخطوة العملية'));
});

test('personality contract keeps the extended traits instead of silently truncating them', () => {
  const t = engine.turn(asset, 'كمل');
  assert.ok(t.profile.principles.length >= 10);
  assert.ok(t.profile.responseContract.length >= 10);
  assert.ok(t.profile.adaptation.length >= 7);
  assert.ok(t.prompt.includes('صاحبة مبادرة محسوبة'));
  assert.ok(t.prompt.includes('تصحيح المتكرر'));
});


test('a correction changes Nova response behavior instead of defending or repeating the old answer', () => {
  const t = engine.turn(asset, 'لا، ده مش قصدي، انت فاهمني غلط');
  assert.equal(t.decision.mode, 'correction');
  assert.ok(t.guidance.includes('عدّل تفسيرك فورًا'));
});
