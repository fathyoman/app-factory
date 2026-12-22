/* Importing Salma's database: the file the user downloaded himself, chosen from storage.
 *
 * Salma's rule: no download URL and no key in the code, no automatic download, nothing leaves the
 * device. So the page only asks the app to open the picker; the app streams the chosen file into its
 * own space and checks it is a SQLite database before replacing anything. This test drives the page's
 * own functions against a fake bridge: no bridge means a clear message, a refused import says why, a
 * good one says how big it was.
 *
 *   node ai-agent/nova-kb-import.test.mjs [page.html]
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const pagePath = process.argv[2] || join(here, 'index.html');
const page = readFileSync(pagePath, 'utf8');
console.log('الصفحة اللي بتتفحص: ' + pagePath);

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

function fn(name) {
  const at = page.indexOf('function ' + name + '(');
  if (at < 0) { return null; }
  let depth = 0;
  const i = page.indexOf('{', at);
  for (let k = i; k < page.length; k++) {
    if (page[k] === '{') { depth++; }
    else if (page[k] === '}') { depth--; if (depth === 0) { return page.slice(at, k + 1); } }
  }
  return null;
}

function world(bridge, status) {
  const note = { text: '' };
  const box = {
    console, String, Number, JSON,
    document: { getElementById: (id) => (id === 'kbNote' ? { set textContent(v) { note.text = v; }, get textContent() { return note.text; } } : null) },
    Android: bridge,
    NovaKnowledge: status ? { status: () => JSON.stringify(status) } : undefined,
  };
  box.window = box;
  vm.createContext(box);
  for (const name of ['nvKbNote', 'nvKbStatus', 'nvKbImport']) {
    const src = fn(name);
    if (src) { vm.runInContext(src, box); }
  }
  const cb = page.slice(page.indexOf('window.__onKnowledgeImport=function'), page.indexOf('window.__onKnowledgeImport=function') + 900);
  vm.runInContext(cb.slice(0, cb.indexOf('\n};') + 3), box);
  return { box, note };
}

/* 1) no bridge in this build: say so instead of doing nothing */
{
  const w = world(undefined, null);
  const r = vm.runInContext('nvKbImport()', w.box);
  check(r === false && /نسخة أحدث/.test(w.note.text), 'مفيش جسر استيراد → بتقول إنها محتاجة نسخة أحدث');
}

/* 2) the picker opens: the page asks the app and says it is waiting */
{
  const calls = [];
  const w = world({ importKnowledgeDb: () => { calls.push(1); return '{"ok":true}'; } }, null);
  const r = vm.runInContext('nvKbImport()', w.box);
  check(r === true && calls.length === 1, 'الزرار بينادي جسر الاستيراد مرة واحدة');
  check(/مستني تختار/.test(w.note.text), 'وبيقول إنه مستني اختيار الملف');
}

/* 3) the app refuses (not a database): the reason is shown, not swallowed */
{
  const w = world({}, null);
  vm.runInContext('__onKnowledgeImport(JSON.stringify({ok:false,why:"الملف ده مش قاعدة SQLite"}))', w.box);
  check(/مش قاعدة SQLite/.test(w.note.text), 'الرفض بيقول السبب بالحرف');
}

/* 4) a good import reports the size, then the live status takes over */
{
  const w = world({}, { ready: true, imported: true, bytesOnDisk: 2516582400 });
  const r = vm.runInContext('__onKnowledgeImport(JSON.stringify({ok:true,bytes:2516582400}))', w.box);
  check(r === true, 'الاستيراد الناجح بيرجّع true');
  check(/2400\.0 ميجا|2\d{3}\.\d ميجا/.test(w.note.text), 'وبيقول الحجم بعد ما يقرا الحالة (' + w.note.text + ')');
  check(/مستوردة/.test(w.note.text), 'وبيقول إنها مستوردة من ملف المستخدم');
}

/* 5) nothing in this path touches the network */
const importFn = fn('nvKbImport') || '';
const cbFn = page.slice(page.indexOf('window.__onKnowledgeImport=function'), page.indexOf('window.__onKnowledgeImport=function') + 900);
check(!/fetch\(|XMLHttpRequest|https?:\/\//.test(importFn + cbFn), 'مسار الاستيراد مفيهوش أي طلب شبكة');
check(/اختار ملف قاعدة الكتب/.test(page), 'والزرار موجود في الإعدادات بالاسم ده');

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
