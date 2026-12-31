/* الشيك الستاتيكي على طبقة الأدوات (٢٧ ديسمبر)
 * الحكم: أي جملة فشل بتوصل للمستخدم من مسار أداة لازم تكون **جوه غلاف** ({ok,code,text})
 * أو مصنّفة هنا صراحةً إنها مش نتيجة أداة — بسبب مكتوب.
 * المبدأ: مفيش حكم على نص، فمفيش جملة فشل خام بتعدّي على إنها نجاح.
 * أي جملة جديدة تدخل الشجرة ومش مغلّفة ومش مصنّفة = الاختبار بيفشل ويسمّيها.
 * Run: node --test ai-agent/tool-envelope-static.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

/* ---------- ليكسر بسيط ---------- */
function regexAllowed(prev) {
  if (!prev) return true;
  return '(,=:[!&|?{};+-*%~^<>'.includes(prev);
}
function lexStrings(src) {
  const out = [];
  let i = 0, lastSignificant = '';
  const n = src.length;
  while (i < n) {
    const c = src[i];
    if (c === '/' && src[i + 1] === '/') { i = src.indexOf('\n', i); if (i < 0) break; continue; }
    if (c === '/' && src[i + 1] === '*') { const e = src.indexOf('*/', i + 2); i = e < 0 ? n : e + 2; continue; }
    if (c === '/' && regexAllowed(lastSignificant)) {
      let j = i + 1, cls = false;
      while (j < n) {
        const d = src[j];
        if (d === '\\') { j += 2; continue; }
        if (d === '[') cls = true; else if (d === ']') cls = false;
        else if (d === '/' && !cls) break; else if (d === '\n') break;
        j++;
      }
      i = j + 1; lastSignificant = '/'; continue;
    }
    if (c === "'" || c === '"' || c === '`') {
      const start = i;
      let j = i + 1, val = '';
      while (j < n) {
        const d = src[j];
        if (d === '\\') { val += src.slice(j, j + 2); j += 2; continue; }
        if (d === c) break;
        if (c === '`' && d === '$' && src[j + 1] === '{') {
          let depth = 1; j += 2;
          while (j < n && depth > 0) { if (src[j] === '{') depth++; else if (src[j] === '}') depth--; j++; }
          continue;
        }
        val += d; j++;
      }
      out.push({ start, end: j + 1, value: val });
      i = j + 1; lastSignificant = c; continue;
    }
    if (!/\s/.test(c)) lastSignificant = c;
    i++;
  }
  return out;
}
function functions(src) {
  const defs = [];
  const re = /function\s+([A-Za-z_$][\w$]*)\s*\(/g;
  let m;
  while ((m = re.exec(src))) {
    const k = src.indexOf('{', m.index);
    if (k < 0) continue;
    let depth = 0, e = -1;
    for (let p = k; p < src.length; p++) {
      const c = src[p];
      if (c === '{') depth++;
      else if (c === '}') { depth--; if (depth === 0) { e = p; break; } }
    }
    if (e > 0) defs.push({ name: m[1], start: m.index, body: k, end: e });
  }
  return defs;
}
function fnAt(src, funcs, pos) {
  let best = null;
  for (const f of funcs) if (f.start <= pos && pos <= f.end) { if (!best || f.end - f.start < best.end - best.start) best = f; }
  return best;
}
/* نطاقات return بتاعة الدالة نفسها (مش بتاعة دالة متداخلة) */
function returnRanges(src, f) {
  const ranges = [];
  const body = src.slice(f.body, f.end + 1);
  let i = 0, lastSig = '';
  const push = (a, b) => { if (b > a) ranges.push([f.body + a, f.body + b]); };
  while (i < body.length) {
    const c = body[i];
    if (c === '/' && body[i + 1] === '/') { const e = body.indexOf('\n', i); i = e < 0 ? body.length : e + 1; continue; }
    if (c === '/' && body[i + 1] === '*') { const e = body.indexOf('*/', i + 2); i = e < 0 ? body.length : e + 2; continue; }
    if (c === '/' && regexAllowed(lastSig)) {
      let j = i + 1, cls = false;
      while (j < body.length) { const d = body[j]; if (d === '\\') { j += 2; continue; } if (d === '[') cls = true; else if (d === ']') cls = false; else if (d === '/' && !cls) break; else if (d === '\n') break; j++; }
      i = j + 1; lastSig = '/'; continue;
    }
    if (c === "'" || c === '"' || c === '`') {
      let j = i + 1;
      while (j < body.length) { const d = body[j]; if (d === '\\') { j += 2; continue; } if (d === c) break; if (c === '`' && d === '$' && body[j + 1] === '{') { let dep = 1; j += 2; while (j < body.length && dep > 0) { if (body[j] === '{') dep++; else if (body[j] === '}') dep--; j++; } continue; } j++; }
      i = j + 1; lastSig = c; continue;
    }
    if (/[A-Za-z_$]/.test(c)) {
      let j = i;
      while (j < body.length && /[\w$]/.test(body[j])) j++;
      const word = body.slice(i, j);
      if (word === 'function') {
        const ob = body.indexOf('{', j);
        if (ob > 0) {
          let dep = 0, k2 = ob;
          while (k2 < body.length) { if (body[k2] === '{') dep++; else if (body[k2] === '}') { dep--; if (dep === 0) break; } k2++; }
          i = k2 + 1; lastSig = '}'; continue;
        }
        i = j; lastSig = 'n'; continue;
      }
      if (word === 'return') {
        let k = j, d2 = 0;
        while (k < body.length) {
          const d = body[k];
          if (d === "'" || d === '"' || d === '`') { const q = d; k++; while (k < body.length) { if (body[k] === '\\') { k += 2; continue; } if (body[k] === q) break; k++; } k++; continue; }
          if (d === '(' || d === '[' || d === '{') d2++;
          else if (d === ')' || d === ']') d2--;
          else if (d === '}') { if (d2 === 0) break; d2--; }
          else if (d === ';' && d2 === 0) break;
          k++;
        }
        push(j, k);
        i = k; lastSig = ';'; continue;
      }
      i = j; lastSig = word[word.length - 1]; continue;
    }
    if (!/\s/.test(c)) lastSig = c;
    i++;
  }
  return ranges;
}
function reachableFrom(src, funcs, roots) {
  const byName = new Map();
  for (const f of funcs) if (!byName.has(f.name)) byName.set(f.name, f);
  const seen = new Set(roots);
  const q = roots.slice();
  while (q.length) {
    const cur = q.shift();
    const f = byName.get(cur);
    if (!f) continue;
    const body = src.slice(f.body, f.end);
    const re = /([A-Za-z_$][\w$]*)\s*\(/g;
    let m;
    while ((m = re.exec(body))) {
      const callee = m[1];
      if (seen.has(callee) || !byName.has(callee)) continue;
      seen.add(callee); q.push(callee);
    }
  }
  return seen;
}
function enclosingCall(src, pos) {
  const stack = [];
  let i = 0, lastSignificant = '';
  const n = Math.min(pos, src.length);
  while (i < n) {
    const c = src[i];
    if (c === '/' && src[i + 1] === '/') { const e = src.indexOf('\n', i); i = e < 0 ? n : e + 1; continue; }
    if (c === '/' && src[i + 1] === '*') { const e = src.indexOf('*/', i + 2); i = e < 0 ? n : e + 2; continue; }
    if (c === '/' && regexAllowed(lastSignificant)) {
      let j = i + 1, cls = false;
      while (j < n) { const d = src[j]; if (d === '\\') { j += 2; continue; } if (d === '[') cls = true; else if (d === ']') cls = false; else if (d === '/' && !cls) break; else if (d === '\n') break; j++; }
      i = j + 1; lastSignificant = '/'; continue;
    }
    if (c === "'" || c === '"' || c === '`') {
      let j = i + 1;
      while (j < n) { const d = src[j]; if (d === '\\') { j += 2; continue; } if (d === c) break; if (c === '`' && d === '$' && src[j + 1] === '{') { let dep = 1; j += 2; while (j < n && dep > 0) { if (src[j] === '{') dep++; else if (src[j] === '}') dep--; j++; } continue; } j++; }
      i = j + 1; lastSignificant = c; continue;
    }
    if (c === '(') {
      let j = i - 1;
      while (j >= 0 && /\s/.test(src[j])) j--;
      let name = '';
      while (j >= 0 && /[\w$.]/.test(src[j])) { name = src[j] + name; j--; }
      stack.push(name); i++; lastSignificant = '('; continue;
    }
    if (c === ')') { stack.pop(); i++; lastSignificant = ')'; continue; }
    if (!/\s/.test(c)) lastSignificant = c;
    i++;
  }
  return stack;
}
function grab(src, name) {
  const start = src.indexOf('function ' + name + '(');
  assert.ok(start > 0, name + ' مش موجودة');
  let depth = 0, q = null;
  for (let i = src.indexOf('{', start); i < src.length; i++) {
    const c = src[i];
    if (q) { if (c === '\\') { i++; continue; } if (c === q) q = null; continue; }
    if (c === "'" || c === '"' || c === '`') { q = c; continue; }
    if (c === '{') depth++;
    else if (c === '}') { depth--; if (depth === 0) return src.slice(start, i + 1); }
  }
  throw new Error(name + ' مش مقفولة');
}

/* ---------- التصنيف: كل واحد ليه سبب، ومفيش «سيبها زي ما هي» ---------- */
const ALLOW = [
  { fn: "listGModels", text: "مفيش اتصال بسيرفر Google (", cat: "envelope", why: "اللي بيرجع كائن فيه ok/code — غلاف معلن من جوه الدالة" },
  { fn: "nvEmptyReplyLine", text: "مفيش رد على السؤال ده", cat: "ui", why: "فقاعة رد مرفوض/فاضي في الشات — مش نتيجة أداة، ومش نجاح" },
  { fn: "nvLitertRowState", text: "مش قادر أقرا حالة المحرك.", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvLitertRowState", text: "مش المختار دلوقتي — المختار: ", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "catDevLine", text: "مفيش أرقام من الموبايل لسه.", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvWhyHuman", text: "مفيش تفاصيل من المزود", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvNoKeyLine", text: "مفيش مفتاح سحابة، وده عادي — نوفا شغالة من غي", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvModelCheckLines", text: "مفيش جسر", cat: "envelope", why: "اللي بيرجع كائن فيه ok/code — غلاف معلن من جوه الدالة" },
  { fn: "sec", text: "مفيش", cat: "fmt", why: "تنسيق رقم لعرض، مش جملة للمستخدم" },
  { fn: "nvFullProbe", text: "مقدرتش أشغّل الفحص: ", cat: "probe", why: "فحص داخلي (تشخيص)، مش نتيجة أداة" },
  { fn: "selfKernel", text: "مش عندك: ", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvGateReply", text: "مفيش فحص حزم في النسخة دي.", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvToolbookLastOk", text: "غير متاح", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvToolbookLastOk", text: "غير متاح", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvToolbookLastOk", text: "غير متاح", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvToolbookLastOk", text: "غير متاح", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvAdhanTimes", text: "مقدرتش أجيب مواقيت اليوم (محتاج نت)", cat: "envelope", why: "اللي بيرجع كائن فيه ok/code — غلاف معلن من جوه الدالة" },
  { fn: "searchWeb", text: "مفيش نتائج، جرّب صياغة تانية", cat: "envelope", why: "اللي بيرجع كائن فيه ok/code — غلاف معلن من جوه الدالة" },
  { fn: "nvServerUrlProblem", text: "مفيش عنوان للسيرفر", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "step", text: "مفيش حقول ظاهرة في الشاشة دي. لو التطبيق مش م", cat: "envelope", why: "اللي بيرجع كائن فيه ok/code — غلاف معلن من جوه الدالة" },
  { fn: "step", text: "failed", cat: "envelope", why: "اللي بيرجع كائن فيه ok/code — غلاف معلن من جوه الدالة" },
  { fn: "nvRepairTrusted", text: "مفيش قياس ملف من الطبقة الأصلية", cat: "adapter", why: "مهايئ إصلاح داخلي بيرمي Error، مش نتيجة أداة" },
  { fn: "nvRepairTrusted", text: "مفيش تفعيل من الطبقة الأصلية", cat: "adapter", why: "مهايئ إصلاح داخلي بيرمي Error، مش نتيجة أداة" },
  { fn: "nvRepairHost", text: "مفيش حزمة أعيد تنزيلها", cat: "adapter", why: "مهايئ إصلاح داخلي بيرمي Error، مش نتيجة أداة" },
  { fn: "nvRepairHost", text: "مفيش مفتاح", cat: "adapter", why: "مهايئ إصلاح داخلي بيرمي Error، مش نتيجة أداة" },
  { fn: "nvRepairHost", text: "مفيش حجر من الطبقة الأصلية", cat: "adapter", why: "مهايئ إصلاح داخلي بيرمي Error، مش نتيجة أداة" },
  { fn: "humanErr", text: "مفيش اتصال بالنت دلوقتي. تأكد من الإنترنت وجر", cat: "turn", why: "نص خطأ الدور (humanErr) مش نتيجة أداة" },
  { fn: "humanErr", text: "حصلت مشكلة في الرد", cat: "turn", why: "نص خطأ الدور (humanErr) مش نتيجة أداة" },
  { fn: "nvResumeReply", text: "مفيش مشروع مسجّل عندي. تحب نعمل واحد؟ اكتب: «", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvResumeReply", text: "مش لاقي المشروع ده في السجل.", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvBrainWhy", text: "مفيش سبب مسجّل", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvBestModelPlan", text: "مفيش موديل ينفع", cat: "envelope", why: "اللي بيرجع كائن فيه ok/code — غلاف معلن من جوه الدالة" },
  { fn: "nvModelCmd", text: "مش قادر أقرا حالة الموبايل: جسر الدماغ مش في ", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvDlCmd", text: "مش هنزّل ", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvDlCmd", text: "مش مقروء", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvDlCmd", text: "failed", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvDlCmd", text: "مقدرتش أبدأ تنزيل ", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvDlConfirm", text: "failed", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvDlConfirm", text: "مقدرتش أبدأ تنزيل ", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "visionRead", text: "مفيش رقم شغلانة", cat: "envelope", why: "اللي بيرجع كائن فيه ok/code — غلاف معلن من جوه الدالة" },
  { fn: "nvDlRun", text: "مش هينزل: ", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvOtaChatFetch", text: "مفيش بيانات حزمة على السيرفر.", cat: "envelope", why: "اللي بيرجع كائن فيه ok/code — غلاف معلن من جوه الدالة" },
  { fn: "nvOtaChatFetch", text: "مش قادرة أنزّل الحزمة (شبكة).", cat: "envelope", why: "اللي بيرجع كائن فيه ok/code — غلاف معلن من جوه الدالة" },
  { fn: "nvOtaChatFetch", text: "مش قادرة أنزّل الحزمة (السيرفر رد ", cat: "envelope", why: "اللي بيرجع كائن فيه ok/code — غلاف معلن من جوه الدالة" },
  { fn: "nvOtaAnswer", text: "مش عارفة حالة الحزم دلوقتي.", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nbBytes", text: "مش لاقي ", cat: "probe", why: "فحص داخلي (تشخيص)، مش نتيجة أداة" },
  { fn: "vlState", text: "مش منزّل", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "vlState", text: "مش منزّل", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "gtFriendly", text: "مفيش نت دلوقتي", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "diagnose", text: "مش معرّفة في الصفحة خالص (ممكن من ملف JS خارج", cat: "probe", why: "فحص داخلي (تشخيص)، مش نتيجة أداة" },
  { fn: "nvCodeCmd", text: "مفيش دالة بالاسم ده في الصفحة: ", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvCodeCmd", text: "مفيش دالة بالاسم ده — أقرب حاجة: ", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvCodeCmd", text: "مفيش أسماء متكرّرة في الصفحة.", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "validate", text: "مفيش تعديل", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "validate", text: "مفيش سبب مكتوب (لازم ١٠ حروف على الأقل)", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "validate", text: "مفيش before متسجل، فمفيش رجوع", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "validate", text: "مفيش فرق: before زي اللي التعديل عايز يوصله، ", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "reject", text: "مفيش تعديل منتظر بالرقم ده", cat: "envelope", why: "اللي بيرجع كائن فيه ok/code — غلاف معلن من جوه الدالة" },
  { fn: "undoLast", text: "مفيش خطوة ترجع", cat: "envelope", why: "اللي بيرجع كائن فيه ok/code — غلاف معلن من جوه الدالة" },
  { fn: "nvPatchCmd", text: "مفيش أي تعديل مسجّل.", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvPatchCmd", text: "مش هينفع: ", cat: "ui", why: "نص واجهة/رد أمر شات، مش نتيجة أداة" },
  { fn: "nvSettingUnknownText", text: "مفيش إعداد بالاسم «", cat: "ui", why: "نص رسالة الرفض بيرجع نص وبيتغلّف في nvToolFail عند كل نداء (nvSetSetting)، والفحص المسبق بيستخدمه كنص تحقق" },
];

const MARKERS = [
  ['مفيش', /^\s*مفيش/],
  ['مش', /^\s*مش[\s]|^\s*مش$/],
  ['معرفت', /^\s*معرفت/],
  ['مقدرت', /^\s*مقدرت/],
  ['فشل', /^\s*فشل/],
  ['حصلت مشكلة', /^\s*حصلت مشكلة/],
  ['تعذر', /^\s*تعذّ?ر/],
  ['Failed', /^\s*Failed/i],
  ['لازم', /^\s*لازم/],
  ['غير متاح', /^\s*غير متاح/],
];
const WRAPPERS = new Set(['nvToolFail', 'nvToolDegraded', 'nvToolRes', 'nvToolOk', 'nvToolNeutral']);

function scan(src) {
  const STRINGS = lexStrings(src);
  const FUNCS = functions(src);
  const REACH = reachableFrom(src, FUNCS, ['runTool', 'runToolCore', 'runToolCoreBody', 'runToolInner']);
  const RANGES = new Map();
  for (const f of FUNCS) { if (!RANGES.has(f.name)) RANGES.set(f.name, returnRanges(src, f)); }
  const hits = [];
  for (const s of STRINGS) {
    const m = MARKERS.find(([, re]) => re.test(s.value));
    if (!m) continue;
    const fn = fnAt(src, FUNCS, s.start);
    if (!fn || !REACH.has(fn.name)) continue;
    const rr = RANGES.get(fn.name) || [];
    if (!rr.some(([a, b]) => s.start >= a && s.start <= b)) continue;
    hits.push({
      marker: m[0], line: src.slice(0, s.start).split('\n').length, fn: fn.name,
      wrapped: enclosingCall(src, s.start).some((c) => WRAPPERS.has(c)),
      text: s.value.replace(/\s+/g, ' ').slice(0, 45),
    });
  }
  return hits;
}

const HITS = scan(page);
const OPEN = HITS.filter((h) => !h.wrapped);

test('كل جملة فشل في مسار الأداة جوه غلاف أو مصنّفة', () => {
  const unclassified = OPEN.filter((h) => !ALLOW.some((a) => a.fn === h.fn && h.text.startsWith(a.text)));
  assert.deepEqual(
    unclassified.map((h) => h.line + ' ' + h.fn + ' «' + h.text + '»'),
    [],
    'جمل فشل خام برّه أي غلاف — لفّها في nvToolFail/nvToolOk أو صنّفها بسبب'
  );
});

test('مفيش مدخل ميت في التصنيف', () => {
  const dead = ALLOW.filter((a) => !OPEN.some((h) => h.fn === a.fn && h.text.startsWith(a.text)));
  assert.deepEqual(dead.map((a) => a.fn + ' «' + a.text + '»'), [], 'التصنيف فيه مدخل مش بيطابق نص موجود');
});

test('الغلاف هو الأغلبية، والتصنيف أقلية مبرَّرة', () => {
  assert.ok(HITS.length >= 140, 'عدد الجمل المفحوصة قل بشكل غريب: ' + HITS.length);
  assert.ok(OPEN.length <= 62, 'الخام زاد: ' + OPEN.length);
  assert.ok(HITS.length - OPEN.length >= 96, 'المغلّف قل: ' + (HITS.length - OPEN.length));
});

test('runTool: مخرج واحد بس — كل أداة بتعدّي على nvToolNorm', () => {
  const body = grab(page, 'runTool');
  const rets = body.match(/\breturn\b/g) || [];
  assert.equal(rets.length, 1, 'runTool فيه أكتر من return: ' + rets.length);
  /* ٢٧ ديسمبر: الحكم إن المخرج بيمرّ على nvToolNorm — مش إن الوسيط اسمه _r حرفيًا.
     (اتغيّر لـnvToolNorm(nvToolClassify(name,_r)) عشان تصنيف الأدوات بالاسم، والغلاف لسه هو المخرج الوحيد.) */
  assert.ok(/return nvToolNorm\(/.test(body), 'المخرج مش مغلّف بـnvToolNorm');
});

test('الغلاف بيفضل غلاف بعد JSON.stringify', () => {
  const codes = page.indexOf('var NV_TOOL_CODES=');
  const stop = page.indexOf('function nvToolOutcomeOf(');
  assert.ok(codes > 0 && stop > codes);
  const seg = page.slice(codes, stop);
  const sb = { String, Object, JSON, Error };
  vm.createContext(sb);
  vm.runInContext(seg + '\nglobalThis.__f=nvToolFail;globalThis.__o=nvToolOk;globalThis.__n=nvToolNorm;', sb);
  const j = JSON.parse(JSON.stringify(sb.__f('tool_error', 'مفيش حاجة')));
  assert.equal(j.ok, false);
  assert.equal(j.code, 'tool_error');
  assert.equal(j.text, 'مفيش حاجة');
  assert.equal(JSON.parse(JSON.stringify(sb.__o('تمام'))).ok, true);
  assert.equal(sb.__n({ ok: false, code: 'timeout', text: 'خد وقت' }).code, 'timeout');
  assert.equal(sb.__n({ a: 1 }).text, '{"a":1}', 'كائن عادي لازم يتحوّل JSON مش [object Object]');
  /* ٢٧ ديسمبر (بوابة): النص الخام مش نجاح — محايد بكود raw_text. */
  const raw = sb.__n('نص حر');
  assert.equal(raw.ok, false, 'النص الخام اتحوّل نجاح');
  assert.equal(raw.code, 'raw_text', 'النص الخام مش بكود raw_text');
});

test('bad_args موجود في مجموعة الأكواد', () => {
  const at = page.indexOf('var NV_TOOL_CODES=');
  const line = page.slice(at, at + 300);
  for (const c of ['ok', 'missing_bridge', 'no_bridge', 'tool_error', 'timeout', 'not_found', 'denied', 'degraded', 'bad_args', 'raw_text']) {
    assert.ok(line.indexOf(c + ':1') > 0, 'الكود ' + c + ' مش موجود');
  }
});

test('الحكم على الغلاف مش على نص', () => {
  assert.ok(!/failCap\([^)]*JSON\.stringify/.test(page), 'failCap بيتغذى بنص مش غلاف');
  assert.ok(/failCap\(calls\[ci\]\.functionCall\.name,resps\[resps\.length-1\]\.__env\)/.test(page), 'failCap مش واخد الغلاف');
  assert.ok(/failCap\(tc\.function\.name,_envO\)/.test(page), 'failCap في مسار OAI مش واخد الغلاف');
});
