/* تستات «شخصية واحدة، ونص ما بيتغيرش»: النبرة في البرومبت، والرد المكتوب بيوصل زي ما هو،
 * والكلام بصوت هو نفسه بعد شيل الرموز بس.
 * اللي بيتأكد منه: الرد المكتوب ما بيتعدلش (كود، لينك، اقتباس، تحذير)، والصوت ما بيضيّعش محتوى.
 * اللي مابيتأكدش منه: النبرة المسموعة على تليفون فتحي — ده محتاج جهاز وسمع.
 * التشغيل: node ai-agent/persona-voice.test.mjs */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const page = readFileSync(join(here, 'index.html'), 'utf8');
const personaFile = join(repo, 'app/src/main/assets/persona.json');
const personaKt = join(repo, 'app/src/main/java/com/builder/htmlapp/engine/Persona.kt');
const mod = readFileSync(join(here, 'persona-text.js'), 'utf8');
const cfg = JSON.parse(readFileSync(personaFile, 'utf8'));

let bad = 0;
const ok = (m) => console.log('PASS: ' + m);
const no = (m) => { bad++; console.log('FAIL: ' + m); };

/* 1) النبرة في الملف: قواعد الصوت وسطر منع الحشو، والاتنين بيوصلوا للبرومبت */
{
  const A = '/* ===== شخصية واحدة', B = 'function addMsg(cls,text){';
  const i = page.indexOf(A), j = page.indexOf(B, i);
  const block = i < 0 || j < 0 ? '' : page.slice(i, j);
  const store = new Map();
  globalThis.window = globalThis;
  globalThis.localStorage = {
    getItem: (k) => (store.has(k) ? store.get(k) : null),
    setItem: (k, v) => { store.set(k, String(v)); },
    removeItem: (k) => { store.delete(k); }
  };
  globalThis.Android = { persona: () => JSON.stringify(cfg) };
  if (block) { (0, eval)(block); }
  const lead = block ? globalThis.personaLead() : '';
  const fillerRule = (cfg.style || []).filter((s) => s.indexOf('بالتأكيد') >= 0)[0];
  if (!Array.isArray(cfg.voice) || !cfg.voice.length) no('persona.json has no voice rules');
  else if (!fillerRule) no('the persona file does not name the opener it forbids');
  else if (lead.indexOf(fillerRule) < 0) no('the no-filler rule is missing from the lead: ' + lead);
  else if (cfg.voice.some((v) => lead.indexOf(v) < 0)) no('a voice rule is missing from the lead');
  else if (lead.indexOf('لما بتتكلم بصوت') < 0) no('the lead does not tell the model how the voice sounds');
  else ok('النبرة وقواعد الصوت في الملف، وبيوصلوا لكل برومبت');
}

/* 2) المحرك بيقرا نفس الحقل */
{
  const kt = readFileSync(personaKt, 'utf8');
  if (kt.indexOf('list("voice")') < 0) no('Persona.kt does not read the voice rules');
  else if (kt.indexOf('لما بتتكلم بصوت') < 0) no('Persona.kt does not add them to the engine prompt');
  else ok('المحرك بيقرا قواعد الصوت من نفس الملف');
}

/* 3) كل مسار كتابة بيبدأ من نفس السطر، والموديل المحلي منهم */
{
  const leadUses = (page.match(/personaLead\(\)/g) || []).length;
  if (leadUses < 4) no('fewer prompt paths use the lead than expected: ' + leadUses);
  else if (page.indexOf('var lsys=personaLead()') < 0) no('the local/offline path does not start from the lead');
  else if (page.indexOf('localAnswer(lsys,text)') < 0) no('the local model is not called with that same prompt');
  else ok('أربع مسارات كتابة على الأقل بتبدأ من سطر واحد، ومنهم الموديل المحلي');
}

/* 4) الرد المكتوب ما بيتعدلش */
{
  const i = page.indexOf('function doneLine(reply){');
  const body = i < 0 ? '' : page.slice(i, page.indexOf('\n}', i));
  if (i < 0) no('doneLine is gone');
  else if (body.indexOf('NovaText') >= 0) no('doneLine rewrites the written reply');
  else if (body.indexOf('return reply;') < 0) no('doneLine no longer returns the model reply as it came');
  else ok('الرد المكتوب بيوصل زي ما هو، من غير أي تعديل');
}

/* 5) كل صوت بيعدي من محول الكلام، وبيعرف إن الرد ظاهر */
{
  const i = page.indexOf('function speakReply(text){');
  const head = page.slice(i, i + 500);
  if (i < 0) no('speakReply is gone');
  else if (head.indexOf('NovaText.speech(text,{shown:true})') < 0) no('speakReply does not convert the text, or does not say the reply is shown');
  else ok('كل رد بيتقال بصوت بيعدي من محول الكلام');
}

/* 6) محاكاة كاملة: رد فيه كود ولينك وتحذير واقتباس */
{
  const modelReply = [
    'دي أهم 3 حاجات:',
    '1. **العقد**: محتاج توقيع',
    '2. **المكالمة**: بكرة 10 الصبح',
    '3. **الفاتورة**: https://example.com/inv',
    '',
    '```bash',
    'npm run build',
    '```',
    'خد بالك: التحويل بياخد 3 أيام عمل، والحد الأقصى 5000 جنيه.',
    'النص اللي طلبت نسخه: «ما تحولش الفلوس قبل التأكيد».'
  ].join('\n');
  const env = `(function(){
    globalThis.window = globalThis;
    ${mod}
    const store = new Map();
    globalThis.localStorage = { getItem: k => (store.has(k) ? store.get(k) : null), setItem: (k, v) => store.set(k, String(v)), removeItem: k => store.delete(k) };
    ${page.slice(page.indexOf('/* ===== شخصية واحدة'), page.indexOf('function addMsg(cls,text){'))}
    ${page.slice(page.indexOf('function doneLine(reply){'), page.indexOf('async function runTool(name,args){'))}
    globalThis.__nv = { doneLine, NovaText };
  })();`;
  (0, eval)(env);
  const { doneLine, NovaText } = globalThis.__nv;
  const shown = doneLine(modelReply);
  const spoken = NovaText.speech(shown, { shown: true });
  const spokenOnly = NovaText.speech(shown, { shown: false });

  if (shown !== modelReply) no('the written reply was altered before display');
  else if (spoken.indexOf('npm run build') >= 0) no('the code was read out loud');
  else if (spoken.indexOf('فيه كود في الشات') < 0) no('the code block was dropped in silence');
  else if (spoken.indexOf('3 أيام عمل') < 0 || spoken.indexOf('5000 جنيه') < 0) no('the warning was lost: ' + spoken);
  else if (spoken.indexOf('«ما تحولش الفلوس قبل التأكيد»') < 0) no('the exact quote was changed');
  else if (spoken.indexOf('https://') >= 0 || spoken.indexOf('**') >= 0) no('markup reached the voice');
  else if (spokenOnly.indexOf('في الشات') >= 0) no('voice-only claimed the code or link is in the chat');
  else ok('المكتوب زي ما هو، والصوت بيقول كل حاجة من غير رموز ولا ضياع');
}

/* 7) ملخص طويل بصوت: بيتقرا لآخره */
{
  const long = Array.from({ length: 60 }, (_, i) => 'نقطة رقم ' + i + ' في الملخص.').join('\n');
  const say = globalThis.NovaText ? globalThis.NovaText.speech(long) : '';
  if (say.indexOf('نقطة رقم 0 ') < 0 || say.indexOf('نقطة رقم 59 ') < 0) no('the long summary lost its ends');
  else ok('الملخص الطويل بيتقرا لآخره');
}

if (bad) { console.log('---'); console.log(bad + ' فشل'); process.exit(1); }
console.log('---');
console.log('كل تستات الشخصية والصوت نجحت');
