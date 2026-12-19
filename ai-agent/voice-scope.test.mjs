/*
 * نطاق الصوت في المتصفح: الصفحة الحقيقية، والفحص على الدوال اللي بلوك مقفول بيعرّفها.
 *
 * السبب: فتحي شاف على 1284 السطر «صوت الجهاز فشل: nnSpeak is not defined». الدالة معرّفة في
 * index.html جوه (function(){...})()، والنداء برّه، فالصوت النيتف بيرمي ReferenceError ويروح
 * للسحابة. script-scope.test.mjs بيمسك الحالة ستاتيك؛ الملف ده بيثبتها على صفحة محمّلة فعلًا:
 * الدالة موجودة على window، والنداء بينتج نص للصوت النيتف مش استثناء.
 *
 * التشغيل: node ai-agent/voice-scope.test.mjs
 * محتاج Chrome (CHROME=/path). من غير Chrome بيخرج 2 «skipped»، مش 0.
 */
import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync, readFileSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const page = join(here, 'index.html');

function findChrome() {
  const candidates = [process.env.CHROME, '/usr/bin/google-chrome', '/usr/bin/google-chrome-stable', '/usr/bin/chromium', '/usr/bin/chromium-browser'];
  for (const c of candidates) if (c && existsSync(c)) return c;
  return null;
}

const PROBE = `(async () => {
  const out = {};
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  out.types = {};
  for (const n of ['nnSpeak','nnSt','micWhy','glGetMic','glEnabled','endLiveUI','glClose','boot','loadModel']) {
    out.types[n] = typeof window[n];
  }
  /* الهاتف المزيف: الصفحة بتنادي NativeTts بعد ما تجهّز النص، وده كل اللي محتاجينه هنا. */
  window.__spoke = null;
  window.NativeTts = { status: () => JSON.stringify({ have: true, ready: true, loading: false, downloading: false, err: '', dlDone: 0, dlTotal: 0 }),
                       init: () => true, speak: (t, p) => { window.__spoke = [t, p]; }, stop: () => {} };
  try { window.nnSpeak('أهلا يا فتحي'); } catch (e) { out.err = String((e && e.message) || e); }
  await sleep(600);
  out.spoke = window.__spoke;
  try { out.st = window.nnSt(); } catch (e) { out.stErr = String((e && e.message) || e); }
  return out;
})()`;

const bin = findChrome();
if (!bin) { console.log('skipped: no Chrome binary found (set CHROME=/path/to/chrome). Nothing was measured.'); process.exit(2); }

const profile = mkdtempSync(join(tmpdir(), 'nova-voice-'));
const url = 'file://' + page;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
let child = null;
let measured = null;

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
  child = spawn(bin, ['--headless=new', '--disable-gpu', '--no-sandbox', '--hide-scrollbars', '--allow-file-access-from-files',
    '--enable-unsafe-swiftshader', '--window-size=412,915', '--remote-debugging-port=0',
    '--autoplay-policy=no-user-gesture-required', `--user-data-dir=${profile}`, url], { stdio: 'ignore' });
  const { ws, call } = await connect();
  await call('Runtime.enable');
  await call('Page.enable');
  await sleep(2500);
  const res = await call('Runtime.evaluate', { expression: PROBE, awaitPromise: true, returnByValue: true, timeout: 60000 });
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

let bad = 0;
const check = (ok, msg) => { console.log((ok ? 'PASS ' : 'FAIL ') + msg); if (!ok) bad++; };

const want = ['nnSpeak', 'nnSt', 'micWhy', 'glGetMic', 'glEnabled', 'endLiveUI', 'glClose', 'boot', 'loadModel'];
const wrong = want.filter((n) => measured.types[n] !== 'function');
check(wrong.length === 0, 'كل الدوال اللي بلوك مقفول بيعرّفها وبرّه بيناديها موجودة على window' + (wrong.length ? ' — ناقصة: ' + wrong.join(', ') : ''));
check(!measured.err, 'نداء nnSpeak مبيرميش استثناء' + (measured.err ? ' — ' + measured.err : ''));
check(Array.isArray(measured.spoke) && measured.spoke[0] === 'أهلا يا فتحي',
  'الصوت النيتف استلم النص: ' + JSON.stringify(measured.spoke));
check(measured.st && measured.st.ready === true, 'nnSt بيرجّع حالة مفهومة: ' + JSON.stringify(measured.st || measured.stErr));

console.log(bad ? ('FAILURES: ' + bad) : 'ALL PASS');
process.exit(bad ? 1 : 0);
