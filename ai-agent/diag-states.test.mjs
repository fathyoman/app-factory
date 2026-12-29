/*
 * Diag-harness state test.
 *
 * Loads the real ai-agent/index.html in headless Chrome, stubs just enough of the phone for the
 * page to boot, runs the diagnostic self-test and reads back what each row was graded as.
 * It exists to prove three things that the old harness got wrong:
 *   - a dry-run skill is SIMULATED and is not counted in the pass total
 *   - a test that cannot run says BLOCKED and names what is missing, instead of going red or green
 *   - the saved report lists every test that ran, not only the ones named in DGMETA
 *
 * Run: node ai-agent/diag-states.test.mjs
 * Needs a Chrome binary (CHROME=/path overrides /usr/bin/google-chrome). No npm packages.
 * No Chrome exits 2 with "skipped", never 0.
 */
import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const page = join(here, 'index.html');

function findChrome() {
  const want = process.env.CHROME;
  const candidates = [want, '/usr/bin/google-chrome', '/usr/bin/google-chrome-stable', '/usr/bin/chromium', '/usr/bin/chromium-browser'];
  for (const c of candidates) if (c && existsSync(c)) return c;
  return null;
}

const PROBE = `(async () => {
  const out = {};
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  const waitFor = async (fn, ms) => { const t0 = Date.now(); while (Date.now() - t0 < ms) { try { if (fn()) return true; } catch (e) {} await sleep(100); } return false; };
  out.ready = await waitFor(() => typeof dgSelfTest === 'function' && typeof dgReportText === 'function' && typeof runTool === 'function', 25000);
  if (!out.ready) return out;
  // The phone side the page expects at call time. Enough for the page to boot and for the diag to
  // reach a verdict on every row; nothing here pretends to be a working recorder or model.
  window.Android = window.Android || {};
  const fake = { bridgeProbe: () => JSON.stringify({ model: 'test-box', android: '15', ver: '1.0 (test)', freeRamMb: 1000, totalRamMb: 2000, freeDiskMb: 5000, wd: false, acc: false, notif: false, port: 0, reach: false }),
                 statusJson: () => '', micWhy: () => 'الصلاحية موجودة والميك مشفتوح', setOffline: () => {}, offlineNow: () => '1', saveDiag: () => '', shareImage: () => '', copyText: () => {}, speak: () => {}, ttsInfo: () => '{}' };
  for (const k of Object.keys(fake)) { if (typeof window.Android[k] !== 'function') window.Android[k] = fake[k]; }
  await dgSelfTest();
  const rows = [];
  for (const k of Object.keys(DGRES)) rows.push([k, DGRES[k].state, DGRES[k].prov, DGRES[k].why || '']);
  out.rows = rows;
  out.sum = window.__dgSum || '';
  out.say = window.__dgSay || '';
  out.text = dgReportText();
  out.tally = (typeof dgTally === 'function') ? dgTally() : null;
  out.logTests = (DG.buf || []).filter(l => l.k === 'test').map(l => l.m);
  out.logSkills = (DG.buf || []).filter(l => l.k === 'skill').map(l => l.m);
  out.logRun = (DG.buf || []).filter(l => l.k === 'run').map(l => l.m);
  out.skillRows = DGSKILLRES.map(r => [r.n, r.state, r.grade]);
  out.units = DGUNITS.map(u => [u.name, dgUnitState(u).state, u.tests.slice()]);
  out.repairs = (DGREPLOG || []).map(r => [r.name, r.outcome]);
  return out;
})()`;

const bin = findChrome();
if (!bin) {
  console.log('skipped: no Chrome binary found (set CHROME=/path/to/chrome). Nothing was measured.');
  process.exit(2);
}

const profile = mkdtempSync(join(tmpdir(), 'nova-diag-'));
const url = 'file://' + page;
let child = null;
let measured = null;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function connect() {
  const portFile = join(profile, 'DevToolsActivePort');
  let port = 0;
  for (let i = 0; i < 100; i++) {
    if (existsSync(portFile)) { port = Number(readFileSync(portFile, 'utf8').split('\n')[0]); if (port) break; }
    await sleep(100);
  }
  if (!port) throw new Error('Chrome never opened a debugging port');
  let target = null;
  for (let i = 0; i < 100; i++) {
    const list = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json();
    target = list.find((t) => t.type === 'page' && t.url.startsWith('file://'));
    if (target) break;
    await sleep(100);
  }
  if (!target) throw new Error('Chrome opened no page target');
  const ws = new WebSocket(target.webSocketDebuggerUrl);
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = () => rej(new Error('debug socket refused')); });
  let id = 0;
  const pending = new Map();
  ws.onmessage = (ev) => { const msg = JSON.parse(ev.data); if (msg.id && pending.has(msg.id)) { pending.get(msg.id)(msg); pending.delete(msg.id); } };
  const call = (method, params = {}) => new Promise((res, rej) => {
    const myId = ++id;
    pending.set(myId, (msg) => (msg.error ? rej(new Error(msg.error.message)) : res(msg.result)));
    ws.send(JSON.stringify({ id: myId, method, params }));
  });
  return { ws, call };
}

try {
  child = spawn(bin, [
    '--headless=new', '--disable-gpu', '--no-sandbox', '--hide-scrollbars', '--allow-file-access-from-files',
    '--enable-unsafe-swiftshader', '--window-size=390,844', '--remote-debugging-port=0',
    '--autoplay-policy=no-user-gesture-required', `--user-data-dir=${profile}`, url,
  ], { stdio: 'ignore' });

  const { ws, call } = await connect();
  await call('Runtime.enable');
  await call('Runtime.evaluate', { expression: `try{localStorage.setItem("novaOffline","1");}catch(e){};` });
  await call('Page.enable');
  await call('Page.reload', { ignoreCache: true });
  await sleep(2500);

  const res = await call('Runtime.evaluate', { expression: PROBE, awaitPromise: true, returnByValue: true, timeout: 170000 });
  if (res.exceptionDetails) throw new Error('probe threw: ' + JSON.stringify((res.exceptionDetails.exception && res.exceptionDetails.exception.description) || res.exceptionDetails.text));
  measured = res.result.value;
  ws.close();
} catch (e) {
  console.log('harness could not run: ' + ((e && e.message) || e));
} finally {
  if (child) try { child.kill('SIGKILL'); } catch (e) {}
  try { rmSync(profile, { recursive: true, force: true }); } catch (e) {}
}

if (!measured) process.exit(2);
if (!measured.ready) { console.log('FAIL the page never became ready; nothing was measured'); process.exit(1); }

const rows = measured.rows || [];
const byState = (s) => rows.filter((r) => r[1] === s);
let bad = 0;
const check = (ok, msg) => { console.log((ok ? 'PASS ' : 'FAIL ') + msg); if (!ok) bad++; };

console.log('rows: ' + rows.length + ' · ' + JSON.stringify(measured.tally));
console.log('summary: ' + measured.sum);
console.log('run header: ' + JSON.stringify(measured.logRun));

check(rows.length >= 18, 'every test that ran produced a row (' + rows.length + ' rows)');
check(measured.tally && measured.tally.sim > 0, 'dry-run skills are graded SIMULATED (' + (measured.tally && measured.tally.sim) + ')');
check(measured.tally && measured.tally.blocked > 0, 'tests that could not run are graded BLOCKED (' + (measured.tally && measured.tally.blocked) + ')');

const simSkills = (measured.skillRows || []).filter((r) => r[1] === 'sim').map((r) => r[0]);
check(simSkills.length > 0, 'at least one skill is a simulation: ' + simSkills.slice(0, 3).join(', '));
const simNamed = (measured.logSkills || []).filter((m) => / -> simulated/.test(m));
check(simNamed.length === simSkills.length, 'the log calls every simulated skill simulated (' + simNamed.length + '/' + simSkills.length + ')');

// The old harness wrote "PASS <name>" into the log before deciding the row was grey. No log line may
// claim PASS for a row the report grades blocked or simulated.
const logPass = (measured.logTests || []).filter((m) => m.startsWith('PASS ')).map((m) => m.slice(5));
const mislabelled = logPass.filter((n) => { const r = rows.find((x) => x[0] === n); return r && r[1] !== 'pass'; });
check(mislabelled.length === 0, 'no log line says PASS for a blocked or simulated row' + (mislabelled.length ? ': ' + mislabelled.join(', ') : ''));

const text = measured.text || '';
// Only the tests section: the skills and live sections use the same four words on purpose.
const testsSection = (text.split(/^--- tests \(\d+\) ---$/m)[1] || '').split(/^--- /m)[0];
const listed = (testsSection.match(/^(PASS|FAIL|MISSING|BLOCKED|SIMULATED) /gm) || []).length;
check(listed === rows.length, 'the saved report lists every test row (' + listed + '/' + rows.length + ')');
check(!/MISSING-TESTS ::/.test(text), 'no test named in DGMETA is missing a result');
check(/counts: /.test(text) && /simulated \(not a pass\)/.test(text), 'the report carries the four counts and marks simulation as not a pass');
check(/=== run /.test(text), 'the report starts with a dated run header');
check(rows.every((r) => r[1] !== undefined), 'every row has a state, not a bare boolean');
check(!/^(PASS|FAIL) (لايف)/.test(text) || !/^لايف/m.test(text), 'the Gemini line is never a plain pass on a key alone');

// The five units, and the rule that a unit is only green when every row it owns measured something.
const units = measured.units || [];
check(units.length === 5, 'the report carries five units (' + units.length + ')');
let unitBad = 0;
for (const [name, state, tests] of units) {
  const owned = tests.map((t) => rows.find((r) => r[0] === t)).filter(Boolean);
  const anyFail = owned.some((r) => r[1] === 'fail');
  const allPass = owned.length === tests.length && owned.every((r) => r[1] === 'pass');
  const want = anyFail ? 'fail' : (allPass ? 'pass' : 'blocked');
  if (state !== want) { unitBad++; console.log('  unit ' + name + ' says ' + state + ', rows say ' + want); }
}
check(unitBad === 0, 'no unit is greener than the rows it owns');
check(/--- units \(5\) ---/.test(text), 'the saved report lists the units');
check(/^verdict: /m.test(text), 'the saved report ends with one overall verdict');

const live = rows.find((r) => r[0] === 'لايف');
check(!!live && live[1] === 'blocked', 'لايف is BLOCKED without a live session (' + JSON.stringify(live) + ')');

console.log(bad ? ('\n' + bad + ' check(s) failed') : '\nall checks passed');
process.exit(bad ? 1 : 0);
