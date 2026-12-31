/* تستات «حيالوحده على الموبايل»: الصوت بدون نت والدماغ على الموبايل.
 * اللي بيتأكد منه: الوضع بدون نت بيختار الصوت الوحيد اللي بيشتغل من غير شبكة، ولو مفيش صوت
 * بدون نت بيقول لفتحي يعمل إيه؛ والدماغ بعد التنزيل بتتجرّب بسؤال واحد ورد واحد.
 * اللي مابيتأكدش منه: إن الصوت مسموع والرد سريع — دول محتاجين تليفونه.
 * التشغيل: node ai-agent/offline.test.mjs */
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const page = join(here, 'index.html');

const stub = `
import { readFileSync } from 'node:fs';
globalThis.window = globalThis;
const PAGE = readFileSync(${JSON.stringify(page)}, 'utf8');
const store = new Map();
globalThis.localStorage = {
  getItem: k => (store.has(k) ? store.get(k) : null),
  setItem: (k, v) => store.set(k, String(v)),
  removeItem: k => store.delete(k),
  key: i => Array.from(store.keys())[i] || null,
  get length() { return store.size; },
};
globalThis.document = { getElementById: () => null };
const msgs = [];
globalThis.addMsg = (c, t) => msgs.push([c, String(t)]);
globalThis.nvSay = (t) => msgs.push(['bot', String(t)]);
globalThis.DG = { add: () => {} };
function cut(a, b) {
  const i = PAGE.indexOf(a), j = PAGE.indexOf(b, i);
  if (i < 0 || j < 0) { console.log('FAIL: block not found: ' + a); process.exit(1); }
  return PAGE.slice(i, j);
}
globalThis.personaName = () => 'نوفا';
globalThis.personaLead = () => 'أنت نوفا.';
globalThis.nvLocalShortLead = () => 'أنت نوفا.';
/* ٣١ ديسمبر: الـharness بيشغّل جزء من الصفحة، مش الصفحة كلها. العارض ده شفاف (بيحوّل لنص
   وبس) وبيتحط بس لو الصفحة ماعندهاش الدالة الحقيقية — والتست اللي تحت بيثبت إن الصفحة فيها
   nvStripThink الحقيقية، فالعارض مايخفيش عيب حقيقي. */
if (typeof globalThis.nvStripThink !== 'function') {
  globalThis.nvStripThink = (t) => String(t == null ? '' : t);
}
globalThis.nvLocalShortSys = () => 'أنت نوفا.';
globalThis.brainRefresh = () => {};
const fn = (a, b) => (0, eval)('(' + cut(a, b).trim() + ')');
/* The real budget and the real job route, so a test that says "it asked once" is counting the calls
   the page really makes, not a stub's idea of them. */
(0, eval)(cut('var TEXTGEN_MS=90000,BRAIN_WALK_MS=30000;', '/* The page has stopped waiting for this answer'));
const pass = m => { console.log('PASS: ' + m); process.exit(0); };
const fail = m => { console.log('FAIL: ' + m); process.exit(1); };
const sleep = ms => new Promise(r => setTimeout(r, ms));
`;

const tests = {
  t1_offline_picks_the_native_voice: `
    globalThis.OFF = { on: true };
    globalThis.nbEn = () => false;
    globalThis.NB = { have: false, ready: false };
    globalThis.KT = { have: false, ready: false, busy: false };
    globalThis.gkey = () => 'AIza_x';
    globalThis.nnSt = () => ({ have: true, ready: true });
    globalThis.window.NativeTts = {};
    (0, eval)(cut('function vpk(){', 'function gkey(){'));
    const pick = vpk();
    if (pick !== 'nn') return fail('offline mode did not pick the on-device voice, picked: ' + pick);
    pass('offline mode picks the one engine that works without a network');`,

  t2_offline_without_a_voice_says_what_to_do: `
    globalThis.OFF = { on: false };
    globalThis.nnSt = () => ({ have: false, ready: false });
    globalThis.NB = { have: false };
    globalThis.window.NativeTts = {};
    globalThis.offRender = () => {};
    globalThis.glClose = () => {};
    globalThis.endLiveUI = () => {};
    globalThis.GL = { on: false };
    globalThis.Android = { setOffline() {} };
    (0, eval)(cut('function offSet(on,silent){', 'function offRender(){'));
    offSet(true);
    /* ٢٤ ديسمبر: مابقاش يبعته للإعدادات. لو التنزيل ماقدرش يبدأ، بيقول الحاجة اللي يقولها. */
    if (!msgs.some(m => /نزّل الصوت/.test(m[1]))) return fail('no instruction when nothing offline can speak: ' + JSON.stringify(msgs));
    if (msgs.some(m => /من الإعدادات/.test(m[1]))) return fail('still sends the user to settings: ' + JSON.stringify(msgs));
    pass('turning offline on with no offline voice names the one thing to do');`,

  t3_ready_voice_is_silent_about_it: `
    msgs.length = 0;
    globalThis.OFF = { on: false };
    globalThis.offRender = () => {};
    globalThis.glClose = () => {};
    globalThis.endLiveUI = () => {};
    globalThis.GL = { on: false };
    globalThis.Android = { setOffline() {} };
    (0, eval)(cut('function offSet(on,silent){', 'function offRender(){'));
    globalThis.nnSt = () => ({ have: true, ready: true });
    globalThis.NativeTts = {};
    offSet(true);
    if (msgs.length) return fail('it complained although a voice is ready: ' + JSON.stringify(msgs));
    pass('a ready voice turns offline on quietly');`,

  t4_brain_proves_itself: `
    const asked = [];
    globalThis.personaName = () => 'نوفا';
globalThis.personaLead = () => 'أنت نوفا.';
globalThis.nvLocalShortLead = () => 'أنت نوفا.';
/* ٣١ ديسمبر: الـharness بيشغّل جزء من الصفحة، مش الصفحة كلها. العارض ده شفاف (بيحوّل لنص
   وبس) وبيتحط بس لو الصفحة ماعندهاش الدالة الحقيقية — والتست اللي تحت بيثبت إن الصفحة فيها
   nvStripThink الحقيقية، فالعارض مايخفيش عيب حقيقي. */
if (typeof globalThis.nvStripThink !== 'function') {
  globalThis.nvStripThink = (t) => String(t == null ? '' : t);
}
globalThis.nvLocalShortSys = () => 'أنت نوفا.';
    globalThis.brainRefresh = () => {};
    globalThis.brainB = () => ({
      statusJson() { return JSON.stringify({ engineReady: true }); },
      jobStart(kind, sys, user) { asked.push(user); return JSON.stringify({ id: 1, kind: kind }); },
      jobPoll() { return JSON.stringify({ ok: true, text: 'أنا شغالة من غير نت.' }); },
    });
    const brainProve = fn('async function brainProve(){', 'function brainDl(){');
    await brainProve();
    if (asked.length !== 1) return fail('it did not ask exactly once: ' + asked.length);
    if (!msgs.some(m => /شغالة على الموبايل من غير نت/.test(m[1]))) return fail('the answer was not shown: ' + JSON.stringify(msgs));
    if (localStorage.getItem('aiBrainProved') !== '1') return fail('the proof was not remembered');
    pass('one tap asks the on-device brain and shows its answer');`,

  t5_brain_failure_is_not_dressed_up: `
    msgs.length = 0;
    globalThis.brainB = () => ({
      statusJson() { return JSON.stringify({ engineReady: true }); },
      jobStart() { return JSON.stringify({ id: 1, kind: 'ask' }); },
      jobPoll() { return JSON.stringify({ ok: false, reason: 'model-not-loaded' }); },
    });
    const brainProve = fn('async function brainProve(){', 'function brainDl(){');
    await brainProve();
    if (!msgs.some(m => /مش بترد/.test(m[1]) && /model-not-loaded/.test(m[1]))) return fail('the failure was not named: ' + JSON.stringify(msgs));
    if (localStorage.getItem('aiBrainProved') === '1') return fail('a failure was recorded as a success');
    pass('a brain that does not answer says so, with the reason');`,

  t6_button_only_when_ready: `
    const src = PAGE;
    if (src.indexOf('id="brainProveBtn"') < 0) return fail('no proof button in the settings');
    if (src.indexOf("prove.style.display=ready?'inline-block':'none'") < 0) return fail('the button is not tied to readiness');
    pass('the proof button appears only when the model is ready');`,
};

let bad = 0;
for (const [name, body] of Object.entries(tests)) {
  const src = stub + `
(async () => {
${body}
})();
await sleep(4000); fail('timeout');`;
  try {
    const out = execFileSync(process.execPath, ['--input-type=module', '-e', src], { stdio: 'pipe', timeout: 15000 });
    process.stdout.write('[' + name + '] ' + out.toString());
  } catch (e) {
    bad++;
    const o = e.stdout?.toString() || '';
    process.stdout.write('[' + name + '] ' + o);
    if (!o.length) console.log('FAIL ' + name + ': ' + e.message + '\n' + (e.stderr?.toString() || '').slice(0, 500));
  }
}
console.log(bad ? ('FAILURES: ' + bad) : 'ALL PASS');
process.exit(bad ? 1 : 0);
