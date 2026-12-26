/* The box after a send: empty when it went, holding the words when it did not.
 *
 * Fathy, from the phone: «الرسالة دي هي انبعتت وردت عليها بس لسه الكتابة موجودة في قلب الشريط».
 * What he actually hit: he pressed send while a turn was still running, send() returned on `busy`
 * without a word, the previous reply landed, and the text he typed was still sitting there. So the
 * rule is: a send that is taken empties the box; a send that is refused keeps the words and says why;
 * a reply that never arrives puts the words back.
 *
 *   node ai-agent/nova-composer.test.mjs [page.html]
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

/* ---- the helper, run for real ------------------------------------------------------------- */
const keep = fn('nvComposerKeep');
check(keep !== null, 'nvComposerKeep موجودة');
if (keep) {
  const steps = [];
  const box = { value: '' };
  const ctx = {
    console, String,
    addStep: (t) => steps.push(String(t)),
    document: { getElementById: (id) => (id === 'input' ? box : null) },
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  vm.runInContext(keep, ctx);
  vm.runInContext('nvComposerKeep("كلامي","سبب")', ctx);
  check(box.value === 'كلامي', 'الإرسال اللي ما اتمشّاش → النص بيرجع في الخانة');
  check(steps.length === 1 && /سبب/.test(steps[0]), 'والسبب بيتقال في الشات');
  box.value = 'حاجة تانية';
  vm.runInContext('nvComposerKeep("كلامي","سبب")', ctx);
  check(box.value === 'حاجة تانية', 'ومابيدوسش على كلام المستخدم لو الخانة فيها نص جديد');
}

/* ---- and it is wired where the box goes wrong ---------------------------------------------- */
const send = fn('send');
check(send !== null, 'send موجودة');
const busyAt = send.indexOf('if(busy||!ready){');
check(busyAt > 0, 'فيها بوابة busy');
/* ٢٦ ديسمبر: البوابة بقى فيها تخزين المؤجل قبل الإرجاع، فالهامش اتوسّع. */
check(send.slice(busyAt, busyAt + 900).indexOf('nvComposerKeep') > 0, 'والبوابة بتقول وترجّع النص بدل ما تبلع الدوسة');
check(/الرد ما وصلش/.test(send) && /nvComposerKeep\(userSaid/.test(send), 'والرد اللي ما وصلش بيرجّع النص كمان');
const clearAt = send.indexOf("inp.value=''");
check(clearAt > 0, 'وفيها تفريغ للخانة');

/* ---- the draft feature must not put the sent words back on the next open ------------------- */
check(/nvDraftClear/.test(page), 'المسودة بتتمسح بعد الإرسال (مش بترجع تاني)');

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
