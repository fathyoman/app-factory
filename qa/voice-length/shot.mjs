/* لقطة 412x915 للوحة التشخيص بعد ما صوت الموبايل يتكلم: السطر بيقول المدة المقاسة.
 *
 *   node qa/voice-length/shot.mjs --out /downloads/nova-voice-row-412x915.png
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
  const ready = await waitFor(() => typeof dgOpen === 'function', 25000);
  if (!ready) return { ready: false, tailRow: typeof tailRow, dgOpen: typeof dgOpen, err: String(window.__bootErr || '') };
  window.TAILR.voice = 1;
  window.TAILR.voiceSec = 3.4;
  window.TAILR.voiceAt = Date.now();
  /* اللوحة بتتفتح؛ السطر نفسه بيتحسب في دالة مش عامة على window، فالصورة بتوري اللوحة والنص
     بيتأكد من التست (ai-agent/voice-length.test.mjs). */
  dgOpen();
  await sleep(1200);
  return { ready: true };
})()`;

const PROBE_END = `(async () => ({ ok: true }))()`;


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
