/* What was actually sent, without the words.
 *
 * Fathy got the previous answer back, word for word, for a new question. To find out why without his
 * phone — and without putting his messages in a log — every request records its shape: provider,
 * model, how many messages, how many characters, and a short hash of the last question and of the
 * previous answer. A repeated answer can then be read from the log: was the new question in the
 * request at all, and was the previous answer the last thing before it?
 *
 *   node ai-agent/nova-prompt-trace.test.mjs [page.html]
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

const hashFn = fn('nvHash');
const traceFn = fn('nvPromptTrace');
check(hashFn !== null && traceFn !== null, 'nvHash وnvPromptTrace موجودين');

const logged = [];
const box = { console, String, JSON, Math, nvLog: (k, v) => logged.push({ k, v }) };
box.window = box;
vm.createContext(box);
vm.runInContext(hashFn + '\n' + traceFn, box);

const SECRET = 'انت عندك قاعدة بيانات؟';
const PREV = 'لا، ماقدرش أعدل في كود التطبيق بنفسي، ده بيتم من عندك.';
vm.runInContext('nvPromptTrace(' + JSON.stringify([
  { role: 'user', text: 'تمام تعرف تعدل في كودك دلوقتي' },
  { role: 'model', text: PREV },
  { role: 'user', text: SECRET },
]) + ',"gemini","gemini-3.5-flash-lite")', box);

check(logged.length === 1 && logged[0].k === 'prompt', 'الطلب بيتسجل في السجل تحت prompt');
const rec = JSON.parse(logged[0].v);
check(rec.n === 3 && rec.chars > 0, 'فيه عدد الرسايل ومجموع الحروف');
check(rec.lastRole === 'user' && rec.lastLen === SECRET.length, 'وآخر رسالة كانت سؤال المستخدم بطوله');
check(rec.lastHash && rec.prevReplyHash && rec.lastHash !== rec.prevReplyHash, 'وبصمة السؤال وبصمة الرد اللي قبله، ومختلفين');
check(JSON.stringify(rec).indexOf('قاعدة بيانات') < 0 && JSON.stringify(rec).indexOf('ماقدرش') < 0,
  'والنص نفسه مش في السجل — بصمات وأرقام بس (قاعدة الخصوصية)');

/* the same question twice gives the same hash, so a repeat is visible in the log */
vm.runInContext('nvPromptTrace(' + JSON.stringify([{ role: 'user', text: SECRET }]) + ',"gemini","m")', box);
const again = JSON.parse(logged[1].v);
check(again.lastHash === rec.lastHash, 'نفس السؤال → نفس البصمة (فالتكرار يبان من السجل)');

const provider = fn('nvAskProvider') || page.slice(page.indexOf('async function nvAskProvider'), page.indexOf('async function nvAskProvider') + 4000);
check(/nvPromptTrace\(msgs,pv/.test(provider), 'وكل طلب مزوّد بيسجّل الأثر قبل ما يتبعت');

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
