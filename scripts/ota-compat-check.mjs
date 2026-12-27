#!/usr/bin/env node
/* فحص توافق الحزمة مع الأجيال اللي على أجهزة الناس.
 *
 * السبب (٢٧ ديسمبر، P0): الحزمة بتتفحص على الجهاز بكود `nvBundleCheck` **بتاع النسخة اللي
 * شغالة عنده**، مش بكودنا الجديد. فحزمة سليمة بكودنا كانت بتترفض عنده ست مرات، وفحصنا الداخلي
 * كان بيعدّيها لأن `inline-js.mjs` بيتخطى بلوك `application/json` بصمت.
 *
 * فالفحص ده بياخد `nvBundleCheck` و`nvScriptBlocks` (وكل اللي بيعتمدوا عليه) **من صفحات
 * الأجيال المنشورة نفسها**، ويشغّلهم على الصفحة الجديدة. أي جيل يرفض = البناء يفشل، مش تحذير.
 *
 * الاستخدام:
 *   node scripts/ota-compat-check.mjs --built out/nova-web.html \
 *     --ref v161=/tmp/ref-v161.html --ref v164=/tmp/ref-v164.html [--empty]
 */
import fs from 'node:fs';
import vm from 'node:vm';

const args = process.argv.slice(2);
let built = null;
const refs = [];
let withEmpty = false;
for (let i = 0; i < args.length; i++) {
  if (args[i] === '--built') { built = args[++i]; }
  else if (args[i] === '--ref') {
    const v = args[++i];
    const at = String(v).indexOf('=');
    refs.push({ name: String(v).slice(0, at), path: String(v).slice(at + 1) });
  } else if (args[i] === '--empty') { withEmpty = true; }
}

if (!built) { console.error('FATAL: --built مطلوب'); process.exit(2); }
if (!refs.length && !withEmpty) { console.error('FATAL: مفيش أي أساس للفحص (--ref أو --empty)'); process.exit(2); }

/* ماسح بيفهم نصوص وتعليقات وتعبيرات نمطية — مطابقة أقواس على النص الخام بتغلط فيهم. */
function braceEnd(src, openAt) {
  let depth = 0;
  let i = openAt;
  let prev = '';
  const n = src.length;
  while (i < n) {
    const c = src[i];
    if (c === '/' && src[i + 1] === '/') { i = src.indexOf('\n', i); if (i < 0) { return -1; } continue; }
    if (c === '/' && src[i + 1] === '*') { const e = src.indexOf('*/', i + 2); if (e < 0) { return -1; } i = e + 2; continue; }
    if (c === "'" || c === '"' || c === '`') {
      const q = c;
      i++;
      while (i < n) {
        if (src[i] === '\\') { i += 2; continue; }
        if (src[i] === q) { i++; break; }
        i++;
      }
      prev = q;
      continue;
    }
    if (c === '/' && /[(,=:[!&|?{};+\-*%~^<>]|^$|return$/.test(prev)) {
      i++;
      let cls = false;
      while (i < n) {
        if (src[i] === '\\') { i += 2; continue; }
        if (src[i] === '[') { cls = true; }
        else if (src[i] === ']') { cls = false; }
        else if (src[i] === '/' && !cls) { i++; break; }
        else if (src[i] === '\n') { break; }
        i++;
      }
      prev = '/';
      continue;
    }
    if (c === '{') { depth++; }
    else if (c === '}') { depth--; if (depth === 0) { return i + 1; } }
    if (!/\s/.test(c)) { prev = c; }
    i++;
  }
  return -1;
}
function extractFn(src, name) {
  const at = src.indexOf('function ' + name + '(');
  if (at < 0) { return null; }
  const open = src.indexOf('{', at);
  if (open < 0) { return null; }
  const end = braceEnd(src, open);
  return end < 0 ? null : src.slice(at, end);
}

/* تصريح متغيّر ثابت بالاسم (زي NV_REQUIRED_SYMBOLS): من `var NAME` لحد `;` عند عمق صفر. */
function extractDecl(src, name) {
  const m = new RegExp('(?:^|[\\n;])\\s*(?:var|const|let)\\s+' + name + '\\s*=').exec(src);
  if (!m) { return null; }
  const start = m.index + m[0].indexOf('var') >= 0 && /var/.test(m[0]) ? m.index + m[0].indexOf('var') : m.index + m[0].search(/const|let/);
  let i = src.indexOf('=', m.index);
  let depth = 0;
  while (i < src.length) {
    const c = src[i];
    if (c === "'" || c === '"' || c === '`') { const q = c; i++; while (i < src.length) { if (src[i] === '\\') { i += 2; continue; } if (src[i] === q) { i++; break; } i++; } continue; }
    if (c === '{' || c === '[' || c === '(') { depth++; }
    else if (c === '}' || c === ']' || c === ')') { depth--; }
    else if (c === ';' && depth === 0) { return src.slice(start, i + 1); }
    i++;
  }
  return null;
}

/* الدالة + كل دالة nv* بتستدعيها (مباشرة أو بالتبعية). */
function closure(src, root) {
  const seen = new Set();
  const out = [];
  const queue = [root];
  while (queue.length) {
    const name = queue.shift();
    if (seen.has(name)) { continue; }
    seen.add(name);
    const fn = extractFn(src, name);
    if (!fn) { continue; }
    out.push(fn);
    for (const m of fn.matchAll(/\bnv[A-Za-z0-9_]+/g)) {
      if (!seen.has(m[0])) { queue.push(m[0]); }
    }
    /* الثوابت الكبيرة اللي الدالة بتقراها (NV_...) مش دوال، فبتتاخد كتصريح. */
    for (const m of fn.matchAll(/\bNV_[A-Z0-9_]+\b/g)) {
      if (seen.has('decl:' + m[0])) { continue; }
      seen.add('decl:' + m[0]);
      const decl = extractDecl(src, m[0]);
      if (decl) { out.push(decl); }
    }
  }
  return out;
}

const page = fs.readFileSync(built, 'utf8');
/* الأساس = صفحة الجيل نفسه (اللي شغالة على الجهاز). و--empty بيضيف أسوأ حالة: نفس الفاحص
   بس من غير أي أساس يتقارن بيه. */
const cases = [];
for (const r of refs) {
  const html = fs.readFileSync(r.path, 'utf8');
  cases.push({ name: r.name, checker: html, base: html });
  if (withEmpty) { cases.push({ name: r.name + ' / أساس فاضي', checker: html, base: '' }); }
}

let failed = 0;
for (const c of cases) {
  const parts = closure(c.checker, 'nvBundleCheck');
  if (!parts.length) {
    console.error('FATAL: مش لاقي nvBundleCheck في أساس ' + c.name);
    failed++;
    continue;
  }
  const ctx = vm.createContext({ console });
  ctx.__page = page;
  ctx.__base = c.base;
  try {
    vm.runInContext(parts.join('\n'), ctx, { timeout: 20000 });
    const res = vm.runInContext('nvBundleCheck(__page, __base)', ctx, { timeout: 60000 });
    const ok = !!(res && res.ok);
    const why = ((res && (res.why || res.bad)) || []).slice(0, 3);
    const warn = ((res && res.warn) || []).length;
    console.log((ok ? 'OK   ' : 'REJECT') + '  أساس ' + c.name + '  why=' + JSON.stringify(why) + '  warn=' + warn);
    if (!ok) { failed++; }
  } catch (e) {
    console.error('FATAL: الفحص بفاحص ' + c.name + ' وقع: ' + ((e && e.message) || e));
    failed++;
  }
}

if (failed) {
  console.error('FATAL: الحزمة مرفوضة على ' + failed + ' من ' + cases.length + ' أساس — مش هتتنشر.');
  process.exit(1);
}
console.log('كل الأساسات قبلت الحزمة (' + cases.length + ' حالة).');
