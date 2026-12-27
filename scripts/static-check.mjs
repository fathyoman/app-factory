#!/usr/bin/env node
/**
 * فحص ثابت قبل أي دفع: بيمسك الحاجات اللي الكومبايلر والـCI بيمسكوها بعد ما الدفعة تطلع.
 *
 * السبب (٢٧ ديسمبر): أربع مرات في يوم واحد، شجرة مابتكومپايالش أو كود مش موصول، وأنا ببعت SHA
 * على أساس إن دوال خالصة عدّت على kotlinc. الملف ده بيشوف اللي kotlinc المحلي مش شايفه:
 *  ١) اسم مستخدم في localbrain/ مالوش تعريف في app/src/main.
 *  ٢) نداء دالة بعدد وسائط مختلف عن تعريفها.
 *  ٣) ملف في localbrain/ مالوش مستدعي برّه ملفه.
 * الاستخدام: node scripts/static-check.mjs [root]
 */
import { readFileSync, existsSync, readdirSync } from 'node:fs';
import { join } from 'node:path';

const ROOT = process.argv[2] || '.';
/* قايمة جرد للكود الميت الموجود من قبل — بالاسم وبسبب. أي ملف جديد مش فيها. */
let ALLOW = { files: [] };
try { ALLOW = JSON.parse(readFileSync(join(ROOT, 'scripts/static-allow.json'), 'utf8')); } catch (_) {}
const MAIN = join(ROOT, 'app/src/main/java');
const LB = join(MAIN, 'com/builder/htmlapp/localbrain');

function walk(dir) {
  if (!existsSync(dir)) return [];
  const out = [];
  for (const e of readdirSync(dir, { withFileTypes: true })) {
    const p = join(dir, e.name);
    if (e.isDirectory()) out.push(...walk(p));
    else if (e.name.endsWith('.kt') || e.name.endsWith('.java')) out.push(p);
  }
  return out;
}

const mainFiles = walk(MAIN);
const sources = mainFiles.map((f) => ({ f, text: readFileSync(f, 'utf8') }));
const problems = [];

/* تنظيف: الكومنتات والنصوص مش كود — أسماء جواها مش إشارات. */
function strip(text) {
  return text
    .replace(/\/\*[\s\S]*?\*\//g, ' ')
    .replace(/\/\/[^\n]*/g, ' ')
    .replace(/"""[\s\S]*?"""/g, '""')
    .replace(/"(?:\\.|[^"\\])*"/g, '""')
    .replace(/'(?:\\.|[^'\\])*'/g, "''");
}

/* أدوات تحليل: أقواس متوازنة، وتقسيم على مستوى الصفر. */
function inside(text, openIdx) {
  let depth = 0;
  for (let i = openIdx; i < text.length; i++) {
    if (text[i] === '(') depth++;
    else if (text[i] === ')') { depth--; if (!depth) return text.slice(openIdx + 1, i); }
  }
  return null;
}
function topLevel(s) {
  const out = [];
  let depth = 0, cur = '';
  for (const ch of s) {
    if ('([{'.includes(ch)) depth++;
    else if (')]}'.includes(ch)) depth--;
    if (ch === ',' && depth === 0) { out.push(cur); cur = ''; } else cur += ch;
  }
  if (cur.trim()) out.push(cur);
  return out.map((x) => x.trim()).filter(Boolean);
}

/* القايمة بصيغة {name, since, why} — أو نص قديم. بنقرا الاتنين، وبنطبع كل بند في كل run. */
const allowEntries = (ALLOW.files || []).map((e) => (typeof e === 'string' ? { name: e, since: '', why: '' } : e));
const allowNames = allowEntries.map((e) => e.name);

const clean = sources.map(({ f, text }) => ({ f, text: strip(text) }));

/* ١) كل اسم كبير مستخدم في localbrain لازم يكون معرّف في المشروع أو مستورد. */
const defined = new Set();
const imported = new Set();
/* التعريفات والاستيراد من النص الخام: لو التنظيف أكل سطر، ما يخلّيش اسم حقيقي يبان مجهول. */
for (const { text } of sources) {
  for (const m of text.matchAll(/\b(?:object|class|enum class|interface)\s+([A-Za-z_][\w]*)/g)) defined.add(m[1]);
  for (const m of text.matchAll(/\btypealias\s+([A-Za-z_][\w]*)/g)) defined.add(m[1]);
  for (const m of text.matchAll(/^\s*import\s+(?:static\s+)?([\w.]+?)(?:\.\*)?(?:\s+as\s+(\w+))?\s*$/gm)) {
    const last = m[2] || m[1].split('.').pop();
    if (last) imported.add(last);
  }
}
const STDLIB = new Set(['String', 'Long', 'Int', 'Boolean', 'Double', 'Float', 'Byte', 'Short', 'Char',
  'File', 'List', 'Map', 'Set', 'ByteArray', 'IntArray', 'LongArray', 'FloatArray', 'DoubleArray',
  'ArrayList', 'HashMap', 'HashSet', 'Triple', 'Pair', 'Regex', 'Charsets', 'System', 'Math',
  'Exception', 'Throwable', 'StringBuilder', 'Thread', 'Runnable', 'Unit', 'Any', 'Runtime',
  'IllegalStateException', 'IllegalArgumentException', 'NullPointerException', 'IOException',
  'RandomAccessFile', 'MessageDigest', 'JSONObject', 'JSONArray', 'URL', 'URI', 'UUID', 'Locale',
  'Collections', 'Arrays', 'Objects', 'Comparator', 'StringBuilder', 'StringBuffer']);
const isConst = (n) => /^[A-Z][A-Z0-9_]*$/.test(n);

const lbSources = clean.filter(({ f }) => f.startsWith(LB));
const used = new Map();
for (const { f, text } of lbSources) {
  for (const m of text.matchAll(/(?:^|[^\w.])([A-Z][A-Za-z0-9_]{2,})\s*(?:\.|\()/gm)) {
    const name = m[1];
    if (defined.has(name) || imported.has(name) || STDLIB.has(name) || isConst(name)) continue;
    if (m[0].trimStart().startsWith('@')) continue;
    if (!used.has(name)) used.set(name, []);
    used.get(name).push(f.replace(ROOT + '/', ''));
  }
}
for (const [name, where] of used) {
  problems.push(`اسم مستخدم بلا تعريف: ${name} (في ${[...new Set(where)].slice(0, 3).join(', ')})`);
}

/* ٢) عدد الوسائط: مفتاح بالكائن/الكلاس اللي فيه الدالة، ومدى من الأقل (بدون اللي له قيمة افتراضية)
   للأقصى — عشان البراميترات الافتراضية والكتابة على كذا سطر ما يعملوش إشارات كدب. */
const arity = new Map();
for (const { text } of clean) {
  for (const m of text.matchAll(/\b(?:object|class|enum class)\s+([A-Za-z_][\w]*)/g)) {
    /* آخر تعريف كائن/كلاس قبل الدالة هو صاحبها */
    let cursor = m.index + m[0].length;
    const next = /\b(?:object|class|enum class)\s+[A-Za-z_][\w]*/g;
    next.lastIndex = cursor;
    const stop = next.exec(text);
    const endAt = stop ? stop.index : text.length;
    const body = text.slice(cursor, endAt);
    const owner = m[1];
    for (const fn of body.matchAll(/\bfun\s+(?:<[^>]*>\s*)?([A-Za-z_][\w]*)\s*\(/g)) {
      const open = cursor + fn.index + fn[0].length - 1;
      const params = inside(text, open);
      if (params === null) continue;
      const list = topLevel(params).filter((x) => x.includes(':'));
      const required = list.filter((x) => !x.includes('=')).length;
      const key = owner + '.' + fn[1];
      const cur = arity.get(key) || { min: 0, max: 0 };
      arity.set(key, { min: Math.min(cur.min || 99, required), max: Math.max(cur.max, list.length) });
    }
    cursor = endAt;
  }
}
for (const { f, text } of lbSources) {
  for (const m of text.matchAll(/(?:^|[^\w.])([A-Z][\w]*)\.([a-z][\w]*)\s*\(/g)) {
    const key = m[1] + '.' + m[2];
    if (!arity.has(key)) continue;
    const open = m.index + m[0].length - 1;
    const args = inside(text, open);
    if (args === null) continue;
    const count = topLevel(args).length;
    const { min, max } = arity.get(key);
    if (count < min || count > max) {
      problems.push(`وسائط غلط: ${key} معرّفة بـ${min === max ? min : min + '..' + max} وبتتنادى بـ${count} (${f.replace(ROOT + '/', '')})`);
    }
  }
}

/* ٣) ملف في localbrain مالوش مستدعي برّه */
for (const { f, text } of lbSources) {
  const names = [...text.matchAll(/\b(?:object|class|enum class|interface)\s+([A-Za-z_][\w]*)/g)].map((m) => m[1]);
  if (!names.length) continue;
  const referenced = names.some((n) => {
    const re = new RegExp('(^|[^\\w])' + n + '\\b');
    return sources.some(({ f: g, text: t }) => g !== f && re.test(t));
  });
  if (!referenced && !allowNames.includes(f.split('/').pop())) problems.push(`ملف بلا مستدعي: ${f.replace(ROOT + '/', '')} (${names[0]})`);
}

/* الاستثناء لازم يبان: سطر لكل بند مسموح، في كل run — مش مخفي في ملف. */
for (const e of allowEntries) {
  console.log('مسموح: ' + e.name + (e.since ? ' (منذ ' + e.since + ')' : '') + (e.why ? ' — ' + e.why : ''));
}

if (problems.length) {
  console.error('فحص ثابت: ' + problems.length + ' مشكلة');
  for (const p of problems) console.error('  ✗ ' + p);
  process.exit(1);
}
console.log('فحص ثابت: تمام — ' + lbSources.length + ' ملف في localbrain، مفيش اسم بلا تعريف ولا وسائط غلط');
