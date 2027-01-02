/* Update screen: two things Fathy asked for on 22 Dec, kept true by this test.
 *
 * 1) The button row stays inside the phone. The row was a flex row with no wrap, so at 288 and
 *    360 px the third button («إيقاف التنزيل») sat half outside the screen. The CSS is asserted
 *    here, and the two rendered widths are proven with screenshots in the branch report.
 *
 * 2) Download applies by itself. Fathy: download → sha256 verify → apply, no second tap. On a
 *    hash mismatch the package is refused with an explicit message and nothing is applied.
 *    «إيقاف» only backs out before the package is verified.
 *
 * The download path is driven for real: the page's own nvOtaDownload() runs in a VM with a fake
 * fetch/localStorage/IDB, so the test reads what the function actually does, not what it looks
 * like it does.
 *
 *   node ai-agent/nova-ota-auto.test.mjs
 */
import { readFileSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

/* ---- 1) containment CSS ------------------------------------------------------------------ */
function rule(sel) {
  const at = page.indexOf(sel + '{');
  if (at < 0) { return ''; }
  const end = page.indexOf('}', at);
  return page.slice(at + sel.length + 1, end);
}
const rowRule = rule('#otaBtns,#otaRoll');
const btnRule = rule('#otaBtns button,#otaRoll button');
const toastRule = rule('#toast');

check(/flex-wrap:\s*wrap/.test(rowRule), 'صف أزرار التحديث بيلتف (flex-wrap:wrap)');
check(/max-width:\s*100%/.test(rowRule), 'صف الأزرار مقيّد بعرض الشاشة (max-width:100%)');
check(/box-sizing:\s*border-box/.test(rowRule), 'الصف بيحسب المسافات جوه العرض (box-sizing:border-box)');
check(/width:\s*100%/.test(rowRule), 'الصف واخد عرض الشاشة كامل مش أكتر (width:100%)');
check(/max-width:\s*100%/.test(btnRule), 'كل زرار في الصف مقيّد بعرض الشاشة');
check(/white-space:\s*normal/.test(btnRule), 'نص الزرار بيلتف بدل ما يطلع برّه');
check(/box-sizing:\s*border-box/.test(btnRule), 'الزرار بيحسب الـpadding جوه عرضه');
check(/max-width:\s*calc\(100vw/.test(toastRule), 'رسالة التوست مابتعدّيش عرض الشاشة');

/* ---- pull nvOtaDownload() out of the page and run it -------------------------------------- */
function fnSource(name) {
  let at = page.indexOf('async function ' + name + '(');
  if (at < 0) { at = page.indexOf('function ' + name + '('); }
  if (at < 0) { throw new Error('no function ' + name); }
  /* Every top-level function in the page ends with "}" on its own line at column 0, and the
     bodies are indented, so that is the reliable end. Brace counting breaks on the sha regex. */
  const end = page.indexOf('\n}\n', at);
  if (end < 0) { throw new Error('no end for ' + name); }
  return page.slice(at, end + 2);
}
/* nvOtaDownload بينده nvVc() — الدالة لازم تكون في نفس السياق، وإلا الاختبار بيقع على
   ReferenceError بدل ما يقيس السلوك. بنستخرجهم من الصفحة نفسها، مش بنعملهم نسخة هنا. */
const dlSrc = fnSource('nvVcStamp') + '\n' + fnSource('nvInstalledVc') + '\n' + fnSource('nvVc') + '\n' + fnSource('nvOtaBaseOk') + '\n' + fnSource('nvStampOk') + '\n' + fnSource('nvOtaDownload');

/* The marker sits at the very end of the bundle, after </html>, exactly as the build writes it. */
/* الختم اللي الشِل بيقارن بيه: الحزمة الحقيقية بتيجي مختومة بأحدث من التطبيق. */
const OTA_HTML = '<!--NOVA-BUILD vc=1312-->\n<!doctype html><html><body>' + 'x'.repeat(60000) +
  '</body></html>\n<!--NOVA-OTA {"base":1312,"minNative":0,"ver":19}-->';

function harness({ shaOk = true, shaMissing = false, storeOk = true, abort = false, userSays = true, gateOk = true, rejectChoice = 'keep' } = {}) {
  const seen = { msgs: [], applied: 0, stored: {} };
  const store = {
    nvOtaArt: null, nvOtaBase: null, nvOtaVer: null, nvOtaSeq: null, nvOtaSha: null,
  };
  const localStorage = {
    getItem: (k) => (k in store ? store[k] : null),
    setItem: (k, v) => { store[k] = String(v); seen.stored[k] = String(v); },
    removeItem: (k) => { delete store[k]; },
  };
  const ctx = {
    localStorage,
    window: { __nvVC: 1312, __nvOtaAbort: null },
    console,
    TextDecoder,
    Uint8Array,
    Math,
    Number,
    String,
    JSON,
    Error,
    isFinite,
    setTimeout,
    nvOtaMsg: (t) => seen.msgs.push(String(t)),
    fmtVer: (vc, seq) => String(vc) + '.' + String(seq),
    nvVerLabel: (info) => 'نسخة ' + Number(info && info.ver),
    nvOtaRawUrl: (p) => 'https://raw.example/' + p,
    netWhy: (e) => 'شبكة: ' + ((e && e.message) || e),
    nvOtaApply: () => { seen.applied++; },
    /* القرار بقى بإيد فتحي: confirmCard بترجّع اختياره. */
    /* بعد قرار فتحي 235290954: الفحص الناجح مابيسألش حد. العدّاد هنا يثبت إن مفيش سؤال. */
    confirmCard: async () => { seen.asked = (seen.asked || 0) + 1; return userSays; },
    nvRejectChoice: async () => { seen.askedReject = (seen.askedReject || 0) + 1; return rejectChoice; },
    /* نفس الدالتين الحقيقيتين في الصفحة (nova-fullgate.test.mjs بيقيسهم من الكود نفسه).
       هنا بيدخلوا كتبعيات للشريحة اللي بيتستدعى فيها مسار التنزيل. */
    nvOtaAfterGate: (ok) => (ok ? 'auto' : 'manual'),
    nvRejectResolve: (choice, c) => {
      const a = choice === 'force' ? { install: true, deleted: false, forced: true }
        : choice === 'delete' ? { install: false, deleted: true, forced: false }
        : { install: false, deleted: false, forced: false };
      if (a.deleted && c && typeof c.del === 'function') { c.del(); }
      return a;
    },
    nvShaHex: async () => (shaOk ? 'goodhash' : 'badhash'),
    nvShaMatch: (want, got) => String(want) === String(got),
    nvUnzipFirst: async () => ({ bytes: new TextEncoder().encode(OTA_HTML) }),
    /* التخزين في الاختبار بيقرا اللي اتكتب فعلًا: الصفحة بقت بتتحقق قبل «مطبّق»،
       فـnvIdbGetKey لازم يرجّع نفس الحزمة اللي nvIdbPut خزّنها. */
    nvIdbPut: (html, cb) => { if (storeOk) { globalThis.__stored = html; } cb(storeOk); },
    nvIdbGetKey: (k, cb) => cb(k === 'html' ? (globalThis.__stored || null) : null),
    nvIdbPutKey: (k, v, cb) => cb && cb(),
    /* بوابة الفحص ليها تستها لوحدها (ota-gate.test.mjs). هنا بنعزلها عشان التست ده يفضل عن
       مسار التنزيل والتطبيق نفسه، والحزمة الوهمية بتاعته مش صفحة حقيقية. */
    nvBundleCheck: () => ({ ok: true, why: [] }),
    /* بوابة النسخة الكاملة ليها تستها لوحدها (nova-fullgate.test.mjs) — بتتعزل هنا بنفس سبب
       nvBundleCheck: التست ده عن مسار التنزيل والتطبيق، والحزمة الوهمية مش صفحة حقيقية. */
    /* ٢٦ ديسمبر: المستدعي بقى ياخد القرار من nvFullGate. */
    nvFullGate: (rep) => (!rep || !Array.isArray(rep.bad) ? 'unclear' : (rep.ok ? 'apply' : (rep.timeout ? 'timeout' : 'reject'))),
    nvFullCheck: async () => (gateOk
      ? { ok: true, bad: [], warn: [], counts: { screens: 16, buttons: 170 } }
      : { ok: false, bad: ['شاشة اتشالت من النسخة'], warn: [], counts: {} }),
    fetch: async () => {
      if (abort) {
        const e = new Error('aborted'); e.name = 'AbortError'; throw e;
      }
      return {
        ok: true,
        headers: { get: () => '1000' },
        body: null,
        arrayBuffer: async () => new ArrayBuffer(1000),
      };
    },
  };
  vm.createContext(ctx);
  vm.runInContext(dlSrc + '\n;globalThis.__run=nvOtaDownload;', ctx);
  const info = { path: 'ota/bundles/x.zip', size: 1000, seq: 8, ver: 19, base: 1313, min: 0 };
  if (shaMissing) { info.sha = ''; } else { info.sha = shaOk ? 'goodhash' : 'otherhash'; }
  return { ctx, info, seen, store };
}

/* ---- 2) success: verify then apply, no second step ---------------------------------------- */
{
  const h = harness({ userSays: true });
  await h.ctx.__run(h.info);
  await new Promise(r => setTimeout(r, 10));   /* القرار بانتظار دوسة، فالكولباك async */
  check(h.seen.applied === 1, 'البصمة مطابقة + المستخدم دوس «طبّق» ← التطبيق بيحصل مرة واحدة');
  check(h.store.nvOtaSha === 'goodhash', 'الحزمة اتخزنت بعد مطابقة البصمة');
  check(h.store.nvOtaAuto === '19', 'واتسجل إن النسخة 19 اتطبقت');

  const last = h.seen.msgs[h.seen.msgs.length - 1] || '';
  check(/الفحص: سليمة/.test(h.seen.msgs.join(' ')), 'الرسالة بتقول نتيجة الفحص: ' + last.slice(0, 60));
}

/* ---- 2b) gate passed: applied on its own, nobody is asked (Fathy 235290954) ---------------- */
{
  const h = harness({ userSays: false });
  await h.ctx.__run(h.info);
  await new Promise(r => setTimeout(r, 10));
  check(h.seen.applied === 1, 'الفحص عدّى ← التطبيق بيحصل لوحده من غير دوسة');
  check(!h.seen.asked, 'لسه بيسأل المستخدم قبل التطبيق بعد فحص ناجح');
  check(h.store.nvOtaSha === 'goodhash', 'الحزمة اتخزنت قبل التطبيق الأوتوماتيك');
}

/* ---- 2c) gate failed + «سيبها»: nothing applied, nothing written --------------------------- */
{
  const h = harness({ gateOk: false, rejectChoice: 'keep' });
  await h.ctx.__run(h.info);
  await new Promise(r => setTimeout(r, 10));
  check(h.seen.applied === 0, 'الفحص رفض ← مفيش تطبيق');
  check(!h.store.nvOtaSha, 'الفحص رفض + «سيبها» ← مفيش كتابة');
  check(h.seen.askedReject === 1, 'شاشة الرفض ما ظهرتش');
}

/* ---- 2d) gate failed + «ثبّت على كل حال»: it does install, by an explicit tap only --------- */
{
  const h = harness({ gateOk: false, rejectChoice: 'force' });
  await h.ctx.__run(h.info);
  await new Promise(r => setTimeout(r, 10));
  check(h.seen.applied === 1, '«ثبّت على كل حال» ما ثبّتش');
  check(h.store.nvOtaSha === 'goodhash', '«ثبّت على كل حال» ما خزّنتش الحزمة');
  check(h.seen.askedReject === 1, 'التثبيت بالقوة حصل من غير دوسة صريحة');
}

/* ---- 3) mismatch: explicit message, nothing stored, nothing applied ----------------------- */
{
  const h = harness({ shaOk: false });
  await h.ctx.__run(h.info);
  const all = h.seen.msgs.join(' | ');
  check(h.seen.applied === 0, 'بصمة غلط ← مفيش تطبيق خالص');
  check(!h.store.nvOtaSha, 'بصمة غلط ← الحزمة مابتتخزنش');
  check(/مش مطابقة للبصمة/.test(all), 'بصمة غلط ← رسالة صريحة إنها مش مطابقة');
  check(/مش هخزّنها/.test(all), 'بصمة غلط ← بتقول إنها مش هتتخزن');
  check(!h.seen.askedReject, 'شاشة الرفض فتحت على بصمة غلط — مفيش حزمة أصلًا عشان تتقرر');
}

/* ---- 4) no published hash: refuse, do not apply ------------------------------------------ */
{
  const h = harness({ shaMissing: true });
  await h.ctx.__run(h.info);
  check(h.seen.applied === 0, 'من غير بصمة منشورة ← مفيش تطبيق');
  check(/مش منشور معاها بصمة/.test(h.seen.msgs.join(' | ')), 'من غير بصمة ← رسالة واضحة');
  check(!h.seen.askedReject, 'شاشة الرفض فتحت من غير بصمة');
}

/* ---- 5) «إيقاف» before the package lands: abort, no apply --------------------------------- */
{
  const h = harness({ abort: true });
  await h.ctx.__run(h.info);
  check(h.seen.applied === 0, 'الإيقاف أثناء التنزيل ← مفيش تطبيق');
  check(!h.store.nvOtaSha, 'الإيقاف أثناء التنزيل ← مفيش حزمة اتخزنت');
  check(/وقفت التنزيل/.test(h.seen.msgs.join(' | ')), 'الإيقاف ← رسالة إن التنزيل وقف');
}

/* ---- 6) storage failure: say so, do not apply -------------------------------------------- */
{
  const h = harness({ storeOk: false });
  await h.ctx.__run(h.info);
  check(h.seen.applied === 0, 'لو التخزين فشل ← مفيش تطبيق');
  check(/ماتخزنتش/.test(h.seen.msgs.join(' | ')), 'فشل التخزين ← رسالة صريحة');
}

/* ---- 7) the already-downloaded branch must not reload in a loop --------------------------- */
{
  const showSrc = fnSource('nvOtaShow');
  const autoIdx = showSrc.indexOf("localStorage.getItem('nvOtaAuto')");
  const btnIdx = showSrc.indexOf("btn('طبّق دلوقتي'");
  check(autoIdx > 0 && btnIdx > autoIdx, 'فرع «متنزّل بالفعل» بيفحص nvOtaAuto قبل ما يوري زرار التطبيق');
  check(/return;/.test(showSrc.slice(autoIdx, btnIdx)), 'لما تكون النسخة مطبّقة، الشاشة بتقف من غير ريلود');
  check(/nvOtaApply\(\)/.test(dlSrc), 'مسار التنزيل بينده nvOtaApply');
  const applyCalls = (dlSrc.match(/nvOtaApply\(\)/g) || []).length;
  check(applyCalls === 1, 'مسار التنزيل بينده التطبيق مرة واحدة بس (لقينا ' + applyCalls + ')');
}

/* ---- 8) the stop button never applies ---------------------------------------------------- */
{
  const showSrc = fnSource('nvOtaShow');
  const stopAt = showSrc.indexOf("btn('إيقاف التنزيل'");
  const chunk = stopAt < 0 ? '' : showSrc.slice(stopAt, stopAt + 500);
  check(stopAt > 0, 'زرار «إيقاف التنزيل» موجود في شاشة التحديث');
  check(!/nvOtaApply/.test(chunk), 'زرار «إيقاف التنزيل» مابيطبّقش أي حاجة');
  check(/__nvOtaAbort/.test(chunk), 'زرار «إيقاف التنزيل» بيلغي التنزيل الشغال');
}

console.log('');
console.log(failures === 0 ? 'ALL OK' : failures + ' FAILURES');
process.exit(failures === 0 ? 0 : 1);


/* ---- 6) «طبق» من غير حزمة مستنية: رد واضح، مش الموديل ------------------------------ */
{
  const i = page.indexOf('مفيش حزمة مستنية أطبّقها');
  check(i > 0, 'مفيش رد على «طبق» من غير حزمة مستنية');
  const before = page.slice(Math.max(0, i - 900), i);
  check(/!nvOtaPendingGet\(\)/.test(before), 'الفرع مش مربوط بغياب الـpending');
  check(/nvOtaDecision\(_t\)/.test(before), 'الفرع مش مربوط بكلمة القرار');
  const model = page.indexOf('res=await chatGemini(');
  check(model > i, 'الرد على «طبق» لازم يجي قبل الموديل');
}


/* ---- 7) مسار الشات: التنزيل بيسجّل pending، والقرار بيلاقيه -------------------------- */
function chatHarness({ shaOk = true, gateOk = true, storeOk = true } = {}) {
  const store = {};
  const seen = { msgs: [] };
  const localStorage = {
    getItem: (k) => (k in store ? store[k] : null),
    setItem: (k, v) => { store[k] = String(v); },
    removeItem: (k) => { delete store[k]; },
  };
  const ctx = {
    localStorage, console, JSON, String, RegExp, Function, Object, Math, Array, Error,
    Promise, Number, Boolean, TextDecoder, TextEncoder, Uint8Array, isFinite, setTimeout,
    fetch: async () => ({ ok: true, arrayBuffer: async () => new ArrayBuffer(1000) }),
    nvOtaRawUrl: (p) => 'https://raw.example/' + p,
    nvShaHex: async () => (shaOk ? 'goodhash' : 'badhash'),
    nvShaMatch: (w, g) => String(w) === String(g),
    nvUnzipFirst: async () => ({ bytes: new TextEncoder().encode(OTA_HTML) }),
    nvBundleCheck: () => (gateOk ? { ok: true, why: [] } : { ok: false, why: ['شيل غير معلن'] }),
    nvIdbPut: (html, cb) => cb(storeOk),
    nvLog: () => {},
  };
  vm.createContext(ctx);
  const start = page.indexOf('function nvOtaPendingGet(){');
  const end = page.indexOf('function nvOtaAsk(txt){');
  check(start > 0 && end > start, 'مقدرتش ألاقي بلوك دورة الحزمة في الصفحة');
  vm.runInContext(page.slice(start, end) + '\n;globalThis.__chat=nvOtaChatFetch;', ctx);
  return { ctx, store, seen };
}

{
  const h = chatHarness();
  const remote = { seq: 48, bundle: { path: 'ota/bundles/x.zip', size: 1000, sha256: 'goodhash', ver: 63 } };
  const r = await h.ctx.__chat(remote);
  check(r.ok === true, 'مسار الشات ما نزّلش الحزمة السليمة: ' + r.msg);
  check(!!h.store.nvOtaPending, 'مسار الشات ما سجّلش pending — «طبق» هتضيع زي اللي حصل');
  check(JSON.parse(h.store.nvOtaPending).ver === 63, 'الـpending مسجّل بنسخة غلط');
}

{
  const h = chatHarness({ shaOk: false });
  const remote = { seq: 48, bundle: { path: 'ota/bundles/x.zip', size: 1000, sha256: 'other', ver: 63 } };
  const r = await h.ctx.__chat(remote);
  check(r.ok === false, 'بصمة غلط في مسار الشات عدّت');
  check(!h.store.nvOtaPending, 'بصمة غلط سجّلت pending');
  check(!h.store.nvOtaSha, 'بصمة غلط خزّنت الحزمة');
}

{
  const h = chatHarness({ gateOk: false });
  const remote = { seq: 48, bundle: { path: 'ota/bundles/x.zip', size: 1000, sha256: 'goodhash', ver: 63 } };
  const r = await h.ctx.__chat(remote);
  check(r.ok === false, 'الفحص رفض في مسار الشات والحزمة عدّت');
  check(!h.store.nvOtaPending, 'الفحص رفض وسجّل pending');
  check(!h.store.nvOtaSha, 'الفحص رفض وخزّن');
}
