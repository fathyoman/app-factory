/*
 * نطاق الصوت في المتصفح: الصفحة الحقيقية، والفحص على الدوال اللي بلوك مقفول بيعرّفها.
 *
 * السبب: فتحي شاف على 1284 السطر «صوت الجهاز فشل: nnSpeak is not defined». الدالة معرّفة في
 * index.html جوه (function(){...})()، والنداء برّه، فالصوت النيتف بيرمي ReferenceError ويروح
 * للسحابة. الملف ده بيقيسها على صفحة محمّلة فعلًا في Chrome، لأن ده المكان اللي ظهر فيه العطل:
 * الدالة موجودة على window، والنداء بينتج نص للصوت النيتف مش استثناء.
 *
 * من غير CDP ومن غير WebSocket: الصفحة بتتنسخ لمجلد مؤقت، بيتحط فيها مسبار بيكتب النتيجة في
 * document.title، وبنقرا الـDOM المطبوعة. كده الملف بيشتغل على Node 20 زي 22.
 *
 * التشغيل: node ai-agent/voice-scope.test.mjs
 * محتاج Chrome (CHROME=/path). من غير Chrome بيخرج 2 «skipped»، مش 0.
 */
import { spawnSync } from 'node:child_process';
import { cpSync, existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));

function findChrome() {
  const candidates = [process.env.CHROME, '/usr/bin/google-chrome', '/usr/bin/google-chrome-stable', '/usr/bin/chromium', '/usr/bin/chromium-browser'];
  for (const c of candidates) if (c && existsSync(c)) return c;
  return null;
}

const WANT = ['nnSpeak', 'nnSt', 'micWhy', 'glGetMic', 'glEnabled', 'endLiveUI', 'glClose', 'boot', 'loadModel'];

const PROBE = `<script>
(function(){
  var out={types:{}};
  ${JSON.stringify(WANT)}.forEach(function(n){out.types[n]=typeof window[n];});
  window.__spoke=null;
  /* الهاتف المزيف: الصفحة بتنادي NativeTts بعد ما تجهّز النص، وده كل اللي محتاجينه هنا. */
  window.NativeTts={status:function(){return JSON.stringify({have:true,ready:true,loading:false,downloading:false,err:'',dlDone:0,dlTotal:0});},
                    init:function(){return true;},speak:function(t,p){window.__spoke=[t,p];},stop:function(){}};
  try{window.nnSpeak('أهلا يا فتحي');}catch(e){out.err=String((e&&e.message)||e);}
  setTimeout(function(){
    out.spoke=window.__spoke;
    try{out.st=window.nnSt();}catch(e){out.stErr=String((e&&e.message)||e);}
    document.title='PROBE:'+JSON.stringify(out);
  },800);
})();
</script>
`;

const bin = findChrome();
if (!bin) { console.log('skipped: no Chrome binary found (set CHROME=/path/to/chrome). Nothing was measured.'); process.exit(2); }

const dir = mkdtempSync(join(tmpdir(), 'nova-voice-'));
let measured = null;
try {
  cpSync(here, dir, { recursive: true, filter: (f) => !f.endsWith('.test.mjs') });
  const page = join(dir, 'index.html');
  const html = readFileSync(page, 'utf8');
  writeFileSync(page, html.replace(/<\/body>/i, PROBE + '</body>'), 'utf8');

  const run = spawnSync(bin, ['--headless=new', '--disable-gpu', '--no-sandbox', '--hide-scrollbars',
    '--allow-file-access-from-files', '--virtual-time-budget=8000', '--dump-dom', 'file://' + page],
    { encoding: 'utf8', timeout: 90000, maxBuffer: 64 * 1024 * 1024 });
  const dom = (run.stdout || '') + (run.stderr || '');
  const m = /<title>PROBE:(.*?)<\/title>/s.exec(dom);
  if (m) {
    try { measured = JSON.parse(m[1].replace(/&quot;/g, '"').replace(/&amp;/g, '&')); } catch (e) { console.log('harness could not parse the probe: ' + e.message); }
  } else {
    console.log('harness could not run: the page never wrote a probe result');
  }
} finally {
  try { rmSync(dir, { recursive: true, force: true }); } catch (e) {}
}

if (!measured) process.exit(2);

let bad = 0;
const check = (ok, msg) => { console.log((ok ? 'PASS ' : 'FAIL ') + msg); if (!ok) bad++; };

const wrong = WANT.filter((n) => measured.types[n] !== 'function');
check(wrong.length === 0, 'كل الدوال اللي بلوك مقفول بيعرّفها وبرّه بيناديها موجودة على window' + (wrong.length ? ' — ناقصة: ' + wrong.join(', ') : ''));
check(!measured.err, 'نداء nnSpeak مبيرميش استثناء' + (measured.err ? ' — ' + measured.err : ''));
check(Array.isArray(measured.spoke) && measured.spoke[0] === 'أهلا يا فتحي',
  'الصوت النيتف استلم النص: ' + JSON.stringify(measured.spoke));
check(measured.st && measured.st.ready === true, 'nnSt بيرجّع حالة مفهومة: ' + JSON.stringify(measured.st || measured.stErr));

console.log(bad ? ('FAILURES: ' + bad) : 'ALL PASS');
process.exit(bad ? 1 : 0);
