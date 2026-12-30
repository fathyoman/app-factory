/* Nova's self profile, generated from the code at build time.
 *
 * Fathy's complaint: Nova keeps being told it invents things, so it should know everything about
 * itself — its real file paths, its engines and when each one runs, every setting that exists by
 * name and which ones do not, and every tool with what it does. Written by hand, that list is stale
 * the moment a commit lands, so it is read out of the sources here and shipped as data.
 *
 *   node ai-agent/nova-self.gen.mjs [--out ai-agent/nova-self.js]
 */
import { readFileSync, writeFileSync, readdirSync, statSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join, relative } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, '..');
const arg = (n, d) => { const i = process.argv.indexOf('--' + n); return i > 0 && process.argv[i + 1] ? process.argv[i + 1] : d; };
const out = arg('out', join(here, 'nova-self.js'));

const page = readFileSync(join(here, 'index.html'), 'utf8');
const main = readFileSync(join(root, 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');

/* ---- tools: the declarations the model is given, with their own descriptions ---------------- */
const toolsBlock = page.slice(page.indexOf('var TOOLS=[{function_declarations:['), page.indexOf('\nvar ', page.indexOf('var TOOLS=[{function_declarations:[')));
const tools = [];
{
  const re = /\{\s*name:\s*'([a-z_0-9]+)'\s*,\s*description:\s*'((?:[^'\\]|\\.)*)'/g;
  let m;
  while ((m = re.exec(toolsBlock))) {
    tools.push({ name: m[1], what: m[2].replace(/\\'/g, "'").slice(0, 160) });
  }
}

/* ---- engines: the voices the app can actually speak with, read from the registry -------------
 * One engine (tiny-voca, on the phone) and three voices. Gemini, the MSA voice and KemeTone were
 * removed by the owner on 2026-12-30, so the profile must not name them: a profile that lists a
 * voice the app cannot speak is the drift this generator exists to stop. */
const engines = [];
{
  const pins = readFileSync(join(root, 'app/src/main/java/com/builder/htmlapp/engine/tts/TtsPins.kt'), 'utf8');
  const re = /id = "(tiny-voca-[a-z]+)",\s*\n\s*label = "([^"]+)"/g;
  let m;
  while ((m = re.exec(pins))) {
    const voice = /defaultVoice = "([^"]+)"/.exec(pins.slice(m.index, m.index + 2000));
    engines.push({ id: m[1], name: m[2], note: 'tiny-voca على الجهاز' + (voice ? ' · الصوت الافتراضي ' + voice[1] : '') });
  }
}

/* ---- settings: the keys the page actually reads or writes ---------------------------------- */
const settings = [];
{
  const seen = new Set();
  const re = /localStorage\.(?:get|set)Item\('([A-Za-z][A-Za-z0-9_]*)'/g;
  let m;
  while ((m = re.exec(page))) {
    const k = m[1];
    if (seen.has(k) || !/^(ai|gemini|nv|OFF|off)/.test(k)) { continue; }
    seen.add(k);
    settings.push(k);
  }
  for (const k of ['geminiKey', 'geminiStyle']) { if (!seen.has(k)) { settings.push(k); seen.add(k); } }
}

/* ---- files: what the page can read, in the paths the APK uses ------------------------------ */
function walk(dir, base) {
  const out = [];
  for (const name of readdirSync(dir)) {
    const p = join(dir, name);
    const st = statSync(p);
    if (st.isDirectory()) { out.push(...walk(p, base)); }
    else if (st.size < 2 * 1024 * 1024) { out.push(relative(base, p)); }
  }
  return out;
}
const files = [
  ...walk(join(here), join(here)).filter((f) => /\.(js|html|json|tsv)$/.test(f) && !/\.test\.mjs$/.test(f)).map((f) => 'www/' + f),
  ...walk(join(root, 'app/src/main/assets'), join(root, 'app/src/main/assets')).filter((f) => /\.(json|tsv|txt)$/.test(f))
];

/* ---- bridges: the names the app registers, so a name is never guessed ---------------------- */
const bridges = [...new Set([...main.matchAll(/"([A-Za-z]+)"\);/g)].map((m) => m[1]))]
  .filter((n) => /^(Nova|Android|Native)/.test(n));

/* ---- audio: the filters that really run, read from the engine that applies them -------------- */
const audio = [];
{
  const kp = readFileSync(join(root, 'native-tts/KemetonePost.java'), 'utf8');
  const num = (n) => { const m = kp.match(new RegExp('\\b' + n + '\\s*=\\s*(-?[0-9.]+)')); return m ? Number(m[1]) : null; };
  const kt = { highPassHz: num('highPassHz'), shelfHz: num('shelfHz'), shelfDb: num('shelfDb'), targetPeak: num('targetPeak'), speed: num('speed') };
  audio.push({
    id: 'kt',
    path: 'KemetoneTts.speak -> KemetonePost.process',
    filter: kt,
    note: 'صوت كيمتون: فلتر هدير ' + kt.highPassHz + ' هرتز + تخفيف حدّة ' + kt.shelfDb + ' dB من ' + kt.shelfHz + ' هرتز + المستوى ' + kt.targetPeak + '.'
  });
  const arz = readFileSync(join(root, 'native-tts/NativeArz.java'), 'utf8');
  const arzFiltered = /biquad|highPass|highShelf|KemetonePost/.test(arz);
  audio.push({
    id: 'ar',
    path: 'NativeArz.speak -> tiny-voca ONNX',
    filter: arzFiltered ? 'unknown' : null,
    note: arzFiltered
      ? 'صوت tiny-voca: فيه معالجة إشارة في الكود، راجعها قبل ما تقول إنه من غير فلتر.'
      : 'صوت tiny-voca: مفيش فلتر هدير ولا تخفيف حدّة على المسار ده.'
  });
}

const profile = {
  generatedAt: new Date().toISOString().slice(0, 10),
  rule: 'لو حاجة مش في الملف ده، ماتقولش إنها موجودة. قول إنها مش موجودة في النسخة دي.',
  tools,
  engines,
  settings,
  audio,
  files,
  bridges
};

const body = '/* Generated at build time by ai-agent/nova-self.gen.mjs — do not edit by hand. */\n'
  + 'window.NOVA_SELF=' + JSON.stringify(profile, null, 1) + ';\n';
writeFileSync(out, body);
console.log('nova-self.js: ' + tools.length + ' tools, ' + engines.length + ' engines, '
  + settings.length + ' settings, ' + audio.length + ' audio paths, ' + files.length + ' files, ' + bridges.length + ' bridges');
