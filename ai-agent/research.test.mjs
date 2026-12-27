/* تست العامل اللي بيجيب المعلومة (research).
 * التشغيل:  node ai-agent/research.test.mjs
 *
 * اللي بيتأكد منه فعليًا: شكل الناتج اللي الموديل بيقراه — المصدر مذكور، الصفحة المقروءة مذكورة،
 * سقف الحجم محترم، والفشل بيتقال صريح بدل ما يرجع فاضي يبدو كإجابة.
 * اللي مابيتأكدش منه: إن المحركات نفسها شغالة من موبايل فتحي — ده محتاج جهاز ونت.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');
/* ٢٧ ديسمبر: الغلاف ({ok,code,text}) لازم يكون محمّل قبل أي eval لslices من الصفحة. */
const __ENV = (() => {
  const src = PAGE;
  const ci = src.indexOf('var NV_TOOL_CODES=');
  const ni = src.indexOf('function nvToolNorm(');
  let d = 0, end = -1;
  for (let k = src.indexOf('{', ni); k < src.length; k++) {
    if (src[k] === '{') d++;
    else if (src[k] === '}') { d--; if (d === 0) { end = k + 1; break; } }
  }
  return src.slice(ci, end);
})();
(0, eval)(__ENV);
globalThis.nvToolRes = nvToolRes; globalThis.nvToolOk = nvToolOk; globalThis.nvToolFail = nvToolFail;
globalThis.nvToolDegraded = nvToolDegraded; globalThis.nvToolNeutral = nvToolNeutral; globalThis.nvToolNorm = nvToolNorm;


let failed = 0;
const ok = m => console.log('PASS: ' + m);
const bad = m => { failed++; console.log('FAIL: ' + m); };

const A = 'var NV_RESEARCH_CAP=';
const B = '/* ===== نهاية العامل ===== */';
const i = PAGE.indexOf(A), j = PAGE.indexOf(B);
if (i < 0 || j < 0) { bad('the research worker is not in the page'); process.exit(1); }
const BLOCK = PAGE.slice(i, j);

/* every dependency the worker reads is a page global, so the test owns them all */
globalThis.DOMParser = class { constructor() { throw new Error('no DOM in the test'); } };
let lastNative = [];
const load = (searchWeb, openUrl, nativeFetch) => {
  const g = globalThis;
  g.searchWeb = searchWeb; g.openUrl = openUrl; g.nativeFetch = nativeFetch;
  (0, eval)(BLOCK + '\n;globalThis.__research = nvResearch;');
  return g.__research;
};

/* ---------- 1) the happy path: engine named, sources named, page text in ---------- */
{
  const rows = [
    { title: 'سعر الذهب اليوم في مصر', url: 'https://www.gold-price-today.com/egypt/', snippet: 'عيار 21 بسعر 5,920 جنيه' },
    { title: 'Gold price live', url: 'https://gold-price-live.com/', snippet: 'live gold prices' },
  ];
  const fn = load(
    async () => ({ query: 'q', results: rows }),
    async (u) => ({ url: u, title: 'سعر الذهب', text: 'نص الصفحة المقروءة '.repeat(60) }),
    async () => ({ ok: false, body: '' })
  );
  const out = await fn('سعر الذهب النهارده');
  if (out[0] !== '[' || out.indexOf('محتوى خارجي') < 0) { bad('the external-content marker is not first'); } else { ok('the result is marked as external content'); }
  if (out.indexOf('المحرك: duckduckgo-lite') < 0) { bad('the engine that answered is not named: ' + out.slice(0, 120)); } else { ok('the answering engine is named'); }
  if (out.indexOf('https://www.gold-price-today.com/egypt/') < 0) { bad('the source URL is not in the result'); } else { ok('the source URL is in the result'); }
  if (out.indexOf('صفحة مقروءة:') < 0) { bad('the read page is not named'); } else { ok('the read page is named'); }
  if (out.length > 9000) { bad('the result is over the cap: ' + out.length); } else { ok('the result stays under the 9000 cap (' + out.length + ')'); }
  if (out.indexOf('مفيش نتيجة') >= 0) { bad('a successful fetch is labelled as a failure'); } else { ok('a successful fetch is not labelled as a failure'); }
}

/* ---------- 2) first engine empty, second engine (wikipedia JSON) answers ---------- */
{
  const wiki = JSON.stringify({ query: { search: [
    { title: 'ذهب', snippet: '<span>الذهب</span> فلز نفيس' },
    { title: 'اقتصاد مصر', snippet: 'الاقتصاد المصري' },
  ] } });
  const fn = load(
    async () => ({ query: 'q', results: [] }),
    async (u) => ({ url: u, title: 'ذهب', text: 'نص '.repeat(300) }),
    async (u) => (u.indexOf('wikipedia.org') >= 0 ? { ok: true, body: wiki } : { ok: false, body: '' })
  );
  const out = await fn('الذهب');
  if (out.indexOf('المحرك: wikipedia') < 0) { bad('the fallback engine is not named: ' + out.slice(0, 160)); } else { ok('the fallback engine is named when the first returns nothing'); }
  if (out.indexOf('ar.wikipedia.org/wiki/') < 0) { bad('the wikipedia source URL is missing'); } else { ok('the wikipedia source URL is built'); }
}

/* ---------- 3) every engine fails: a plain refusal, never a confident empty ---------- */
{
  const fn = load(
    async () => ({ query: 'q', results: [] }),
    async () => { throw new Error('should not be called'); },
    async () => ({ ok: false, body: 'anomaly' })
  );
  const out = await fn('حاجة مش موجودة');
  if (out.indexOf('مفيش نتيجة') !== 0) { bad('a total failure does not start with مفيش نتيجة: ' + out.slice(0, 120)); } else { ok('a total failure starts with the fixed marker'); }
  ['duckduckgo-lite', 'duckduckgo-html', 'wikipedia'].forEach(e => {
    if (out.indexOf(e) < 0) { bad('the failure does not name what was tried: ' + e); } else { ok('the failure names: ' + e); }
  });
  if (out.indexOf('ما تخترعش') < 0) { bad('the failure does not forbid inventing'); } else { ok('the failure forbids inventing'); }
}

/* ---------- 4) a huge page cannot eat the context ---------- */
{
  const fn = load(
    async () => ({ query: 'q', results: [{ title: 't', url: 'https://example.com/a', snippet: 's' }] }),
    async (u) => ({ url: u, title: 't', text: 'x'.repeat(50000) }),
    async () => ({ ok: false, body: '' })
  );
  const out = await fn('كلام كتير');
  if (out.length > 9000) { bad('a huge page broke the cap: ' + out.length); } else { ok('a huge page is capped (' + out.length + ')'); }
}

/* ---------- 5) pages unreachable: results only, and it says so ---------- */
{
  const fn = load(
    async () => ({ query: 'q', results: [{ title: 't', url: 'https://example.com/a', snippet: 's' }] }),
    async () => { throw new Error('blocked'); },
    async () => ({ ok: false, body: '' })
  );
  const out = await fn('سؤال');
  if (out.indexOf('دي نتايج البحث بس') < 0) { bad('unreadable pages are not disclosed: ' + out.slice(0, 200)); } else { ok('unreadable pages are disclosed'); }
  if (out.indexOf('مفيش نتيجة') >= 0) { bad('having results was reported as a total failure'); } else { ok('having results is not reported as a failure'); }
}

console.log(failed ? ('FAILURES: ' + failed) : 'ALL PASS');
process.exit(failed ? 1 : 0);
