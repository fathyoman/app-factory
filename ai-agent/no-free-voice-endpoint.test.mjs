/* مفيش مسار صوتي بيبعت نص لخدمة عامة من غير مفتاح.
 * التشغيل:  node ai-agent/no-free-voice-endpoint.test.mjs
 *
 * اللي بيتأكد منه فعليًا: مفيش عنوان صوتي عام في كود التطبيق ولا في الصفحة، وإن مسار الجسر بيرفض
 * ويرجع لمحرك الموبايل، وإن صوت Gemini بمفتاحه لسه موجود. اللي مابيتأكدش منه: الصوت نفسه على جهاز.
 */
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');

let failed = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failed++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

function walk(dir, out = []) {
  for (const name of readdirSync(dir)) {
    const p = join(dir, name);
    const st = statSync(p);
    if (st.isDirectory()) { walk(p, out); } else if (/\.(java|kt|html|js|mjs)$/.test(name)) { out.push(p); }
  }
  return out;
}

const files = [...walk(join(repo, 'app/src/main/java')), ...walk(join(repo, 'native-tts')), join(here, 'index.html')];
const hits = [];
for (const f of files) {
  const text = readFileSync(f, 'utf8');
  /* a URL that carries the text, on a public speech endpoint */
  if (/translate\.google\.com\/translate_tts/.test(text)) { hits.push([f, 'translate_tts url']); }
  if (/translate_tts\?/.test(text)) { hits.push([f, 'translate_tts query']); }
}
check(hits.length === 0, 'no source file builds a URL for a public speech endpoint' + (hits.length ? ': ' + JSON.stringify(hits) : ''));

const novaSpeech = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/speech/NovaSpeech.java'), 'utf8');
const download = novaSpeech.slice(novaSpeech.indexOf('private void download('), novaSpeech.indexOf('private void download(') + 900);
check(download.indexOf('openConnection') < 0, 'the chunk path opens no connection');
check(download.indexOf('chunkFailed(') > 0, 'it tells the chain the chunk cannot come');
check(/no public voice endpoint/.test(download), 'and says why');

/* the keyed cloud voices stay */
const activity = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');
check(activity.indexOf('speakGemini') > 0, 'Gemini TTS with the owner key is still wired');
check(activity.indexOf('speakEleven') > 0, 'ElevenLabs with its own key is still wired');
check(novaSpeech.indexOf('speakSystem') > 0, 'the phone engine is still the fallback');

/* the screen no longer calls the phone engine a Google voice */
const page = readFileSync(join(here, 'index.html'), 'utf8');
check(page.indexOf('الصوت الناعم (جوجل على الموبايل)') < 0, 'the phone voice is no longer labelled as a Google voice');
check(page.indexOf('صوت الموبايل الناعم') > 0, 'it says it is the phone voice');
check(page.indexOf('المسار المجاني القديم') > 0, 'and the settings note says the free path was removed');

process.exit(failed ? 1 : 0);
