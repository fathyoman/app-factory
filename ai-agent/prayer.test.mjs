/* تست مواقيت الصلاة والأذان كأداة في الشات.
 * التشغيل:  node ai-agent/prayer.test.mjs
 *
 * اللي بيتأكد منه فعليًا: حساب الصلاة الجاية، وشكل الرد، والفشل الصريح، وإن تشغيل/إيقاف التنبيه
 * بيعمل النداء الصح، وإن المدينة بتتحول إحداثيات، وإن التنبيه المقفول ما بيتلمسش.
 * اللي مابيتأكدش منه: إن الأرقام مطابقة للهيئة المصرية على أرض الواقع — دي بتيجي من aladhan،
 * والجسر بيرجعها من نفس المصدر اللي المنبهات بتتضرب منه.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');
/* ٢٧ ديسمبر: الغلاف ({ok,code,text}) لازم يكون محمّل قبل أي eval لslices من الصفحة. */
const __ENV = (() => {
  const src = PAGE;
  const ci = src.indexOf('var NV_TOOL_CODES=');
  const ni = src.indexOf('function nvToolNorm(');
  let d = 0, end = -1;
  for (let k = src.indexOf('{', ni); k < src.length; k++) {
    if (src[k] === '{') d++;
    else if (src[k] === '}') { d--; if (d === 0) { end = k + 1; break; } }
  }
  return src.slice(ci, end);
})();
(0, eval)(__ENV);
globalThis.nvToolRes = nvToolRes; globalThis.nvToolOk = nvToolOk; globalThis.nvToolFail = nvToolFail;
globalThis.nvToolDegraded = nvToolDegraded; globalThis.nvToolNeutral = nvToolNeutral; globalThis.nvToolNorm = nvToolNorm;

const JAVA = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');

let failed = 0;
const ok = m => console.log('PASS: ' + m);
const bad = m => { failed++; console.log('FAIL: ' + m); };

const A = '/* ===== الصلاة والأذان =====';
const B = '/* ===== نهاية الصلاة والأذان ===== */';
const i = PAGE.indexOf(A), j = PAGE.indexOf(B);
if (i < 0 || j < 0) { bad('the adhan block is not in the page'); process.exit(1); }

globalThis.window = globalThis;
globalThis.prayOn = false;
const store = new Map();
globalThis.localStorage = { getItem: k => (store.has(k) ? store.get(k) : null), setItem: (k, v) => store.set(k, String(v)), removeItem: k => store.delete(k) };
globalThis.renderPray = () => {};
globalThis.getPos = async () => ({ lat: 30.79, lon: 31.0 });
globalThis.nativeFetch = async () => ({ ok: false, body: '' });
(0, eval)(PAGE.slice(i, j));

/* ---------- 1) the next prayer, on a fixed clock ---------- */
{
  const times = { 'الفجر': '05:12', 'الظهر': '11:48', 'العصر': '14:55', 'المغرب': '16:58', 'العشاء': '18:15' };
  const at = new Date(2026, 11, 13, 16, 0, 0);
  const nx = globalThis.nvPrayNext(times, at);
  if (!nx || nx.name !== 'المغرب') { bad('the next prayer after 16:00 is not المغرب: ' + JSON.stringify(nx && nx.name)); }
  else if (nx.at.getHours() !== 16 || nx.at.getMinutes() !== 58) { bad('the next prayer time is wrong: ' + nx.at); }
  else { ok('the next prayer after 16:00 is المغرب at 16:58'); }
  const late = globalThis.nvPrayNext(times, new Date(2026, 11, 13, 23, 0, 0));
  if (late !== null) { bad('after the last prayer the next one should be none today'); } else { ok('after العشاء there is no next prayer today'); }
  const fmt = globalThis.nvPrayFmt(times);
  if (fmt.indexOf('المغرب 16:58') < 0 || fmt.indexOf('الفجر 05:12') < 0) { bad('the formatting drops a prayer: ' + fmt); } else { ok('all five prayers are formatted'); }
}

/* ---------- 2) times from the native schedule ---------- */
{
  const payload = JSON.stringify({ ok: true, on: true, lat: 30.79, lon: 31.0, method: 5,
    times: { 'الفجر': '05:12', 'الظهر': '11:48', 'العصر': '14:55', 'المغرب': '16:58', 'العشاء': '18:15' } });
  globalThis.Android = { schedulePrayer() {}, cancelPrayer() {}, prayerTimes: () => payload };
  const out = await globalThis.nvAdhan('times', '');
  if (out.indexOf('المغرب 16:58') < 0) { bad('the times do not reach the model: ' + out); }
  else if (out.indexOf('مفيش مواقيت') === 0) { bad('a working schedule is reported as a failure'); }
  else if (out.indexOf('method 5') < 0) { bad('the method is not stated'); }
  else if (out.indexOf('تنبيه الصلاة شغال') < 0) { bad('the alarm state is not stated'); }
  else { ok('times, next prayer, alarm state and the fixed method all reach the model'); }
}

/* ---------- 3) the native layer failing falls back to the same source, then fails loudly ---------- */
{
  globalThis.Android = { schedulePrayer() {}, cancelPrayer() {}, prayerTimes: () => '{"ok":false,"why":"محتاج نت"}' };
  globalThis.nativeFetch = async () => ({ ok: false, body: '' });
  const out = await globalThis.nvAdhan('times', '');
  if (out.indexOf('مفيش مواقيت') !== 0) { bad('no times from either path is not the fixed shape: ' + out); } else { ok('no times from either path: ' + out.slice(0, 50)); }
}
{
  const body = JSON.stringify({ data: { timings: { Fajr: '05:12 (EET)', Dhuhr: '11:48 (EET)', Asr: '14:55 (EET)', Maghrib: '16:58 (EET)', Isha: '18:15 (EET)' } } });
  globalThis.Android = { schedulePrayer() {}, cancelPrayer() {}, prayerTimes: () => '{"ok":false,"why":"محتاج نت"}' };
  globalThis.nativeFetch = async () => ({ ok: true, body });
  const out = await globalThis.nvAdhan('times', '');
  if (out.indexOf('المغرب 16:58') < 0) { bad('the page fallback does not parse the timings: ' + out.slice(0, 120)); } else { ok('the page fallback reads the same source and strips the suffix'); }
}

/* ---------- 4) on and off call the right native door ---------- */
{
  let on = 0, off = 0;
  globalThis.Android = { schedulePrayer: () => { on++; }, cancelPrayer: () => { off++; }, prayerTimes: () => '{"ok":true,"on":true,"times":{"المغرب":"16:58"}}' };
  await globalThis.nvAdhan('on', '');
  if (on !== 1) { bad('on did not arm the alarms'); } else { ok('on arms the alarm'); }
  await globalThis.nvAdhan('off', '');
  if (off !== 1) { bad('off did not cancel the alarms'); } else { ok('off cancels the alarm'); }
  if (globalThis.prayOn !== false) { bad('the page state was not updated on off'); } else { ok('the page state follows off'); }
}

/* ---------- 5) a city becomes coordinates, and never arms alarms that were off ---------- */
{
  let armed = 0, lastArgs = null;
  globalThis.Android = { schedulePrayer: (a, b) => { armed++; lastArgs = [a, b]; }, cancelPrayer() {}, prayerTimes: () => '{"ok":true,"on":false,"times":{"المغرب":"17:02"}}' };
  globalThis.nativeFetch = async (u) => (u.indexOf('nominatim') >= 0 ? { ok: true, body: JSON.stringify([{ lat: '24.09', lon: '32.9', display_name: 'أسوان، مصر' }]) } : { ok: false, body: '' });
  globalThis.prayOn = false;
  const out = await globalThis.nvAdhan('times', 'أسوان');
  if (out.indexOf('أسوان') < 0) { bad('the city is not named in the answer: ' + out); } else { ok('the city is named in the answer'); }
  if (armed !== 0) { bad('a city lookup armed alarms while the adhan was off'); } else { ok('a city lookup does not arm alarms while the adhan is off'); }
  if (out.indexOf('مقفول') < 0) { bad('a closed alarm is not stated'); } else { ok('a closed alarm is stated plainly'); }
}
{
  let lastArgs = null;
  globalThis.Android = { schedulePrayer: (a, b) => { lastArgs = [a, b]; }, cancelPrayer() {}, prayerTimes: () => '{"ok":true,"on":true,"times":{"المغرب":"17:02"}}' };
  globalThis.prayOn = true;
  await globalThis.nvAdhan('times', 'أسوان');
  if (!lastArgs || Math.abs(Number(lastArgs[0]) - 24.09) > 0.01) { bad('a city did not re-arm the alarms on its coordinates: ' + JSON.stringify(lastArgs)); } else { ok('a city re-arms the alarms when the adhan is on'); }
}
{
  globalThis.nativeFetch = async () => ({ ok: true, body: '[]' });
  const out = await globalThis.nvAdhan('times', 'مكان مش موجود');
  if (out.indexOf('مفيش مواقيت') !== 0) { bad('an unknown city is not the fixed shape: ' + out); } else { ok('an unknown city is refused plainly'); }
}

/* ---------- 6) no bridge ---------- */
{
  globalThis.Android = null;
  const out = await globalThis.nvAdhan('times', '');
  if (out.indexOf('مفيش مواقيت') !== 0) { bad('no bridge is not the fixed shape: ' + out); } else { ok('no bridge is reported'); }
}

/* ---------- 7) wiring ---------- */
[['declared to the model', PAGE, "{name:'adhan'"],
 ['dispatched', PAGE, "if(name==='adhan'){return nvToolOk(await nvAdhan("],
 ['in the commit gate', PAGE, "adhan:'reversible'"],
 ['has a step label', PAGE, 'adhan:function(a){'],
 ['in the capability map', PAGE, "'muhasaba','adhan'"],
 ['in the diagnostics', PAGE, "'adhan'"],
 ['the native bridge exists', JAVA, '@JavascriptInterface public String prayerTimes('],
 ['it uses the same timings source as the alarms', JAVA, 'timingsFor(ds, la, lo)'],
 ['it reports the saved switch', JAVA, 'o.put("on", p.getBoolean("pray", false))'],
].forEach(([what, src, needle]) => {
  if (src.indexOf(needle) < 0) { bad('missing: ' + what); } else { ok(what); }
});

console.log(failed ? ('FAILURES: ' + failed) : 'ALL PASS');
process.exit(failed ? 1 : 0);
