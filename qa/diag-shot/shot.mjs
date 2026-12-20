/* لقطة ٤١٢×٩١٥ لسطر التشخيص اللي فيه سجل الاسترجاع.
 *
 * بتحمّل الصفحة الحقيقية في كروم هيدلس، بتعمل stub للجسر بما فيه NovaRecall اللي بيرجّع
 * recalls: 7، بتشغّل التشخيص الحقيقي، وبتفتح اللوحة وبتصوّرها.
 *
 * التشغيل: node qa/diag-shot/shot.mjs [ملف الخروج]
 * محتاج كروم. اللقطة اللي اتقرت: 412×915، سطر «ذاكرة البحث» فيه «سجل الاسترجاع 7 استعلام».
 */
import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync, readFileSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const page = join(here, '../../ai-agent/index.html');
const out = process.argv[2] || '/downloads/nova-diag-recall-412x915.png';
const bin = ['/usr/bin/google-chrome', '/usr/bin/chromium', '/usr/bin/chromium-browser'].find((p) => existsSync(p));
if (!bin) { console.log('no chrome'); process.exit(2); }

const PROBE = `(async () => {
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  const waitFor = async (fn, ms) => { const t0 = Date.now(); while (Date.now() - t0 < ms) { try { if (fn()) return true; } catch (e) {} await sleep(100); } return false; };
  const ready = await waitFor(() => typeof dgSelfTest === 'function' && typeof runTool === 'function', 25000);
  if (!ready) return { ready: false };
  window.Android = window.Android || {};
  const fake = {
    bridgeProbe: () => JSON.stringify({ model: 'test-box', android: '15', ver: '1.0 (test)', freeRamMb: 1000, totalRamMb: 2000, freeDiskMb: 5000, why: '' }),
    statusJson: () => '', micWhy: () => 'الصلاحية موجودة والميك مشفتوح', setOffline: () => {}, offlineNow: () => '1',
    saveDiag: () => '/tmp/x.txt', speak: () => {}, stopSpeaking: () => {}, setStatusBarColor: () => {}, setNavBarColor: () => {}
  };
  for (const k of Object.keys(fake)) { if (typeof window.Android[k] !== 'function') window.Android[k] = fake[k]; }
  /* الجسر اللي السطر بيقرا منه: سبع استعلامات في السجل، عشان الرقم يبان. */
  window.NovaRecall = {
    add: () => true, addBatch: () => 0, day: () => true, daysCount: () => 3, fts: () => true,
    count: () => 42,
    stats: () => JSON.stringify({ written: 42, failed: 0, recalls: 7, facts: 3, links: 5, last: '' }),
    search: () => '[]', migrate: () => 0
  };
  await dgSelfTest();
  const box = document.getElementById('dgBox');
  if (box) { box.style.display = 'flex'; }
  const t = document.getElementById('dgText');
  const txt = (typeof dgReportText === 'function') ? dgReportText() : '';
  if (t) { t.textContent = txt; }
  const row = (typeof DGRES !== 'undefined' && DGRES['ذاكرة البحث']) ? DGRES['ذاكرة البحث'] : null;
  return { ready: true, hasBox: !!box, row: row ? [row.state, row.prov || '', row.why || ''] : null, text: txt.slice(0, 4000) };
})()`;

const profile = mkdtempSync(join(tmpdir(), 'nova-shot-'));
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
  await call('Runtime.evaluate', { expression: 'try{localStorage.setItem("novaOffline","1");}catch(e){}' });
  await call('Page.reload', { ignoreCache: true });
  await sleep(2500);
  const r = await call('Runtime.evaluate', { expression: PROBE, awaitPromise: true, returnByValue: true, timeout: 180000 });
  const val = r.result && r.result.value;
  console.log(JSON.stringify(val, null, 1));
  await sleep(600);
  const shot = await call('Page.captureScreenshot', { format: 'png' });
  writeFileSync(out, Buffer.from(shot.data, 'base64'));
  console.log('saved ' + out);
} finally {
  try { child && child.kill('SIGKILL'); } catch (e) {}
}
