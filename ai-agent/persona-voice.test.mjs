/* تستات «شخصية واحدة من الملف لحد الصوت»: نفس النبرة في كل مسار كتابة، ونفس الرد لما بيتكلم.
 * اللي بيتأكد منه: الملف بيغذي البرومبت، والرد بيعدي من مكان واحد، والموديل المحلي بياخد نفس السطر.
 * اللي مابيتأكدش منه: إن الصوت والنبرة حلوين على تليفون فتحي — ده محتاج جهاز وسمع.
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

/* 1) الملف فيه قواعد الكلام بصوت، والسطر اللي بيروح لكل برومبت فيها */
{
  const A = '/* ===== شخصية واحدة', B = 'function addMsg(cls,text){';
  const i = page.indexOf(A), j = page.indexOf(B, i);
  if (i < 0 || j < 0) { no('the persona block is not in the page'); }
  const block = page.slice(i, j);
  const store = new Map();
  globalThis.window = globalThis;
  globalThis.localStorage = {
    getItem: (k) => (store.has(k) ? store.get(k) : null),
    setItem: (k, v) => { store.set(k, String(v)); },
    removeItem: (k) => { store.delete(k); }
  };
  globalThis.Android = { persona: () => JSON.stringify(cfg) };
  (0, eval)(block);
  const lead = globalThis.personaLead();
  if (!Array.isArray(cfg.voice) || !cfg.voice.length) no('persona.json has no voice rules');
  else if (cfg.voice.some((v) => lead.indexOf(v) < 0)) no('a voice rule is missing from the lead: ' + lead);
  else if (lead.indexOf('لما بتتكلم بصوت') < 0) no('the lead does not tell the model how the voice sounds');
  else ok('قواعد الصوت في الملف، وبتوصل لكل برومبت مع سطر الشخصية');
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

/* 4) الرد المكتوب بيعدي من مكان واحد قبل ما يبان */
{
  const uses = (page.match(/reply:doneLine\(reply\)/g) || []).length;
  const i = page.indexOf('function doneLine(reply){');
  const body = i < 0 ? '' : page.slice(i, page.indexOf('\n}', i));
  if (uses !== 2) no('expected the two provider paths to end on doneLine, found ' + uses);
  else if (body.indexOf('NovaText.reply(out)') < 0) no('doneLine does not clean the reply');
  else ok('الرد المكتوب بيعدي من مكان واحد قبل العرض');
}

/* 5) كل صوت بيعدي من محول الكلام */
{
  const i = page.indexOf('function speakReply(text){');
  const head = page.slice(i, i + 400);
  if (head.indexOf('NovaText.speech(text)') < 0) no('speakReply does not convert the text before speaking');
  else ok('كل رد بيتقال بصوت بيعدي من محول الكلام');
}

/* 6) محاكاة كاملة: رد موديل حقيقي من أوله لآخره */
{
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
  const modelReply = 'بالتأكيد! دي أهم 3 حاجات:\n\n1. **العقد**: محتاج توقيع ✅\n2. **المكالمة**: بكرة 10 الصبح\n3. **الفاتورة**: https://example.com/inv\n\nهل تحتاج أي شيء آخر؟';
  const shown = doneLine(modelReply);
  const spoken = NovaText.speech(shown);
  if (shown.indexOf('بالتأكيد') >= 0) no('the displayed reply still opens with filler');
  else if (shown.indexOf('هل تحتاج') >= 0) no('the displayed reply still closes with the canned offer');
  else if (shown.indexOf('**') >= 0) no('the displayed reply still shows markdown');
  else if (spoken.indexOf('✅') >= 0 || spoken.indexOf('**') >= 0) no('the spoken reply still carries markup: ' + spoken);
  else if (spoken.indexOf('https://') >= 0) no('the spoken reply still reads a URL literally');
  else if (spoken.indexOf('العقد') < 0 || spoken.indexOf('الفاتورة') < 0) no('the spoken reply lost content: ' + spoken);
  else ok('رد واحد: المكتوب نضيف من غير حشو، والمقروء كلام من غير رموز');
}

if (bad) { console.log('---'); console.log(bad + ' فشل'); process.exit(1); }
console.log('---');
console.log('كل تستات الشخصية والصوت نجحت');
