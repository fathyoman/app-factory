// إثبات حقيقي من Chrome: الجملة → الأداة اتعملت → دوسة بتغيّر الرقم → بعد reload لسه موجودة.
//
// التشغيل: node qa/forge-shot/run.mjs [outDir]
//
// بيشتغل على Chrome حقيقي (headless) بمقاس تليفون 390×844، والصفحة اللي بيحملها هي
// ai-agent/index.html نفسها اللي بتتحط في الـAPK. الدوسة على «+» دوسة موس حقيقية على إحداثيات
// جوه الإطار المقفول، مش نداء دالة. والـreload بيمسح الذاكرة الحيّة ويسيب localStorage، فلو
// الأداة رجعت بعد الـreload يبقى اتحفظت فعلًا.
import fs from 'node:fs';
import http from 'node:http';
import path from 'node:path';
import { spawn } from 'node:child_process';
import os from 'node:os';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '../..');
const WWW = path.join(ROOT, 'ai-agent');
const OUT = process.argv[2] || (fs.existsSync('/downloads') ? '/downloads/forge' : path.join(os.tmpdir(), 'forge-shots'));
const PORT = 8200 + Math.floor(Math.random() * 300);
const CDP_PORT = 9400 + Math.floor(Math.random() * 300);
const SENTENCE = 'عايز حاجة أعدّ بيها القهوة اللي بشربها';

fs.mkdirSync(OUT, { recursive: true });
const report = { sentence: SENTENCE, steps: [], errors: [], ok: false };

const TYPES = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.json': 'application/json; charset=utf-8', '.css': 'text/css', '.png': 'image/png', '.svg': 'image/svg+xml', '.woff2': 'font/woff2' };
const server = http.createServer((req, res) => {
  const rel = decodeURIComponent(req.url.split('?')[0]);
  const file = path.join(WWW, rel === '/' ? 'index.html' : rel);
  if (!file.startsWith(WWW) || !fs.existsSync(file) || fs.statSync(file).isDirectory()) { res.writeHead(404); res.end('no'); return; }
  res.writeHead(200, { 'content-type': TYPES[path.extname(file)] || 'application/octet-stream' });
  fs.createReadStream(file).pipe(res);
});
await new Promise((r) => server.listen(PORT, '127.0.0.1', r));

const profile = fs.mkdtempSync('/tmp/chr-forge-');
const chrome = spawn('google-chrome', [
  '--headless=new', '--no-sandbox', '--disable-gpu', '--hide-scrollbars', '--mute-audio',
  '--disable-background-timer-throttling', '--disable-renderer-backgrounding',
  '--remote-debugging-port=' + CDP_PORT, '--user-data-dir=' + profile,
  '--window-size=390,844', 'about:blank'
], { stdio: ['ignore', 'pipe', 'pipe'] });
chrome.stderr.on('data', () => {});
const kill = () => { try { chrome.kill('SIGKILL'); } catch (e) {} try { server.close(); } catch (e) {} };
process.on('exit', kill);
process.on('uncaughtException', (e) => { console.error(e); kill(); process.exit(1); });

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function target() {
  for (let i = 0; i < 80; i += 1) {
    try {
      const list = await (await fetch('http://127.0.0.1:' + CDP_PORT + '/json/list')).json();
      const page = list.find((t) => t.type === 'page');
      if (page && page.webSocketDebuggerUrl) { return page.webSocketDebuggerUrl; }
    } catch (e) {}
    await sleep(250);
  }
  throw new Error('chrome did not open a debug port');
}

const ws = new WebSocket(await target());
await new Promise((res, rej) => { ws.onopen = res; ws.onerror = rej; });

let seq = 0;
const waiting = new Map();
const iframes = [];
ws.onmessage = (ev) => {
  const msg = JSON.parse(ev.data);
  if (msg.id && waiting.has(msg.id)) {
    const { resolve, reject } = waiting.get(msg.id);
    waiting.delete(msg.id);
    if (msg.error) { reject(new Error(msg.error.message)); } else { resolve(msg.result); }
    return;
  }
  if (msg.method === 'Runtime.exceptionThrown') { report.errors.push('exception: ' + (msg.params.exceptionDetails.text || '')); }
  if (msg.method === 'Runtime.consoleAPICalled' && msg.params.type === 'error') {
    report.errors.push('console: ' + (msg.params.args || []).map((a) => a.value || a.description || '').join(' ').slice(0, 200));
  }
  if (msg.method === 'Target.attachedToTarget' && (msg.params.targetInfo || {}).type === 'iframe') { iframes.push(msg.params.sessionId); }
  if (msg.method === 'Target.detachedFromTarget') {
    const i = iframes.indexOf(msg.params.sessionId);
    if (i >= 0) { iframes.splice(i, 1); }
  }
};
function send(method, params = {}, sessionId) {
  seq += 1;
  const id = seq;
  return new Promise((resolve, reject) => {
    waiting.set(id, { resolve, reject });
    ws.send(JSON.stringify(sessionId ? { id, method, params, sessionId } : { id, method, params }));
    setTimeout(() => { if (waiting.has(id)) { waiting.delete(id); reject(new Error('timeout: ' + method)); } }, 20000);
  });
}
async function evaluate(expression, sessionId) {
  const r = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true }, sessionId);
  if (r.exceptionDetails) { throw new Error('eval failed: ' + (r.exceptionDetails.text || '') + ' ' + expression.slice(0, 80)); }
  return r.result.value;
}
async function shot(name) {
  const r = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false });
  fs.writeFileSync(path.join(OUT, name + '.png'), Buffer.from(r.data, 'base64'));
}
/* دوسة موس حقيقية. الإطار المقفول بيفتح في عملية تانية، فحدث الدوسة بيتبعت لجلسة الإطار نفسه. */
async function click(x, y, sessionId) {
  await send('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button: 'left', clickCount: 1 }, sessionId);
  await send('Input.dispatchMouseEvent', { type: 'mouseReleased', x, y, button: 'left', clickCount: 1 }, sessionId);
}
async function childSession() {
  for (let i = 0; i < 60; i += 1) {
    if (iframes.length) { return iframes[iframes.length - 1]; }
    await sleep(150);
  }
  throw new Error('the tool frame did not open');
}
const rect = (id, sessionId) => evaluate("(function(){var r=document.getElementById('" + id + "').getBoundingClientRect();return {x:r.x+r.width/2,y:r.y+r.height/2,w:r.width,h:r.height};})()", sessionId);
const box = (sel, sessionId) => evaluate("(function(){var r=document.querySelector('" + sel + "').getBoundingClientRect();return {x:r.x+r.width/2,y:r.y+r.height/2};})()", sessionId);

await send('Page.enable');
await send('Runtime.enable');
await send('Target.setAutoAttach', { autoAttach: true, waitForDebuggerOnStart: false, flatten: true });
await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 2, mobile: true });
await send('Page.navigate', { url: 'http://127.0.0.1:' + PORT + '/index.html' });
await sleep(1500);
/* تليفون جديد: مفيش أدوات ولا محادثة قديمة */
await evaluate('localStorage.clear()');
await send('Page.reload', { ignoreCache: true });
await sleep(2500);
report.steps.push({ step: 'fresh', tools: await evaluate('NovaForge.list().length'), decls: await evaluate('nvToolCount()') });

/* ١) المستخدم بيكتب الجملة ودوسة على الإرسال */
await evaluate("document.getElementById('input').focus()");
for (const ch of SENTENCE) { await send('Input.insertText', { text: ch }); }
await sleep(200);
report.steps.push({ step: 'typed', value: await evaluate("document.getElementById('input').value") });
await shot('01-typed');
await evaluate("window.__sends=0;var _os=window.send;window.send=function(){window.__sends++;return _os.apply(this,arguments);};");
const sendBtn = await rect('sendBtn');
await click(sendBtn.x, sendBtn.y);
await sleep(1500);

/* ٢) الأداة اتعملت: الرد في الشات + السجل + تعريف في جدول الأدوات */
const chat = await evaluate("Array.from(document.querySelectorAll('#chat > *')).map(function(e){return e.textContent;}).join('\\n')");
const tools = JSON.parse(await evaluate('JSON.stringify(NovaForge.list().map(function(r){return {id:r.id,name:r.slots.name,template:r.template,madeBy:r.madeBy,decl:NovaForge.declName(r)};}))'));
report.steps.push({ step: 'created', sends: await evaluate('window.__sends'), tools, replyInChat: /عدّاد القهوة/.test(chat), inToolTable: await evaluate('JSON.stringify(TOOLS[0].function_declarations.map(function(d){return d.name;}))').then((s) => JSON.parse(s).includes(tools[0].decl)) });
await shot('02-created');

/* ٣) شاشة «أدواتي» */
await evaluate('openForge()');
await sleep(700);
await shot('03-my-tools');
report.steps.push({ step: 'panel', rows: await evaluate("document.querySelectorAll('#fgList .row').length") });

/* ٤) الأداة مفتوحة والرقم اللي فيها */
const toolId = tools[0].id;
await evaluate('openTool(' + JSON.stringify(toolId) + ')');
await sleep(1500);
await shot('04-tool-open');
let fctx = await childSession();
const valueBefore = await evaluate("document.getElementById('v').textContent", fctx);
const plus = await rect('plus', fctx);
report.steps.push({ step: 'before-click', value: valueBefore });

/* ٥) دوسة حقيقية على «+» جوه الأداة */
await click(plus.x, plus.y, fctx);
await sleep(500);
await click(plus.x, plus.y, fctx);
await sleep(900);
const valueAfter = await evaluate("document.getElementById('v').textContent", fctx);
const stored = JSON.parse(await evaluate('JSON.stringify(NovaForge.stateOf(' + JSON.stringify(toolId) + '))'));
await shot('05-after-click');
report.steps.push({ step: 'after-click', value: valueAfter, stored });

/* ٦) reload حقيقي: الصفحة بتتبني من الأول، وlocalStorage بس هو اللي بيفضل */
await send('Page.reload', { ignoreCache: true });
await sleep(3000);
const afterReload = JSON.parse(await evaluate('JSON.stringify(NovaForge.list().map(function(r){return {id:r.id,name:r.slots.name,state:NovaForge.stateOf(r.id)};}))'));
report.steps.push({ step: 'after-reload', tools: afterReload, decls: await evaluate('nvToolCount()') });
await evaluate('openForge()');
await sleep(700);
await shot('06-after-reload-list');
await evaluate('openTool(' + JSON.stringify(toolId) + ')');
await sleep(1500);
fctx = await childSession();
const valueReload = await evaluate("document.getElementById('v').textContent", fctx);
await shot('07-after-reload-value');
/* دوسة كمان بعد الـreload: بتثبت إن الحالة المحفوظة حيّة وقابلة للكتابة، مش صورة قديمة. */
const plus2 = await rect('plus', fctx);
await click(plus2.x, plus2.y, fctx);
await sleep(800);
const valueReloadPlus = await evaluate("document.getElementById('v').textContent", fctx);
await shot('09-after-reload-click');
report.steps.push({ step: 'value-after-reload', value: valueReload, afterOneMoreClick: valueReloadPlus, stored: JSON.parse(await evaluate('JSON.stringify(NovaForge.stateOf(' + JSON.stringify(toolId) + '))')) });

/* ٧) المسح: الزرار بيسأل الأول، والرفض بيسيب الأداة زي ما هي */
const delBtn = await rect('toolDel');
await click(delBtn.x, delBtn.y);
await sleep(700);
const confirmShown = await evaluate("!!document.getElementById('cfm')");
await shot('08-delete-confirm');
const noBtn = await box('#cfm .no');
await click(noBtn.x, noBtn.y);
await sleep(500);
const stillThere = await evaluate('NovaForge.list().length');
report.steps.push({ step: 'delete-confirm', confirmShown, keptAfterCancel: stillThere });

report.ok = Number(valueBefore) === 0
  && Number(valueAfter) === 2
  && Number(valueReload) === 2
  && Number(valueReloadPlus) === 3
  && tools.length === 1
  && afterReload.length === 1
  && afterReload[0].state.value === 2
  && confirmShown === true
  && stillThere === 1;

console.log(JSON.stringify(report, null, 2));
ws.close();
kill();
process.exit(report.ok ? 0 : 1);
