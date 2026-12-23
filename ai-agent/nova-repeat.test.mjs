/* A new question must not be answered with the previous answer, word for word.
 *
 * Fathy asked «انت عندك قعدت بيانات» (a typo for قاعدة) and got the same sentence he had just been
 * given for a different question — from the cloud model, with its tag on it. A repeat is a failure,
 * not an answer: the app should say it did not understand and ask for the question again.
 *
 *   node ai-agent/nova-repeat.test.mjs [page.html]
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

const repeats = fn('nvReplyRepeats');
check(repeats !== null, 'nvReplyRepeats موجودة');
/* الكشف بقى بالمعنى في nvReplyEchoes؛ nvReplyRepeats بقت غلاف بيرجّع boolean. */
const echoes = fn('nvReplyEchoes');
const echoScore = fn('nvEchoScore');
const echoWords = fn('nvEchoWords');

function ask(hist, text) {
  const box = { console, String, HIST: hist };
  box.window = box;
  vm.createContext(box);
  vm.runInContext('var NV_STOP={};', box);
  for (const src of [echoWords, echoScore, echoes, repeats]) { if (src) { vm.runInContext(src, box); } }
  return vm.runInContext('nvReplyRepeats(' + JSON.stringify(text) + ')', box);
}

const LONG = 'لا، ماقدرش أعدل في كود التطبيق بنفسي، ده بيتم من عندك.';
const hist = [
  { role: 'user', text: 'تمام تعرف تعدل في كودك دلوقتي' },
  { role: 'model', text: LONG },
  { role: 'user', text: 'انت عندك قعدت بيانات' },
];
check(ask(hist, LONG) === true, 'نفس الرد السابق بالحرف → بيتحسب تكرار');
check(ask(hist, LONG + ' ') === true, 'حتى لو فيه مسافة زيادة');
check(ask(hist, 'أيون، عندي قاعدة بيانات محلية (SQLite) على التطبيق.') === false, 'رد مختلف → مش تكرار');
check(ask(hist, 'تمام') === false, 'رد قصير (أقل من ٤٠ حرف) مش بيتحسب — «تمام» رد طبيعي');
check(ask([{ role: 'user', text: 'س' }], LONG) === false, 'مفيش رد سابق → مش تكرار');

/* and the page uses it where the reply is shown, replacing it with a question instead */
const send = fn('send');
check(send !== null && /nvReplyEchoes\(reply\)/.test(send), 'send بتفحص التكرار وإعادة الصياغة قبل ما تعرض الرد');
check(/مش هعيد كلامك/.test(send), 'ولما يتكرر بتقول رد حتمي بدل ما تعرضه');
check(/nvLog\('warn','echo rejected: '/.test(send), 'وبتتسجل في السجل عشان تتقري بالسبب');

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
