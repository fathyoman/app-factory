/* فصل الأذان عن الطقس: موقع لحظي للطقس، وموقع محفوظ صريح للأذان، ومن غير رجوع لإحداثيات قديمة.
 * اللي بيتأكد منه: السلوك في الصفحة (مين بيسأل، ومين بيتحفظ، وإيه اللي بيتقال)، والجسر الأصلي
 * (pray_loc_saved، ومفيش قراءة لـpray_lat من غير موافقة)، وإن البناء بيشتغل (كائن مجهول واحد بس).
 * اللي مابيتأكدش منه: إن المنبه بيضرب فعلاً على تليفون — ده محتاج جهاز. */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const PAGE = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const JAVA = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', import.meta.url), 'utf8');
const BOOT = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/BootReceiver.java', import.meta.url), 'utf8');
const ALIVE = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/NovaAliveService.java', import.meta.url), 'utf8');
const NOTIF = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/NotificationReceiver.java', import.meta.url), 'utf8');

const A = '/* ===== الصلاة والأذان =====';
const B = '/* ===== نهاية الصلاة والأذان ===== */';
const i = PAGE.indexOf(A), j = PAGE.indexOf(B);
assert.ok(i >= 0 && j > i, 'the adhan block is in the page');
const BLOCK = PAGE.slice(i, j);

let calls;
function reset(opts) {
  const o = opts || {};
  const store = new Map();
  calls = { gps: 0, who: null, why: null, arm: [], armAt: [], cancel: 0, times: [] };
  globalThis.window = globalThis;
  globalThis.localStorage = { getItem: k => (store.has(k) ? store.get(k) : null), setItem: (k, v) => store.set(k, String(v)), removeItem: k => store.delete(k) };
  globalThis.prayOn = false;
  globalThis.renderPray = () => {};
  globalThis.confirm = o.consent === undefined ? undefined : () => o.consent;
  globalThis.getPos = async (who, why) => { calls.gps++; calls.who = who; calls.why = why; return o.gps === false ? null : { lat: 30.8, lon: 31.1, gps: true }; };
  globalThis.nativeFetch = async () => ({ ok: false, body: '' });
  globalThis.Android = {
    schedulePrayer(lat, lon) { calls.arm.push([lat, lon]); },
    cancelPrayer() { calls.cancel++; },
    prayerTimes(la, lo) {
      calls.times.push([la, lo]);
      return typeof o.native === 'function' ? o.native(la, lo) : (o.native || '{"ok":false}');
    }
  };
  if (o.armAt !== false) { globalThis.Android.schedulePrayerAt = (lat, lon, remember) => { calls.armAt.push([lat, lon, remember]); }; }
  (0, eval)(BLOCK);
}

const times = (saved) => () => JSON.stringify({ ok: true, saved: !!saved, lat: 24.09, lon: 32.9, on: true,
  times: { 'المغرب': '17:02', 'الفجر': '05:12' } });

test('a saved prayer location answers without asking for the location again', async () => {
  reset({ native: times(true) });
  const out = await globalThis.nvAdhan('times', '');
  assert.equal(calls.gps, 0, 'the saved location must not cost another location read');
  assert.match(out, /موقعك المحفوظ/);
  assert.match(out, /المغرب 17:02/);
});

test('without that consent a question asks once, and the disclosure names the prayer service', async () => {
  reset({ native: times(false) });
  const out = await globalThis.nvAdhan('times', '');
  assert.equal(calls.gps, 1);
  assert.equal(calls.who, 'AlAdhan');
  assert.match(calls.why, /مواقيت الصلاة/);
  assert.match(out, /موقع الهاتف دلوقتي/);
});

test('turning the alarm on without agreeing to save arms the declared default and says so', async () => {
  reset({ consent: false, native: times(false) });
  const out = await globalThis.nvAdhan('on', '');
  assert.equal(calls.gps, 0, 'a refusal is not a reason to read the location anyway');
  assert.deepEqual(calls.arm, [['', '']]);
  assert.equal(calls.armAt.length, 0);
  assert.match(out, /موقع افتراضي \(طنطا\)/);
});

test('agreeing to save hands the coordinates over with remember=true', async () => {
  /* the answer comes back for the coordinates we just handed over, not from the store: the reply
     must still say the location is the saved one, because that is what just happened */
  reset({ consent: true, native: () => JSON.stringify({ ok: true, saved: false, location: 'page', on: true,
    times: { 'المغرب': '17:02' } }) });
  const out = await globalThis.nvAdhan('on', '');
  assert.deepEqual(calls.armAt, [['30.8', '31.1', true]]);
  assert.equal(calls.arm.length, 0);
  assert.match(out, /موقعك المحفوظ/);
});

test('the weather keeps its own one-time consent and never touches the prayer store', () => {
  const morning = PAGE.slice(PAGE.indexOf('async function morningInfo(){'), PAGE.indexOf('var morningOn='));
  assert.match(morning, /getPos\('Open-Meteo','معرفة الطقس'\)/);
  assert.doesNotMatch(morning, /nvPrayAskLocation|schedulePrayer/);
  assert.match(PAGE, /getPos\('AlAdhan','حساب مواقيت الصلاة'\)/);
});

test('nothing asks for a location six seconds after the page loads', () => {
  const at = PAGE.indexOf('setTimeout(function(){if(prayOn){');
  assert.ok(at > 0, 'the load-time re-arm is in the page');
  const tail = PAGE.slice(at, at + 320);
  assert.match(tail, /Android\.rearmPrayer/);
  assert.doesNotMatch(tail, /schedulePrayer\(/);
  assert.doesNotMatch(tail, /getPos\(/);
});

test('the native times bridge never falls back to coordinates saved earlier without the save consent', () => {
  const pt = JAVA.slice(JAVA.indexOf('public String prayerTimes('), JAVA.indexOf('public void scheduleMorning('));
  assert.ok(pt.length > 200, 'the times bridge is found');
  assert.match(pt, /savedPrayerLocation\(MainActivity\.this\)/);
  assert.doesNotMatch(pt, /pray_lat/, 'the old direct read is what let a stale location back in');
  assert.match(pt, /o\.put\("saved"/);
  assert.match(pt, /o\.put\("location", where\)/);
});

test('saving the prayer location is its own flag with one reader and one eraser', () => {
  assert.match(JAVA, /pray_loc_saved/);
  assert.match(JAVA, /public static double\[\] savedPrayerLocation\(/);
  assert.match(JAVA, /public static void forgetPrayerLocation\(/);
  assert.match(JAVA, /public static void rearmPrayerFromState\(/);
  assert.match(JAVA, /@JavascriptInterface public void schedulePrayerAt\(/);
  assert.match(JAVA, /@JavascriptInterface public void rearmPrayer\(\)/);
  // the old bridge never saves, so a caller cannot persist a location as a side effect
  const arm = JAVA.slice(JAVA.indexOf('@JavascriptInterface public void schedulePrayer(String lat'),
    JAVA.indexOf('@JavascriptInterface public void cancelPrayer()'));
  assert.match(arm, /armPrayer\(MainActivity\.this, la, lo, false\)/);
});

test('every re-arm site goes through the consented helper instead of reading old coordinates', () => {
  for (const [name, src] of [['boot', BOOT], ['service', ALIVE], ['notification', NOTIF]]) {
    assert.match(src, /rearmPrayerFromState/, name);
    assert.doesNotMatch(src, /pray_lat/, name);
  }
});

test('the lifecycle bridge is a named class, so the native-TTS inject step still finds one anonymous bridge', () => {
  assert.equal((JAVA.match(/        w\.addJavascriptInterface\(new Object\(\) \{/g) || []).length, 1);
  assert.match(JAVA, /w\.addJavascriptInterface\(new LifecycleBridge\(\), "NovaLifecycleNative"\)/);
  assert.match(JAVA, /private final class LifecycleBridge \{/);
});
