/* The buttons that do nothing. Fathy's diag on 1312 flagged `rumbleSet` and `arzSpeedTap`:
 * the markup calls them from `onclick`, but both live inside the page's big `(function(){...})()`
 * and were never published on `window`. An inline handler runs in global scope, so the tap threw
 * `ReferenceError: rumbleSet is not defined` — a dead button, not a test artifact.
 *
 * Same class of bug as nnSpeak (1284) and nvArzActive (1310). This test walks every inline handler
 * in the page and fails on any name that is not reachable from the global scope, so the next one is
 * caught here instead of on Fathy's phone.
 *
 *   node ai-agent/nova-inline-handlers.test.mjs
 */
import { readFileSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

/* ---- what the page makes global ---------------------------------------------------------- */
const blocks = [...page.matchAll(/<script(?![^>]*\bsrc=)[^>]*>([\s\S]*?)<\/script>/gi)].map((m) => m[1]);
check(blocks.length > 10, 'لقينا بلوكات السكربت الجوّه (' + blocks.length + ')');

const globals = new Set();
for (const body of blocks) {
  const wrapped = /^\s*\(function\s*\(/.test(body);
  if (wrapped) { continue; }               /* inside an IIFE: only what it publishes is global */
  for (const m of body.matchAll(/(?:^|\n)\s*(?:async\s+)?function\s+([A-Za-z_$][\w$]*)\s*\(/g)) {
    globals.add(m[1]);
  }
  for (const m of body.matchAll(/(?:^|\n)\s*(?:var|let|const)\s+([A-Za-z_$][\w$]*)\s*=/g)) {
    globals.add(m[1]);
  }
}
const published = new Set();
for (const m of page.matchAll(/window\.([A-Za-z_$][\w$]*)\s*=/g)) { published.add(m[1]); }
for (const m of page.matchAll(/window\[\s*'([A-Za-z_$][\w$]*)'\s*\]\s*=/g)) { published.add(m[1]); }

/* ---- every inline handler in the markup -------------------------------------------------- */
const BUILTIN = new Set(['alert', 'confirm', 'prompt', 'setTimeout', 'clearTimeout', 'setInterval',
  'clearInterval', 'parseInt', 'parseFloat', 'String', 'Number', 'Boolean', 'JSON', 'Math', 'Date',
  'Array', 'Object', 'encodeURIComponent', 'decodeURIComponent', 'isNaN', 'if', 'for', 'while',
  'switch', 'catch', 'return', 'typeof', 'function', 'new', 'void', 'await', 'yield']);

const handlers = [...page.matchAll(/\son[a-z]+\s*=\s*"([^"]*)"/gi)].map((m) => m[1]);
check(handlers.length > 50, 'لقينا الهاندلرز الـinline في الماركب (' + handlers.length + ')');

const missing = [];
for (const h of handlers) {
  /* A call to `obj.method(` is the object's business; only bare names need a global. */
  for (const m of h.matchAll(/(?<![.\w$])([A-Za-z_$][\w$]*)\s*\(/g)) {
    const name = m[1];
    if (BUILTIN.has(name)) { continue; }
    if (globals.has(name) || published.has(name)) { continue; }
    missing.push(name + ' :: ' + h.slice(0, 70));
  }
}
const uniq = [...new Set(missing)];
check(uniq.length === 0, uniq.length ? 'كل دالة في الماركب بتتشاف من النطاق العام — المشاكل: ' + uniq.slice(0, 10).join(' | ')
  : 'كل دالة بينادي عليها الماركب موجودة في النطاق العام');

/* ---- the three names from Fathy's report, pinned ----------------------------------------- */
for (const n of ['rumbleSet', 'rumbleOn', 'arzSpeedTap']) {
  check(published.has(n), 'الدالة ' + n + ' منشورة على window (الماركب بينادي عليها بالاسم)');
  check(new RegExp('(?:^|\\n)function ' + n + '\\s*\\(').test(page), 'الدالة ' + n + ' معرّفة فعلًا في الصفحة');
}

/* ---- the diag's voice test must measure, not guess --------------------------------------- */
const voiceAt = page.indexOf("await run('صوت مقاس'");
const voice = voiceAt < 0 ? '' : page.slice(voiceAt, voiceAt + 4200);
check(voiceAt > 0, 'فحص «صوت مقاس» موجود');
check(/NativeTts\.status\(\)/.test(voice), 'فحص الصوت بيقرا حالة المحرك نفسه (NativeTts.status)');
check(/voiceBudget\(/.test(voice), 'سقف فحص الصوت من طول النص (voiceBudget) مش رقم ثابت');
check(/بطء مش قطع/.test(voice) && /ده قطع/.test(voice), 'الرسالة بتفرّق بين «بطء مش قطع» و«قطع»');
check(/initMs/.test(voice) && /synthMs/.test(voice), 'الرسالة بتطبع أرقام المحرك (initMs/synthMs)');

console.log('');
console.log(failures === 0 ? 'ALL OK' : failures + ' FAILURES');
process.exit(failures === 0 ? 0 : 1);
