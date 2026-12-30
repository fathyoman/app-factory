/* تشغيل الفحص الشامل على الهارنس على دفعات.
 * الاستخدام:
 *   node ai-agent/diag-slice.mjs slice <from> <to>   → يشغّل شريحة أدوات ويضيف صفوفها للملف
 *   node ai-agent/diag-slice.mjs rest                → باقي الأقسام (جسور/موديلات/كتب/ذاكرة/صوت/تخزين/شبكة/بقايا)
 *   node ai-agent/diag-slice.mjs final               → يحمّل كل الصفوف ويطبع تقرير الصفحة نفسه
 * السبب: الهارنس بطيء (كل أداة بتاخد لحد ثانية في لقطة الحالة)، والجلسة الواحدة ليها مهلة.
 */
import { spawn } from 'node:child_process';
import { existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const page = join(here, 'index.html');
const STORE = '/workspace/diag-rows.json';
const REPORT = '/workspace/diag-full-report.txt';
const mode = process.argv[2] || 'final';

function findChrome() {
  const want = process.env.CHROME;
  const c = [want, '/usr/bin/google-chrome', '/usr/bin/google-chrome-stable', '/usr/bin/chromium', '/usr/bin/chromium-browser'];
  for (const x of c) if (x && existsSync(x)) return x;
  return null;
}
const bin = findChrome();
if (!bin) { console.log('skipped: no Chrome binary found.'); process.exit(2); }

const profile = mkdtempSync(join(tmpdir(), 'nova-full-'));
let child = null;
const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function connect() {
  const portFile = join(profile, 'DevToolsActivePort');
  let port = 0;
  for (let i = 0; i < 120; i++) {
    if (existsSync(portFile)) { port = Number(readFileSync(portFile, 'utf8').split('\n')[0]); if (port) break; }
    await sleep(100);
  }
  if (!port) throw new Error('Chrome never opened a debugging port');
  let target = null;
  for (let i = 0; i < 120; i++) {
    const list = await (await fetch('http://127.0.0.1:' + port + '/json/list')).json();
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

const STUB = `window.Android = window.Android || {}; (function(){ var fake = {
  bridgeProbe: function(){ return JSON.stringify({model:'test-box',android:'15',ver:'1.0 (test)',freeRamMb:1000,totalRamMb:2000,freeDiskMb:5000,wd:false,acc:false,notif:false,port:0,reach:false}); },
  statusJson: function(){ return ''; }, micWhy: function(){ return 'الصلاحية موجودة والميك مشفتوح'; },
  setOffline: function(){}, offlineNow: function(){ return '1'; }, saveDiag: function(){ return ''; },
  shareImage: function(){}, copyText: function(){}, speak: function(){}, ttsInfo: function(){ return '{}'; },
  appVersion: function(){ return '1'; },
  buildInfo: function(){ return JSON.stringify({versionCode:1,versionName:'1.0 (test)',spake2:false,llama:false,nativeTtsClass:false}); },
  storageJson: function(){ return JSON.stringify({models:{bytes:1048576,files:1},cache:{bytes:0,files:0}}); },
  storageModels: function(){ return JSON.stringify({ok:true,models:[],totalBytes:0}); },
  memoryContext: function(){ return ''; }, sendSms: function(){ return true; },
  sendWhatsApp: function(){ return true; }, sendEmail: function(){ return true; }, shareDiag: function(){ return ''; } };
for (var k in fake) { if (typeof window.Android[k] !== 'function') { window.Android[k] = fake[k]; } } })(); 1`;

let result = null;
try {
  child = spawn(bin, [
    '--headless=new', '--disable-gpu', '--no-sandbox', '--hide-scrollbars', '--allow-file-access-from-files',
    '--enable-unsafe-swiftshader', '--window-size=390,844', '--remote-debugging-port=0',
    '--autoplay-policy=no-user-gesture-required', '--user-data-dir=' + profile, 'file://' + page,
  ], { stdio: 'ignore' });
  const { ws, call } = await connect();
  await call('Runtime.enable');
  await call('Runtime.evaluate', { expression: 'try{localStorage.setItem("novaOffline","1");}catch(e){}' });
  await call('Page.enable');
  await call('Page.reload', { ignoreCache: true });
  await sleep(3000);
  const ev = async (expr, ms) => {
    const r = await call('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true, timeout: ms || 90000 });
    if (r.exceptionDetails) throw new Error('probe threw: ' + String((r.exceptionDetails.exception && r.exceptionDetails.exception.description) || r.exceptionDetails.text).slice(0, 300));
    return r.result.value;
  };
  const ready = await ev('typeof dgAllToolSection === ' + JSON.stringify('function'), 20000);
  if (!ready) { console.log('FAIL page never became ready'); process.exit(1); }
  await ev(STUB);

  let rows = [];
  try { rows = JSON.parse(readFileSync(STORE, 'utf8')); } catch (e) { rows = []; }
  if (mode === 'final') {
    await ev('DGALL.rows=' + JSON.stringify(rows) + ';DGALL.t0=Date.now();1');
    const inject = `(function(){ var names=(TOOLS&&TOOLS[0]?TOOLS[0].function_declarations.map(function(d){return d.name;}):[]); var have={}; DGALL.rows.forEach(function(r){have[r.name]=1;}); var miss=[]; names.forEach(function(n){ if(!have[n]){ miss.push(n); dgAllAdd('أدوات',n,'blocked','علّقت الصفحة أكتر من ٢٠ ثانية فاتخطت في الهارنس: الأداة نفسها اتقاست في هارنس تاني وعلّقت، وده عيب بيتقفل عليه مش قياس ناقص',{q:'علّقت',ms:0,kind:'?'}); } }); return miss; })()`;
    const miss = await ev(inject, 30000);
    console.log('injected rows for: ' + JSON.stringify(miss));
    const t = await ev('dgAllLeftoverSection(); dgReportText()', 60000);
    writeFileSync(REPORT, String(t || ''), 'utf8');
    result = { rows: rows.length, left: await ev('DGALL.leftover', 10000), report: String(t || '').length };
    ws.close();
  } else {
    const from = Number(process.argv[3] || 0), to = Number(process.argv[4] || 0);
    const limits = 'DGALL.readMs=1200;DGALL.writeMs=2000;DGALL.sendMs=1200;DGALL.modelMs=8000;DGALL.capMs=600000;DGALL.stop=false;1';
    if (mode === 'slice') {
      await ev('DGALL.rows=' + JSON.stringify(rows) + ';DGALL.t0=Date.now();DGALL.scrubbed=0;' + limits);
      const got = await ev('(async function(){var t=Date.now();await dgAllToolSection(' + from + ',' + to + ');return {rows:DGALL.rows.length,ms:Date.now()-t};})()', 95000);
      const all = await ev('(function(){return DGALL.rows;})()', 20000);
      writeFileSync(STORE, JSON.stringify(all), 'utf8');
      result = { mode: 'slice', from, to, added: got.rows - rows.length, ms: got.ms, total: got.rows };
    } else {
      await ev('DGALL.rows=' + JSON.stringify(rows) + ';DGALL.t0=Date.now();DGALL.scrubbed=0;' + limits);
      const got = await ev(`(async function(){
        var secs=[dgAllBridgeSection,dgAllModelSection,dgAllBookSection,dgAllMemorySection,dgAllVoiceSection,dgAllStorageSection,dgAllNetSection];
        for (var i=0;i<secs.length;i++){ try{ await secs[i](); }catch(e){} }
        dgAllLeftoverSection();
        return DGALL.rows.length;
      })()`, 95000);
      const all = await ev('(function(){return DGALL.rows;})()', 20000);
      writeFileSync(STORE, JSON.stringify(all), 'utf8');
      result = { mode: 'rest', total: got };
    }
    ws.close();
  }
} catch (e) {
  console.log('harness could not run: ' + ((e && e.message) || e));
} finally {
  if (child) try { child.kill('SIGKILL'); } catch (e) {}
  try { rmSync(profile, { recursive: true, force: true }); } catch (e) {}
}
console.log(JSON.stringify(result));
process.exit(result ? 0 : 2);
