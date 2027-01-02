/* تستات «مهمة على الموبايل» والقفل، بنفس طريقة gate-dialog.test.mjs: كل تست في عملية node لوحده.
 * التشغيل:  node ai-agent/phone-task.test.mjs
 *
 * اللي بيتست هنا هو الكود اللي في الصفحة نفسها: بيتقص من index.html بين علامتين، عشان التست
 * يفضل على النسخة اللي بتتشحن مش على نسخة تانية.
 */
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const target = join(here, 'index.html');

const stub = `
import { readFileSync } from 'node:fs';
globalThis.window = globalThis;
const PAGE = readFileSync(${JSON.stringify(target)}, 'utf8');
const B = 'var STEP_LABELS={';
const start = PAGE.indexOf('/* ===== مهمة على الموبايل من الشات =====');
const end = PAGE.indexOf(B, start);
if (start < 0 || end < 0) { console.log('FAIL: the phone-task block is not in the page'); process.exit(1); }
const BLOCK = PAGE.slice(start, end);

const store = new Map();
globalThis.localStorage = {
  getItem: k => (store.has(k) ? store.get(k) : null),
  setItem: (k, v) => store.set(k, String(v)),
  removeItem: k => store.delete(k),
  key: i => Array.from(store.keys())[i] || null,
  get length() { return store.size; },
};
globalThis.document = {
  getElementById: () => null,
  addEventListener: () => {},
  hidden: false,
};
globalThis.location = { search: '' };
const steps = [], msgs = [], dg = [], dbs = [];
globalThis.addStep = t => steps.push(String(t));
globalThis.addMsg = (c, t) => msgs.push([c, String(t)]);
globalThis.DG = { add: (k, t) => dg.push([k, String(t)]) };
globalThis.DB = { add: (k, t) => dbs.push([k, String(t)]) };
globalThis.HIST = [];
globalThis.confirmCalls = 0;
globalThis.confirmCard = async () => { globalThis.confirmCalls++; return globalThis.__ok !== false; };
globalThis.syncSw = () => {};
(0, eval)(BLOCK);   // indirect eval: the page's functions land on globalThis, like in the browser

const pass = m => { console.log('PASS: ' + m); process.exit(0); };
const fail = m => { console.log('FAIL: ' + m); process.exit(1); };
const sleep = ms => new Promise(r => setTimeout(r, ms));
`;

const tests = {
  t1_no_goal_runs_nothing: `
    const calls = [];
    globalThis.Android = { agentRun(g) { calls.push(g); }, agentConfig() {} };
    localStorage.setItem('aiProvider', 'groq');
    const out = await runPhoneTask({});
    if (calls.length) return fail('started a task with no goal: ' + JSON.stringify(calls));
    if (!/اكتب المهمة/.test(out)) return fail('unexpected answer: ' + out);
    pass('no goal -> nothing runs');`,

  t2_without_bridge_says_so: `
    globalThis.Android = {};
    const out = await runPhoneTask({ goal: 'افتح يوتيوب' });
    if (!/التطبيق بس/.test(out)) return fail('unexpected answer: ' + out);
    if (AG.on) return fail('AG.on stayed true');
    pass('no bridge -> the page says it is app-only');`,

  t3_pushes_config_then_starts_once: `
    const calls = [];
    globalThis.Android = {
      agentConfig(url, model, key, gem, gemModel) { calls.push(['cfg', url, model, key, gem]); },
      agentRun(goal) { calls.push(['run', goal]); },
    };
    localStorage.setItem('aiProvider', 'groq');
    localStorage.setItem('groqKey', 'gsk_x');
    localStorage.setItem('geminiKey', 'AIza_y');
    const out = await runPhoneTask({ goal: 'افتح انستجرام' });
    if (calls.length !== 2) return fail('expected config then run, got ' + JSON.stringify(calls));
    if (calls[0][0] !== 'cfg') return fail('config was not pushed first');
    if (calls[0][1] !== 'https://api.groq.com/openai/v1') return fail('wrong base url: ' + calls[0][1]);
    if (calls[0][3] !== 'gsk_x') return fail('wrong key: ' + calls[0][3]);
    if (calls[0][4] !== 'AIza_y') return fail('gemini key not passed: ' + calls[0][4]);
    if (calls[1][0] !== 'run' || calls[1][1] !== 'افتح انستجرام') return fail('wrong run call: ' + JSON.stringify(calls[1]));
    if (!AG.on) return fail('AG.on not set');
    if (!/بدأت/.test(out)) return fail('unexpected answer: ' + out);
    const again = await runPhoneTask({ goal: 'حاجة تانية' });
    if (calls.length !== 2) return fail('a second task started while one was running');
    if (!/مهمة شغالة/.test(again)) return fail('busy answer missing: ' + again);
    pass('config pushed, one run, second call refused while busy');`,

  t4_done_lands_in_the_chat: `
    globalThis.Android = { agentRun() {}, agentConfig() {} };
    AG.on = true;
    window.__onAgentDone(JSON.stringify({ ok: true, text: 'خلصت: فتحت يوتيوب', setup: false, task: 'x' }));
    if (AG.on) return fail('AG.on not cleared');
    if (!msgs.some(m => m[0] === 'bot' && m[1].indexOf('فتحت يوتيوب') >= 0)) return fail('no bot message: ' + JSON.stringify(msgs));
    if (!dbs.some(d => d[0] === 'model')) return fail('the answer was not saved to memory');
    msgs.length = 0;
    AG.on = true;
    window.__onAgentDone(JSON.stringify({ ok: false, text: 'مقفولة', setup: true }));
    if (!msgs.some(m => /خدمة إمكانية الوصول/.test(m[1]))) return fail('no setup hint: ' + JSON.stringify(msgs));
    pass('done posts the answer, saves it, and explains the setup when asked');`,

  t5_steps_are_shown: `
    window.__onAgentStep(JSON.stringify({ step: 'فتحت يوتيوب' }));
    if (!steps.some(s => s.indexOf('فتحت يوتيوب') >= 0)) return fail('step not shown: ' + JSON.stringify(steps));
    window.__onAgentStep('not json');
    if (steps.length !== 1) return fail('bad payload produced a line');
    pass('a step line is shown, junk is ignored');`,

  t6_lock_toggles_and_calls_the_native_lock: `
    let locked = 0;
    globalThis.Android = { lockApp() { locked++; } };
    if (lockOn()) return fail('lock on by default');
    lockTog();
    if (!lockOn()) return fail('toggle did not store the setting');
    if (locked !== 1) return fail('lockApp not called on enable');
    lockTog();
    if (lockOn()) return fail('toggle did not clear the setting');
    if (locked !== 1) return fail('lockApp called on disable');
    pass('lock is opt-in, calls the native lock screen, and clears');`,

  t8_safe_task_runs_without_generic_confirmation: `
    const calls = [];
    globalThis.Android = { agentRun(g) { calls.push(['run', g]); }, agentConfig() { calls.push(['cfg']); } };
    globalThis.__ok = false;
    const out = await runPhoneTask({ goal: 'افتح الإعدادات' });
    if (calls.length !== 2 || calls[0][0] !== 'cfg' || calls[1][0] !== 'run') return fail('safe task did not start directly: ' + JSON.stringify(calls));
    if (globalThis.confirmCalls !== 0) return fail('a redundant generic confirmation was shown');
    if (!/بدأت/.test(out)) return fail('unexpected answer: ' + out);
    if (!AG.on) return fail('task slot was not held while running');
    pass('a safe user-requested task starts directly; native risk gates remain responsible for sensitive actions');`,

  t9_risky_task_asks_first_and_safe_task_does_not: `
    const calls = [];
    globalThis.Android = { agentRun(g) { calls.push(['run', g]); }, agentConfig() { calls.push(['cfg']); } };
    const reset = () => { calls.length = 0; globalThis.confirmCalls = 0; AG.on = false; };
    /* حذف: بيسأل، ولو اتلغى مايتنفذش */
    reset(); globalThis.__ok = false;
    const out1 = await runPhoneTask({ goal: 'امسح محادثة واتساب' });
    if (globalThis.confirmCalls !== 1) return fail('delete did not ask: ' + globalThis.confirmCalls);
    if (calls.some(c => c[0] === 'run')) return fail('delete ran after being declined');
    if (!/اتلغت/.test(out1)) return fail('unexpected answer: ' + out1);
    if (AG.on) return fail('slot still held after cancel');
    /* حذف: بالموافقة بيتنفذ */
    reset(); globalThis.__ok = true;
    await runPhoneTask({ goal: 'امسح محادثة واتساب' });
    if (!calls.some(c => c[0] === 'run')) return fail('delete did not run after approval');
    /* إرسال وفلوس وباسورد: بيسألوا */
    for (const g of ['ابعت رسالة لمحمد', 'حوّل ٥٠ جنيه', 'اكتب الباسورد في الخانة']) {
      reset(); globalThis.__ok = false;
      await runPhoneTask({ goal: g });
      if (globalThis.confirmCalls !== 1) return fail('did not ask for: ' + g);
    }
    /* آمن: مايسألش */
    for (const g of ['افتح يوتيوب', 'انزل تحت واقرا الرسايل', 'اكتب في خانة البحث']) {
      reset(); globalThis.__ok = true;
      await runPhoneTask({ goal: g });
      if (globalThis.confirmCalls !== 0) return fail('asked unnecessarily for: ' + g);
      if (!calls.some(c => c[0] === 'run')) return fail('safe task did not start: ' + g);
    }
    pass('delete/send/money/password ask once; open/scroll/type start directly');`,

  t7_version_falls_back_to_the_apk: `
    let asked = 0;
    globalThis.Android = { appVersion() { asked++; return 1189; } };
    window.__nvVC = 0;
    /* النسخة بقت من دالة واحدة (nvInstalledVc): النظام الأول والختم بديل. السنيبت بقى
       بلوك البداية + الدالة، والتأكيدات زي ما هي. */
    const L1 = 'if(!window.__nvVC){window.__nvVC=Number((location.search.match(/[?&]vc=(\\\\d+)/)||[])[1])||0;}';
    const i1 = PAGE.indexOf(L1), i2 = PAGE.indexOf('function nvInstalledVc');
    if (i1 < 0 || i2 < 0) return fail('the version fallback is not in the page');
    const i3 = PAGE.indexOf('return Number(window.__nvVC)||0;', i2);
    if (i3 < 0) return fail('the version fallback has no stamp tail');
    const SNIP = PAGE.slice(i1, PAGE.indexOf('}', i3) + 1);
    (0, eval)(SNIP);
    if (asked !== 1) return fail('appVersion not asked: ' + asked);
    if (window.__nvVC !== 1189) return fail('version not taken from the APK: ' + window.__nvVC);
    if (nvInstalledVc() !== 1189) return fail('installed version not taken from the APK: ' + nvInstalledVc());
    /* القاعدة اتغيّرت بقرار فتحي (٢ يناير): رقم أندرويد هو اللي بيحكم، والختم بتاع اللينك بديل
       لما مفيش جسر. قبل كده كان اللينك بيسبق الجسر، وده اللي كان بيخلي الصفحة تقول «إنت على
       أحدث نسخة» وهي مش على آخر نسخة. فالتأكيد هنا بقى: الجسر بيكسب لو موجود، والختم بيكسب لو
       الجسر مش موجود. */
    window.__nvVC = 0;
    location.search = '?vc=1175';
    (0, eval)(SNIP);
    if (window.__nvVC !== 1189) return fail('the APK version must win over the link stamp: ' + window.__nvVC);
    globalThis.Android = null;
    window.__nvVC = 0;
    (0, eval)(SNIP);
    if (window.__nvVC !== 1175) return fail('with no bridge the link stamp answers: ' + window.__nvVC);
    pass('the APK answers when there is a bridge; the link stamp answers only without one');`,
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
    if (!o.length) { console.log('FAIL ' + name + ': ' + e.message); }
  }
}
console.log(bad ? ('FAILURES: ' + bad) : 'ALL PASS');
process.exit(bad ? 1 : 0);
