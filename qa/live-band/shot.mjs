/* «الشريط الحي»: لقطة 412x915 للشريط البديل جوه الصفحة، وشهادة إنه بيتشال لما المهمة تخلص.
 *
 * الصفحة الحقيقية في headless Chrome. الجسر مستبدل: مهمة محلية بتفضل pending شوية، وNovaBand
 * بيقول الشكل اللي عايزين نقيسه. --mode inapp: الشريط جوه الصفحة. --mode notification: الستاتس بار،
 * والصفحة ما بترسمش حاجة.
 *
 *   node qa/live-band/shot.mjs --mode inapp --out /downloads/nova-band-412x915.png
 */
import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const argOf = (name, fallback) => {
  const i = process.argv.indexOf('--' + name);
  return i > 0 && process.argv[i + 1] ? process.argv[i + 1] : fallback;
};
const page = resolve(argOf('page', join(here, '../../ai-agent/index.html')));
const mode = argOf('mode', 'inapp');
const out = resolve(argOf('out', '/downloads/nova-band-412x915.png'));
const bin = ['/usr/bin/google-chrome', '/usr/bin/chromium', '/usr/bin/chromium-browser'].find((p) => existsSync(p));
if (!bin) { console.log('no chrome'); process.exit(2); }

const JOB_MS = 6000;

const PROBE = `(async () => {
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  const waitFor = async (fn, ms) => { const t0 = Date.now(); while (Date.now() - t0 < ms) { try { if (fn()) return true; } catch (e) {} await sleep(50); } return false; };
  const ready = await waitFor(() => typeof offlineJob === 'function' && typeof bandStart === 'function', 25000);
  if (!ready) return { ready: false };
  const mode = ${JSON.stringify(mode)};
  const calls = { start: 0, step: 0, end: 0 };
  window.NovaBand = {
    state: () => mode,
    start: () => { calls.start++; return true; },
    step: () => { calls.step++; return true; },
    end: () => { calls.end++; },
  };
  const until = Date.now() + ${JOB_MS};
  window.NovaBrain = {
    ready: () => true,
    statusJson: () => JSON.stringify({ ready: true }),
    jobStart: () => JSON.stringify({ id: 7, kind: 'ask' }),
    jobPoll: () => (Date.now() < until) ? JSON.stringify({ pending: true }) : JSON.stringify({ ok: true, text: 'تمام', ms: 1 }),
    jobAbandon: () => JSON.stringify({ abandoned: true }),
  };
  const job = offlineJob('ask', '', 'قولي جملة', 20000).then(r => { window.__jobDone = true; return r; });
  await sleep(2600);
  const el = document.getElementById('nova-band');
  return {
    ready: true,
    mode: mode,
    shape: BAND.shape,
    stripPresent: !!el,
    stripText: el ? (document.getElementById('nova-band-txt') || {}).textContent : '',
    stripWidth: el ? (document.getElementById('nova-band-bar') || { style: {} }).style.width : '',
    calls: calls,
  };
})()`;

const PROBE_END = `(async () => {
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  const t0 = Date.now();
  while (Date.now() - t0 < 20000) { if (window.__jobDone) break; await sleep(100); }
  await sleep(300);
  const el = document.getElementById('nova-band');
  return { jobDone: !!window.__jobDone, stripAfterEnd: !!el, calls: (window.NovaBand ? 'n/a' : 'n/a') };
})()`;


const profile = mkdtempSync(join(tmpdir(), 'nova-wait-'));
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
let child = null;
try {
  child = spawn(bin, ['--headless=new', '--disable-gpu', '--no-sandbox', '--hide-scrollbars',
    '--allow-file-access-from-files', '--enable-unsafe-swiftshader', '--window-size=412,915',
    '--remote-debugging-port=0', '--force-device-scale-factor=1', `--user-data-dir=${profile}`, 'file://' + page], { stdio: 'ignore' });
  const portFile = join(profile, 'DevToolsActivePort');
  let port = 0;
  for (let i = 0; i < 100; i++) { if (existsSync(portFile)) { port = Number(readFileSync(portFile, 'utf8').split('\n')[0]); if (port) break; } await sleep(100); }
  if (!port) throw new Error('no debug port');
  let target = null;
  for (let i = 0; i < 100; i++) { const list = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json(); target = list.find((t) => t.type === 'page' && t.url.startsWith('file://')); if (target) break; await sleep(100); }
  if (!target) throw new Error('no page target');
  const ws = new WebSocket(target.webSocketDebuggerUrl);
  await new Promise((res, rej) => { ws.onopen = res; ws.onerror = () => rej(new Error('ws refused')); });
  let id = 0; const pending = new Map();
  ws.onmessage = (ev) => { const m = JSON.parse(ev.data); if (m.id && pending.has(m.id)) { pending.get(m.id)(m); pending.delete(m.id); } };
  const call = (method, params = {}) => new Promise((res, rej) => { const my = ++id; pending.set(my, (m) => (m.error ? rej(new Error(m.error.message)) : res(m.result))); ws.send(JSON.stringify({ id: my, method, params })); });
  await call('Runtime.enable'); await call('Page.enable');
  await call('Emulation.setDeviceMetricsOverride', { width: 412, height: 915, deviceScaleFactor: 2, mobile: true });
  await sleep(2500);
  const r = await call('Runtime.evaluate', { expression: PROBE, awaitPromise: true, returnByValue: true, timeout: 180000 });
  const val = r.result && r.result.value;
  console.log(JSON.stringify(val, null, 1));
  await sleep(200);
  const shot = await call('Page.captureScreenshot', { format: 'png' });
  writeFileSync(out, Buffer.from(shot.data, 'base64'));
  console.log('saved ' + out);
  const r2 = await call('Runtime.evaluate', { expression: PROBE_END, awaitPromise: true, returnByValue: true, timeout: 180000 });
  console.log('after end: ' + JSON.stringify(r2.result && r2.result.value));
} finally {
  try { child && child.kill('SIGKILL'); } catch (e) {}
}
