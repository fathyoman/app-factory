/* «هل فيه حزمة جديدة؟» لازم ترد من الحالة الحقيقية، مش من الموديل.
 * فتحي سألها فقالت «مفيش أي حزم» وفي حزمة في الإعدادات (537 كيلو).
 *
 *   node ai-agent/ota-answer.test.mjs
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

function fnSource(name){
  let at = page.indexOf('function ' + name + '(');
  if (at > 6 && page.slice(at - 6, at) === 'async ') { at -= 6; }
  if (at < 0) { return ''; }
  let i = page.indexOf('{', at), d = 0;
  for (; i < page.length; i++) { if (page[i] === '{') { d++; } else if (page[i] === '}') { d--; if (d === 0) { i++; break; } } }
  return page.slice(at, i);
}

async function askWith(store, remote) {
  const sb = {
    console, Date, Math, JSON, String, Number, Object, Promise, RegExp, Error,
    localStorage: { getItem: (k) => (k in store ? store[k] : null), setItem: () => {}, removeItem: () => {} },
    window: { __nvVC: 1323 },
    NV_OTA_RAW: 'https://x/ota.json',
    nvIdbGetKey: (k, cb) => cb(store.__html || null),
    fetch: async () => (remote ? { ok: true, json: async () => remote } : { ok: false }),
  };
  sb.window.window = sb.window;
  vm.createContext(sb);
  sb.nvVerLabel = (i) => 'نسخة ' + Number(i && i.ver);
  for (const f of ['nvOtaStored', 'nvRunningLabel', 'nvOtaAnswer']) { const src = fnSource(f); if (src) { vm.runInContext(src, sb); } }
  return await vm.runInContext('nvOtaAnswer()', sb);
}

/* ١) فيه حزمة في التخزين + تحديث على السيرفر */
const a = await askWith(
  { nvOtaArt: '54', nvOtaSeq: '41', __html: 'x'.repeat(60000) },
  { seq: 42, bundle: { ver: 55, size: 550324 } }
);
/* فتحي (٢٤ ديسمبر): الرد يبدأ بالنسخة اللي هو عليها، وممنوع «مافيش» لوحدها.
   والحزمة المطبّقة (54 = اللي شغالة) ما تتقالش «لسه ما اطبقتش». */
check(/^إنت على نسخة 54/.test(a), 'الرد مش بيبدأ بالنسخة الشغالة: ' + a.slice(0, 60));
check(/v55/.test(a), 'وبتقول فيه تحديث على السيرفر');
check(!/لسه ما اطبقتش/.test(a), 'بتقول «لسه ما اطبقتش» والحزمة هي الشغالة');

/* ٢) مفيش حزمة في التخزين، بس فيه تحديث على السيرفر */
const b = await askWith({}, { seq: 42, bundle: { ver: 55, size: 550324 } });
check(!/فيه حزمة v/.test(b), 'مابتدّعيش حزمة في التخزين لما مفيش');
check(/على السيرفر فيه تحديث v55/.test(b), 'وبتقول اللي على السيرفر');

/* ٣) مفيش شبكة: ماتنفيش وماتدّعيش */
const c = await askWith({}, null);
check(/مش قادرة أقرا حالة السيرفر/.test(c), 'لما الشبكة تقع بتقول مش عارفة، مش «مفيش»');

/* ٤) السؤال بيتعرّف عليه */
const sb2 = { console, String, RegExp, Object };
vm.createContext(sb2);
vm.runInContext(fnSource('nvOtaAsk'), sb2);
check(vm.runInContext("nvOtaAsk('هل فيه حزمة جديدة؟')", sb2) === true, 'سؤال الحزمة بيتعرّف عليه');
check(vm.runInContext("nvOtaAsk('عاملة إيه')", sb2) === false, 'والكلام العادي لأ');

/* ٥) المسار الحتمي مربوط، والمهلة القديمة لأول توكين اتشالت لصالح نافذة المحاولة الفعلية. */
check(/nvOtaAsk\(_t\)/.test(page), 'المسار الحتمي مربوط في send');
check(/var NV_TURN_MAX_MS=75000;/.test(page), 'مهلة طلب الموديل مرتبطة بمهلة الدور');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
