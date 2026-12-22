/* A name the page calls by name has to exist where it is called from.
 *
 * The page is not one script: it is a series of <script> blocks, and the big voice block is wrapped
 * in (function(){ ... })(). A function declared in there is invisible to the blocks around it, and
 * calling it throws "X is not defined" on the phone while every test that slices the function out
 * and evals it on its own still passes. That is exactly what happened to nvArzActive on 1310
 * (Fathy's screenshot: "الصوت المصري (tiny-voca) فشل: nvArzActive is not defined"), and it had
 * happened before to nnSpeak (1284). The fix in both cases is the same: publish the name on window.
 *
 *   node ai-agent/nova-scope.test.mjs
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
/* The page under test is the repo's own page by default. A published bundle is one file on its own,
   so it is passed in as the first argument, with the folder that holds the script files the page
   loads as the second:  node ai-agent/nova-scope.test.mjs /tmp/out/nova-web.html /tmp/app-factory/ai-agent */
const pagePath = process.argv[2] || join(here, 'index.html');
const jsDir = process.argv[3] || here;
const page = readFileSync(pagePath, 'utf8');
console.log('الصفحة اللي بتتفحص: ' + pagePath + ' (' + page.length + ' حرف)');
const lines = page.split('\n');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };

/* ---- the inline blocks, in page order ------------------------------------------------------ */
const blocks = [];
let start = null;
lines.forEach((l, i) => {
  if (/<script>/.test(l) && start === null) { start = i; }
  else if (l.includes('</script>') && start !== null) { blocks.push({ from: start, to: i }); start = null; }
});
ok('السكربتات الجوّه الصفحة: ' + blocks.length);

const text = (b) => lines.slice(b.from + 1, b.to).join('\n');
const wrapped = blocks.filter((b) => /^\s*\(function\s*\(/.test(text(b)));
ok('منها ' + wrapped.length + ' بلوك ملفوف في (function(){…})() — اللي جواه مش بيتشاف من برّه');

/* Every function declared inside a wrapped block, and every bare call made outside all of them. */
const inIife = new Set();
for (const b of wrapped) {
  for (const m of text(b).matchAll(/^\s*function\s+([A-Za-z_$][\w$]*)\s*\(/gm)) { inIife.add(m[1]); }
}
/* comments out: a name mentioned in a comment is not a call */
const outer = blocks.filter((b) => !wrapped.includes(b)).map(text).join('\n')
  .replace(/\/\*[\s\S]*?\*\//g, '').replace(/\/\/[^\n]*/g, '');
const called = new Set();
for (const m of outer.matchAll(/(?<![\w$.])([A-Za-z_$][\w$]*)\s*\(/g)) { called.add(m[1]); }

/* Names the rest of the page can already see: declared at the top level of an unwrapped block, or in
   one of the script files the page loads before it. Those are fine without a publish line. */
const elsewhere = new Set();
for (const m of outer.matchAll(/^\s*function\s+([A-Za-z_$][\w$]*)\s*\(/gm)) { elsewhere.add(m[1]); }
for (const src of page.matchAll(/<script src="([^"]+)\.js"><\/script>/g)) {
  let js = '';
  try { js = readFileSync(join(jsDir, src[1] + '.js'), 'utf8'); } catch (e) { continue; }
  for (const m of js.matchAll(/^\s*function\s+([A-Za-z_$][\w$]*)\s*\(/gm)) { elsewhere.add(m[1]); }
  for (const m of js.matchAll(/^\s*(?:var|let|const)\s+([A-Za-z_$][\w$]*)\s*=/gm)) { elsewhere.add(m[1]); }
}

const published = new Set();
for (const m of page.matchAll(/window\.([A-Za-z_$][\w$]*)\s*=\s*([A-Za-z_$][\w$]*)/g)) {
  if (m[1] === m[2]) { published.add(m[1]); }
}

const missing = [...inIife].filter((n) => called.has(n) && !published.has(n) && !elsewhere.has(n)).sort();
if (missing.length) {
  bad('دوال بتتنادي من برّه الحاجز ومش متشورة على window (هتضرب «is not defined» على الموبايل): ' + missing.join(', '));
} else {
  ok('كل دالة بتتنادي من برّه الحاجز متشورة على window');
}

/* ---- and the name from the phone screenshot, by name --------------------------------------- */
/* The eleven names that were invisible on 1310, by name, so the check says which one is missing. */
const ELEVEN = ['nvArzActive', 'nvVoiceStart', 'vsEngine', 'glEnabled', 'glClose', 'endLiveUI',
  'vlList', 'voicePlayed', 'arzSpeedPaint', 'micWhy', 'restore'];
const notThere = ELEVEN.filter((n) => !new RegExp('window\\.' + n + '\\s*=\\s*' + n).test(page));
if (notThere.length) { bad('منشورة على window: ناقص ' + notThere.join(', ')); }
else { ok('الـ11 اسم منشورين على window: ' + ELEVEN.join(', ')); }

for (const name of ['nvArzActive', 'nnSpeak']) {
  const declared = new RegExp('function\\s+' + name + '\\s*\\(').test(page);
  const pub = new RegExp('window\\.' + name + '\\s*=\\s*' + name).test(page);
  ok(name + ': معرّفة=' + declared + ' متشورة=' + pub);
  if (!declared || !pub) { bad(name + ' مش هتوصل لمكان النداء'); }
}

/* ---- runtime proof of the publish line, on what the page really says ----------------------- */
const body = page.slice(page.indexOf('function nvArzActive('));
const fnText = body.slice(0, body.indexOf('\n}\n') + 3);
const box = { window: {}, localStorage: { getItem: () => 'ar' } };
vm.createContext(box);
vm.runInContext('var vpk=function(){return "ar";};var arzSt=function(){return {ready:true};};\n'
  + fnText + '\nwindow.nvArzActive=nvArzActive;', box);
const at = vm.runInContext('typeof window.nvArzActive', box);
ok('بعد النشر: window.nvArzActive = ' + at);
if (at !== 'function') { bad('النشر مش بيوصل الدالة لبرّه'); }
const answer = vm.runInContext('window.NativeArz={}; window.nvArzActive()', box);
ok('والنداء من برّه بيرجّع: ' + answer);
if (answer !== true) { bad('النداء من برّه مش بيرجّع صح'); }

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
