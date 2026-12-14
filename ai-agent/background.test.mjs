/* تستات «الحياة في الخلفية» للجزء اللي اتصلّح: الأذان.
 * اللي بيتأكد منه: الصفحة بتسلّم الإحداثيات للطبقة الأصلية، والطبقة الأصلية هي اللي بتجيب المواقيت
 * وتضرب المنبه وتعيد ضربه بعد كل مرة وبعد إعادة التشغيل. اللي مابيتأكدش منه: إن المنبه بيضرب فعلاً
 * على تليفون فتحي — ده محتاج جهاز.
 * التشغيل: node ai-agent/background.test.mjs */
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const page = join(here, 'index.html');
const main = join(repo, 'app/src/main/java/com/builder/htmlapp/MainActivity.java');
const notif = join(repo, 'app/src/main/java/com/builder/htmlapp/NotificationReceiver.java');
const boot = join(repo, 'app/src/main/java/com/builder/htmlapp/BootReceiver.java');

const stub = `
import { readFileSync } from 'node:fs';
globalThis.window = globalThis;
const PAGE = readFileSync(${JSON.stringify(page)}, 'utf8');
const i = PAGE.indexOf('async function schedulePrayer(){');
const j = PAGE.indexOf('async function togglePray', i);
if (i < 0 || j < 0) { console.log('FAIL: schedulePrayer not found'); process.exit(1); }
const BLOCK = PAGE.slice(i, j);
const PB = PAGE.slice(PAGE.indexOf('/* ===== الصلاة والأذان ====='), PAGE.indexOf('/* ===== نهاية الصلاة والأذان ===== */'));
globalThis.localStorage = { getItem: () => null, setItem: () => {}, removeItem: () => {} };
globalThis.renderPray = () => {};
const calls = [];
globalThis.getPos = async () => ({ lat: 30.79, lon: 31.0 });
globalThis.prayOn = false;
globalThis.PNAMES = [['Fajr', '\u0627\u0644\u0641\u062c\u0631']];
globalThis.nativeFetch = async () => ({ ok: false, body: '{}' });
globalThis.Android = {
  schedulePrayer(lat, lon) { calls.push(['native', lat, lon]); },
  scheduleReminder() { calls.push(['legacy']); },
};
(0, eval)(PB);
(0, eval)(BLOCK);
const pass = m => { console.log('PASS: ' + m); process.exit(0); };
const fail = m => { console.log('FAIL: ' + m); process.exit(1); };
const sleep = ms => new Promise(r => setTimeout(r, ms));
`;

const tests = {
  t1_page_hands_the_coordinates_to_native: `
    globalThis.prayOn = true;
    const out = await schedulePrayer();
    if (out !== 'native') return fail('did not use the native path: ' + out);
    if (calls.length !== 1 || calls[0][0] !== 'native') return fail('native was not called: ' + JSON.stringify(calls));
    if (calls[0][1] !== '' || calls[0][2] !== '') return fail('a location was handed over without the save consent: ' + JSON.stringify(calls[0]));
    pass('without a save consent the page hands no location, and the native side uses the declared default');`,

  t1b_saving_the_location_is_a_separate_yes: `
    globalThis.prayOn = true;
    globalThis.confirm = () => true;
    calls.length = 0;
    globalThis.Android.schedulePrayerAt = (lat, lon, remember) => { calls.push(['saved', lat, lon, remember]); };
    const out = await schedulePrayer();
    if (out !== 'native') return fail('did not use the native path: ' + out);
    if (calls.length !== 1 || calls[0][0] !== 'saved') return fail('the saving bridge was not used: ' + JSON.stringify(calls));
    if (!calls[0][1] || !calls[0][2] || calls[0][3] !== true) return fail('the coordinates or the remember flag are wrong: ' + JSON.stringify(calls[0]));
    pass('a yes to saving hands the coordinates over with remember=true');`,

  t2_old_apk_still_gets_the_legacy_path: `
    delete globalThis.Android.schedulePrayer;
    calls.length = 0;
    globalThis.nativeFetch = async () => ({ ok: true, body: JSON.stringify({ data: { timings: { Fajr: '05:00' } } }) });
    globalThis.prayOn = true;
    await schedulePrayer();
    if (!calls.some(c => c[0] === 'legacy')) return fail('no fallback on an older APK: ' + JSON.stringify(calls));
    pass('an APK without the bridge still schedules through the old reminder path');`,

  t3_native_owns_the_daily_alarm: `
    const m = readFileSync(${JSON.stringify(main)}, 'utf8');
    if (m.indexOf('public static void schedulePrayerAlarms') < 0) return fail('no native scheduler');
    if (m.indexOf('api.aladhan.com') < 0) return fail('the native side does not fetch the timings');
    if (m.indexOf('setExactAndAllowWhileIdle') < 0) return fail('no exact alarm that survives Doze');
    if (m.indexOf('public static void cancelPrayerAlarms') < 0) return fail('no native cancel');
    if (m.indexOf('@JavascriptInterface public void schedulePrayer(') < 0) return fail('no bridge method');
    pass('native fetches, arms exact alarms, and can cancel them');`,

  t4_survives_a_fire_and_a_reboot: `
    const n = readFileSync(${JSON.stringify(notif)}, 'utf8');
    if (n.indexOf('"prayer".equals(kind)') < 0) return fail('the notification receiver ignores prayer');
    if (n.indexOf('rearmPrayerFromState') < 0) return fail('it does not re-arm after firing');
    const b = readFileSync(${JSON.stringify(boot)}, 'utf8');
    if (b.indexOf('rearmPrayerFromState') < 0) return fail('the boot receiver does not restore prayer');
    const m2 = readFileSync(${JSON.stringify(main)}, 'utf8');
    if (m2.indexOf('public static void rearmPrayerFromState') < 0) return fail('no consented re-arm helper');
    if (m2.indexOf('schedulePrayerAlarms(c, saved[0], saved[1], true)') < 0) return fail('the helper does not use the saved location through the consent gate');
    pass('re-arms after every fire and after a reboot, through the consented helper');`,

  t6_alive_toggle_and_service: `
    const src = readFileSync(${JSON.stringify(page)}, 'utf8');
    if (src.indexOf('Android.aliveStart()') < 0 || src.indexOf('Android.aliveStop()') < 0) return fail('the settings toggle does not start/stop the service');
    if (src.indexOf('data-for="aliveBtn"') < 0) return fail('no switch in the settings');
    const svc = readFileSync(${JSON.stringify(join(repo, 'app/src/main/java/com/builder/htmlapp/NovaAliveService.java'))}, 'utf8');
    if (svc.indexOf('START_STICKY') < 0) return fail('the service is not sticky');
    if (svc.indexOf('startForeground') < 0) return fail('the service does not go foreground');
    if (svc.indexOf('refreshSchedules') < 0) return fail('it does not re-arm the schedules when it starts');
    if (svc.indexOf('rearmPrayerFromState') < 0) return fail('it does not refresh the prayer alarms');
    const man = readFileSync(${JSON.stringify(join(repo, 'app/src/main/AndroidManifest.xml'))}, 'utf8');
    if (man.indexOf('NovaAliveService') < 0) return fail('the service is not in the manifest');
    if (man.indexOf('FOREGROUND_SERVICE_SPECIAL_USE') < 0) return fail('the special-use permission is missing (Android 14 refuses the service without it)');
    const boot2 = readFileSync(${JSON.stringify(boot)}, 'utf8');
    if (boot2.indexOf('NovaAliveService.start') < 0) return fail('it does not come back after a reboot');
    pass('toggle, sticky foreground service, schedule refresh, manifest, and boot restart are all wired');`,

  t5_off_switches_it_off: `
    const src = readFileSync(${JSON.stringify(page)}, 'utf8');
    if (src.indexOf('Android.cancelPrayer()') < 0) return fail('turning prayer off does not cancel the native alarms');
    pass('turning it off cancels the alarms instead of letting them run out');`,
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
    if (!o.length) console.log('FAIL ' + name + ': ' + e.message + '\n' + (e.stderr?.toString() || '').slice(0, 600));
  }
}
console.log(bad ? ('FAILURES: ' + bad) : 'ALL PASS');
process.exit(bad ? 1 : 0);
