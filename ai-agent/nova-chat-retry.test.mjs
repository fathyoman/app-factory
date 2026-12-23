/* What a reply does when the provider says no, or says nothing for too long.
 *
 * Fathy's self-check said it in his own words: "Quota Exceeded" and "Signal Aborted" appeared, and one
 * reply took 108 seconds. A 429 is not a bug in the app, and a 108-second silence is worse than a fast
 * honest error. So:
 *   - 429 waits and tries again, twice, then says the limit is gone in plain words (not "الرد وقف");
 *   - the stream itself has a ceiling: past it the read is closed, what arrived is kept, and «كمّل»
 *     continues from there instead of the whole reply being thrown away.
 *
 *   node ai-agent/nova-chat-retry.test.mjs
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

/* 1) the backoff itself, run for real */
const waitFn = fn('nv429Wait');
check(waitFn !== null, 'nv429Wait موجودة');
if (waitFn) {
  const box = { Number };
  vm.createContext(box);
  const waitsSrc = page.match(/var NV_429_WAITS=\[[^\]]*\];/);
  if (waitsSrc) { vm.runInContext(waitsSrc[0], box); }
  vm.runInContext(waitFn, box);
  const w = (t) => vm.runInContext('nv429Wait(' + t + ')', box);
  check(w(0) === 2000, 'أول 429 → انتظار ٢ ثانية');
  check(w(1) === 6000, 'تاني 429 → انتظار ٦ ثواني (متزايد مش ثابت)');
  check(w(2) > w(1) && w(3) === 0 && w(9) === 0, 'وبعد ٣ محاولات → مفيش انتظار زيادة (مش حلقة لا نهائية)');
}

/* 2) the retry is wired into the request, and the final word is the limit, not "الرد وقف" */
const chat = fn('chatGeminiInner');
check(chat !== null, 'chatGeminiInner موجودة');
check(/nv429Wait\(tries429\)/.test(chat || ''), 'الطلب بيعمل retry بـnv429Wait');
check(/setTimeout\(res,w429\)/.test(chat || ''), 'وبينتظر فعلاً قبل المحاولة التانية');
check(/tries429=0/.test(chat || ''), 'والعدّاد بيبدأ من صفر لكل طلب');
check(/limit429/.test(chat || ''), 'ولما الحد يخلص بيقول limit429 بدل رسالة قطع');

/* 3) the plain-language version of it names the key, not the network */
const he = fn('humanErr');
check(/limit429/.test(he || ''), 'humanErr عنده حالة limit429');
const heAt = (he || '').indexOf('limit429');
const genAt = (he || '').indexOf('/429|quota|rate/');
check(heAt > 0 && genAt > heAt, 'وحاططها قبل الحالة العامة عشان ماتتغطاش');
check(/غيّر المفتاح/.test((he || '').slice(heAt, heAt + 220)), 'والرسالة بتقول غيّر المفتاح');

/* 4) the stream ceiling: armed, cleared, and it keeps what arrived */
const sse = fn('readSSE2');
check(sse !== null, 'readSSE2 موجودة');
check(/NV_STREAM_CAP_MS/.test(sse || ''), 'في سقف معلن على القراءة');
check(/__nvHardCut=1/.test(sse || '') && /rd\.cancel\(\)/.test(sse || ''), 'ولما يوصل السقف بيقفل القراءة بنفسه');
check((sse || '').match(/clearTimeout\(__hardT\)/g)?.length >= 2, 'والمؤقّت بيتشال في الحالتين (نجاح وقطع)');
const capLine = (page.match(/var NV_STREAM_CAP_MS=(\d+);/) || [])[1];
check(Number(capLine) > 30000 && Number(capLine) <= 120000, 'والسقف رقم معقول: ' + capLine + ' مللي');
check(/__nvHardCut\?/.test(page), 'ولما يقطع بسبب السقف، الكلام بيقول «بطّأ» مش «الاتصال قفل»');
check(/«كمّل»/.test(page) && /__nvLastCut=/.test(page), 'واللي وصل بيتحفظ في __nvLastCut عشان «كمّل»');

/* 5) the voice failure keeps its reason in the log, so the counter can be read by cause */
check(/(⚠️|\\u26a0\\ufe0f) الصوت المصري \(tiny-voca\) ما اشتغلش: '\+why/.test(page), 'فشل الصوت بيتسجل بسببه في السجل');

/* 6) the page asks for persistent storage: the small update lives in IndexedDB, and a browser that
      may clear it is a browser that can undo a fix */
check(/navigator\.storage\.persist/.test(page), 'الصفحة بتطلب تخزين دائم عشان صفحة التحديث الصغير ماتتمسحش');

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
