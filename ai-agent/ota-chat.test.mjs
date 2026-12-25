/* دورة الحزمة من جوه الشات: تقرا الحالة، تنزّل، تفحص، تقول رسالة واحدة، والقرار بكلمته.
 *
 *   node ai-agent/ota-chat.test.mjs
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

/* ١) القرار بكلمة */
const sb = { console, String, Number, Object, JSON, RegExp };
vm.createContext(sb);
vm.runInContext('function nvProjNorm(x){return String(x||"").trim().replace(/\\s+/g," ");}', sb);
vm.runInContext(fnSource('nvOtaDecision'), sb);
check(vm.runInContext("nvOtaDecision('أطبّق')", sb) === 'apply', '«أطبّق» = تطبيق');
check(vm.runInContext("nvOtaDecision('طبق')", sb) === 'apply', '«طبق» = تطبيق');
check(vm.runInContext("nvOtaDecision('احذف')", sb) === 'delete', '«احذف» = حذف');
check(vm.runInContext("nvOtaDecision('لأ')", sb) === 'delete', '«لأ» = حذف');
check(vm.runInContext("nvOtaDecision('إيه الأخبار')", sb) === null, 'الكلام الغامض مش قرار');

/* ٢) الدورة الكاملة: تنزيل + فحص + رسالة، ومفيش تطبيق */
const store = {};
const html = page; /* صفحة سليمة */
const sb2 = {
  console, Date, Math, JSON, String, Number, Object, Promise, RegExp, Error,
  TextDecoder, DataView, Uint8Array, ArrayBuffer,
  localStorage: { getItem: (k) => (k in store ? store[k] : null), setItem: (k, v) => { store[k] = String(v); }, removeItem: (k) => { delete store[k]; } },
  document: { documentElement: { outerHTML: page } },
  nvLog: () => {},
  nvOtaRawUrl: (p) => 'https://x/' + p,
  nvShaMatch: (a, b) => !!a && !!b && String(a).toLowerCase() === String(b).toLowerCase(),
  nvShaHex: async () => 'goodhash',
  nvUnzipFirst: async () => ({ bytes: new TextEncoder().encode(html) }),
  nvIdbPut: (h, cb) => cb(true),
  nvBundleCheck: (h, cur) => ({ ok: true, why: [] }),
  /* الفحص الكامل بقى شرط: غيابه = رفض، فالحزمة السليمة هنا لازم تلاقيه موجود. */
  nvFullCheck: async () => ({ bad: [], warn: [], counts: {} }),
  /* سطر الرفض الثابت في الشات (٢٥ ديسمبر): الرفض بينده عليه، فالساندبوكس لازم يعرفه. */
  addMsg: (who, text) => { (sb2._said = sb2._said || []).push(text); },
  nvOtaMsg: () => {},
};
sb2.window = sb2;
vm.createContext(sb2);
vm.runInContext(fnSource('nvOtaPendingGet'), sb2);
vm.runInContext(fnSource('nvOtaPendingSet'), sb2);
vm.runInContext(fnSource('nvOtaRejectSay'), sb2);
vm.runInContext(fnSource('nvOtaChatFetch'), sb2);
sb2.fetch = async () => ({ ok: true, status: 200, arrayBuffer: async () => new ArrayBuffer(60000) });
const res = await vm.runInContext("nvOtaChatFetch({seq:9,bundle:{path:'ota/bundles/x.zip',size:60000,sha256:'goodhash',ver:60}})", sb2);
check(res.ok === true, 'الحزمة السليمة بتتنزّل وتتخزن');
check(/فيه حزمة v60/.test(res.msg) && /أطبّق؟/.test(res.msg), 'والرسالة فيها الرقم والفحص وسؤال التطبيق: ' + res.msg.slice(0, 60));
const pend = vm.runInContext('nvOtaPendingGet()', sb2);
check(pend && pend.ver === 60, 'والحزمة بقت «مستنية قراره»');
check(!/nvOtaApply/.test(fnSource('nvOtaChatFetch')), 'ومفيش تطبيق تلقائي جوه الدورة');

/* ٣) فحص فاشل: مفيش تخزين ومفيش سؤال تطبيق */
const sb3 = Object.assign({}, sb2);
sb3.nvBundleCheck = () => ({ ok: false, why: ['سكربت التطبيق فيه خطأ صياغة'] });
sb3.addMsg = (who, text) => { (sb3._said = sb3._said || []).push(text); };
sb3.nvOtaMsg = () => {};
const store3 = {}; sb3.localStorage = { getItem: (k) => (k in store3 ? store3[k] : null), setItem: (k, v) => { store3[k] = String(v); }, removeItem: (k) => { delete store3[k]; } };
sb3.window = sb3; vm.createContext(sb3);
vm.runInContext(fnSource('nvOtaPendingGet'), sb3);
vm.runInContext(fnSource('nvOtaPendingSet'), sb3);
vm.runInContext(fnSource('nvOtaRejectSay'), sb3);
vm.runInContext(fnSource('nvOtaChatFetch'), sb3);
sb3.fetch = async () => ({ ok: true, status: 200, arrayBuffer: async () => new ArrayBuffer(60000) });
const bad = await vm.runInContext("nvOtaChatFetch({seq:9,bundle:{path:'x',size:60000,sha256:'goodhash',ver:61}})", sb3);
check(bad.ok === false && bad.rejected === true, 'الحزمة المكسورة بتترفض');
check(/الفحص رفضها/.test(bad.msg) && !/أطبّق؟/.test(bad.msg), 'والرسالة فيها السبب ومفيش سؤال تطبيق');
check(!store3.nvOtaArt, 'ومش بتتخزن');
/* ٢٥ ديسمبر (فتحي): السبب بيتقال في الشات بسطر ثابت، مش مستني الموديل يمرره. */
const said = (sb3._said || []).join(' | ');
check(/مرفوضة/.test(said) && /الفحص رفضها/.test(said), 'والسبب بيتقال في الشات بسطر ثابت: ' + said.slice(0, 80));
await vm.runInContext("nvOtaChatFetch({seq:9,bundle:{path:'x',size:60000,sha256:'goodhash',ver:61}})", sb3);
check((sb3._said || []).length === 1, 'السطر مابيتكررش لنفس النسخة: ' + (sb3._said || []).length);

/* ٤) الربط في send */
check(/nvOtaDecision\(_t\)/.test(page), 'قرار الشات مربوط');
/* ٢٤ ديسمبر: الدورة بقت تتحقن في السياق بدل ما ترد رد جاهز — الاسم اتغيّر مع التغيير. */
check(/nvOtaChatFetch\(_rem0\)/.test(page), 'والدورة مربوطة بسؤال الحزمة (حقن سياق)');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
