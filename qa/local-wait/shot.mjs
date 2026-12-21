/* A/B on the defect itself: does the page stay alive while a local answer is being waited for?
 *
 * The probe runs the real page in headless Chrome at 412x915, stubs a bridge that is slow in both
 * shapes (the blocking `ask` spins the JS thread for 3 s, exactly like a bridge call that waits
 * inside itself, and the job API reports pending for the same 3 s), and calls the real
 * `localAnswer`. A 50 ms interval counts how many times the page got to run its own code during the
 * wait. If the page is frozen the counter barely moves; if it polls, the counter moves.
 *
 *   node qa/local-wait/shot.mjs [--page path/to/index.html] [--out file.png]
 *
 * Expected: the current page keeps the counter moving, and a page from before the fix (b.ask) does
 * not. The second run is what proves the measurement can see the defect, not just report a success.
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
const out = resolve(argOf('out', '/downloads/nova-local-wait-412x915.png'));
const bin = ['/usr/bin/google-chrome', '/usr/bin/chromium', '/usr/bin/chromium-browser'].find((p) => existsSync(p));
if (!bin) { console.log('no chrome'); process.exit(2); }

const SLOW_MS = 3000;

const PROBE = `(async () => {
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  const waitFor = async (fn, ms) => { const t0 = Date.now(); while (Date.now() - t0 < ms) { try { if (fn()) return true; } catch (e) {} await sleep(50); } return false; };
  const ready = await waitFor(() => typeof localAnswer === 'function' && typeof offlineJob === 'function', 25000);
  if (!ready) return { ready: false };

  /* One bridge, two shapes, the same cost. */
  const asked = [];
  let slowUntil = 0;
  window.Android = window.Android || {};
  window.NovaBrain = {
    ready: () => true,
    statusJson: () => JSON.stringify({ ready: true, engineReady: false }),
    /* The blocking shape: the JS thread is busy for the whole wait, which is what a bridge call that
       waits inside itself does to the page. */
    ask: (sys, user) => {
      asked.push(user);
      const t0 = Date.now();
      while (Date.now() - t0 < ${SLOW_MS}) {}
      return JSON.stringify({ ok: true, text: 'أنا شغالة من غير نت.', ms: ${SLOW_MS} });
    },
    jobStart: (kind, sys, user) => { asked.push(user); slowUntil = Date.now() + ${SLOW_MS}; return JSON.stringify({ id: 1, kind: kind }); },
    jobPoll: () => (Date.now() < slowUntil) ? JSON.stringify({ pending: true }) : JSON.stringify({ ok: true, text: 'أنا شغالة من غير نت.', ms: ${SLOW_MS} }),
    jobAbandon: () => JSON.stringify({ abandoned: true }),
  };

  /* The page's own heartbeat. A frozen page cannot run it. */
  window.__ticks = 0;
  setInterval(() => { window.__ticks++; }, 50);

  const t0 = Date.now();
  const ticks0 = window.__ticks;
  let res = null;
  try { res = await localAnswer('أنت نوفا، مساعد على الموبايل.', 'قولي جملة واحدة إنك شغالة من غير نت.'); }
  catch (e) { res = { ok: false, reason: String((e && e.message) || e) }; }
  const ticks = window.__ticks - ticks0;
  const wall = Date.now() - t0;

  return {
    ready: true,
    asked: asked.length,
    ticks: ticks,
    wallMs: wall,
    text: String((res && res.text) || ''),
    ok: !!(res && res.ok),
  };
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
  await sleep(400);
  const shot = await call('Page.captureScreenshot', { format: 'png' });
  writeFileSync(out, Buffer.from(shot.data, 'base64'));
  console.log('saved ' + out);
} finally {
  try { child && child.kill('SIGKILL'); } catch (e) {}
}
