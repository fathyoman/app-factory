/* أول تشغيل من غير مفتاح: ممنوع أي كلام يروح لمزود عام من غير ما فتحي يعرف ويوافق.
 * التشغيل:  node ai-agent/first-run.test.mjs
 *
 * اللي بيتأكد منه فعليًا: ترتيب المزودين نفسه (buildOrder) بيتنفذ هنا على localStorage وهمي، وسلوكه
 * في تلات حالات: مفيش مفاتيح ومفيش موافقة، مفيش مفاتيح ومع موافقة، وفيه مفتاح. وكمان إن مسار الإرسال
 * بيسأل قبل ما يبعت. اللي مابيتأكدش منه: شاشة confirmCard نفسها على الموبايل.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');

let failed = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failed++; console.log('FAIL: ' + m); };
const eq = (a, b, m) => (JSON.stringify(a) === JSON.stringify(b) ? ok(m) : bad(m + ' (expected ' + JSON.stringify(b) + ', got ' + JSON.stringify(a) + ')'));

/* the provider block, on its own: from PROVIDER_ORDER to the line before oaiSchema */
const A = 'var PROVIDER_ORDER=';
const B = 'function oaiSchema(';
const i = PAGE.indexOf(A), j = PAGE.indexOf(B);
if (i < 0 || j < 0) { bad('the provider block is not in the page'); process.exit(1); }

const store = new Map();
globalThis.localStorage = {
  getItem: (k) => (store.has(k) ? store.get(k) : null),
  setItem: (k, v) => store.set(k, String(v)),
  removeItem: (k) => store.delete(k),
};
globalThis.window = globalThis;
globalThis.OFF = { on: false };
(0, eval)(PAGE.slice(i, j));

/* 1) no keys, no consent: the public provider is not in the order at all */
store.clear();
eq(globalThis.buildOrder(), [], 'with no key and no consent there is nothing to send to');

/* 2) no keys, consent given: the public provider is used, and it is the only one */
store.set('novaPublicConsent', '1');
eq(globalThis.buildOrder(), ['pollinations'], 'with consent the free provider is used');

/* 3) a key: the chosen provider comes first and the public one is not slipped in behind it */
store.clear();
store.set('geminiKey', 'AIzaAAAAAAAAAAAAAA');
store.set('aiProvider', 'gemini');
eq(globalThis.buildOrder(), ['gemini'], 'with a key the chosen provider is the only one used');

/* 4) the send path asks before it sends anything */
const onboardAt = PAGE.indexOf('async function nvKeyOnboard()');
if (onboardAt > 0) ok('the first-run question exists'); else bad('there is no first-run question');
const send = PAGE.indexOf('var order=selfId?[]:buildOrder();');
const after = PAGE.slice(send, send + 700);
if (after.indexOf('await nvKeyOnboard()') > 0) ok('the send path asks before it uses anything'); else bad('the send path still sends without asking');
if (after.indexOf('if(!goOn){return;}') > 0) ok('refusing the question sends nothing'); else bad('refusing the question still sends');
if (PAGE.indexOf("localStorage.setItem('novaPublicConsent','1')") > 0) ok('the answer is remembered'); else bad('the answer is not remembered');

/* 5) the question names the provider and what it means, not "a provider" */
const q = PAGE.slice(onboardAt, onboardAt + 900);
if (/Pollinations/.test(q)) ok('the question names the free provider'); else bad('the question does not name the provider');
if (/كلامك بيتبعت/.test(q)) ok('the question says the text leaves the phone'); else bad('the question does not say what happens to the text');
if (/45/.test(q)) ok('the question says how slow it is'); else bad('the question does not say how slow it is');

process.exit(failed ? 1 : 0);
