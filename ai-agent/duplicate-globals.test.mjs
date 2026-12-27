/* تست الأسماء العامة المكرّرة (٢٧ ديسمبر)
 * الحكم: أي اسم معرّف مرتين في النطاق العام (دالة أو var/let/const) لازم يكون **متطابق بايت ببايت**،
 * وعدد الأسماء المكرّرة لازم يساوي سقف **مشدود بالمساواة** — مش «أقل من أو يساوي».
 * السبب: النسخة اللي بتكسب هي الأخيرة، فنسخة قديمة مختلفة بتدفن الجديدة في صمت.
 * السقف اتقاس على main في ٢٧ ديسمبر: ٤٣ دالة + ١٨ متغيّر. المساواة معناها إن أي نزول يفرض
 * تعديل السقف في نفس الكوميت، فالرقم بينزل وميرجعش.
 * Run: node --test ai-agent/duplicate-globals.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

/* السقوف المقاسة على main في ٢٧ ديسمبر — مساواة، مش «<=»:
   لو العدد نزل، السقف ينزل معاه في نفس الكوميت؛ ولو حد زوّد تكرار، التست بيحمر فورًا. */
/* ٢٧ ديسمبر (بعد شيل البلوك المكرّر): الاتنين صفر. قبل التنضيف كانوا ٤٣ دالة + ٢٥ متغيّر.
   الرقم ١٨ اللي كان مكتوب هنا كان غلط: الماسح كان بياخد أول اسم بس من إعلان فيه كذا اسم
   (var A=1, B=2)، فسبع أسماء (NV_RESEARCH_PAGE/DEADLINE, NV_NOTE_SECS/RATE/STORE,
   NV_PICK_WAIT, NV_PICK) ماكانوش بيتحسبوا. الماسح اتصلّح في نفس الكوميت. */
const FUNC_CEILING = 0;
const VAR_CEILING = 0;

/* قناع: كل حرف جوه نص/تعليق/regex بيتعلّم — الأقواس اللي جواه ماتتحسبش في العمق. */
function masked(src) {
  const mask = new Uint8Array(src.length);
  let i = 0, last = '';
  const n = src.length;
  const mark = (a, b) => { for (let k = a; k < b; k++) mask[k] = 1; };
  while (i < n) {
    const c = src[i];
    if (c === '/' && src[i + 1] === '/') {
      const j = src.indexOf('\n', i); const end = j < 0 ? n : j; mark(i, end); i = end; continue;
    }
    if (c === '/' && src[i + 1] === '*') {
      const j = src.indexOf('*/', i + 2); const end = j < 0 ? n : j + 2; mark(i, end); i = end; continue;
    }
    if (c === '/') {
      const regexOk = !last || '(,=:[!&|?{};+-*%~^<>'.includes(last);
      if (regexOk) {
        let j = i + 1, cls = false;
        while (j < n) {
          const d = src[j];
          if (d === '\\') { j += 2; continue; }
          if (d === '[') cls = true;
          else if (d === ']') cls = false;
          else if (d === '/' && !cls) break;
          else if (d === '\n') break;
          j++;
        }
        mark(i, j + 1); i = j + 1; last = '/'; continue;
      }
    }
    if (c === "'" || c === '"' || c === '`') {
      let j = i + 1;
      while (j < n) {
        if (src[j] === '\\') { j += 2; continue; }
        if (src[j] === c) break;
        j++;
      }
      mark(i, j + 1); i = j + 1; last = c; continue;
    }
    if (!/\s/.test(c)) last = c;
    i++;
  }
  return mask;
}

/* الدوال على السطح الأعلى بس (العمق صفر) — الدوال جوه دالة مش أسماء عامة. */
function topLevelFunctions(src) {
  const mask = masked(src);
  const out = [];
  let depth = 0, i = 0;
  const n = src.length;
  while (i < n) {
    if (!mask[i]) {
      const c = src[i];
      if (c === '{') { depth++; i++; continue; }
      if (c === '}') { depth = Math.max(0, depth - 1); i++; continue; }
      if (depth === 0) {
        const m = /^(?:async\s+)?function\s+([A-Za-z_$][\w$]*)\s*\(/.exec(src.slice(i, i + 200));
        if (m) {
          const name = m[1];
          let j = i + m[0].length - 1, pd = 0;
          while (j < n) {
            if (!mask[j]) {
              if (src[j] === '(') pd++;
              else if (src[j] === ')') { pd--; if (pd === 0) break; }
            }
            j++;
          }
          const k = src.indexOf('{', j);
          let d = 0, e = k;
          while (e < n) {
            if (!mask[e]) {
              if (src[e] === '{') d++;
              else if (src[e] === '}') { d--; if (d === 0) break; }
            }
            e++;
          }
          out.push({ name, body: src.slice(k, e + 1) });
          i = e + 1;
          continue;
        }
      }
    }
    i++;
  }
  return out;
}

/* أسماء كل المُعرَّفات في إعلان var/let/const واحد — مش أول اسم بس. */
function declaratorNames(src, mask, start, end) {
  const kw = /^(?:var|let|const)\s+/.exec(src.slice(start, end));
  const names = [];
  let i = start + (kw ? kw[0].length : 0), depth = 0, cur = '';
  const flush = () => { const m = /^\s*([A-Za-z_$][\w$]*)/.exec(cur); if (m) names.push(m[1]); cur = ''; };
  for (; i < end; i++) {
    const ch = src[i];
    if (!mask[i]) {
      if ('([{'.includes(ch)) depth++;
      else if (')]}'.includes(ch)) depth--;
      else if (ch === ',' && depth === 0) { flush(); continue; }
    }
    cur += ch;
  }
  flush();
  return names;
}

/* المتغيرات على السطح الأعلى كمان: نفس العمق صفر، ونفس القناع.
   الجسم هنا = من الاسم لحد الفاصلة المنقوطة على العمق صفر، عشان المقارنة تبقى بايت ببايت. */
function topLevelVars(src) {
  const mask = masked(src);
  const out = [];
  let depth = 0, i = 0;
  const n = src.length;
  while (i < n) {
    if (!mask[i]) {
      const c = src[i];
      if (c === '{') { depth++; i++; continue; }
      if (c === '}') { depth = Math.max(0, depth - 1); i++; continue; }
      if (depth === 0) {
        const m = /^(?:var|let|const)\s+/.exec(src.slice(i, i + 20));
        if (m) {
          let d = 0, e = i + m[0].length;
          while (e < n) {
            if (!mask[e]) {
              const ch = src[e];
              if (ch === '{' || ch === '(' || ch === '[') d++;
              else if (ch === '}' || ch === ')' || ch === ']') d--;
              else if (ch === ';' && d === 0) break;
            }
            e++;
          }
          /* إعلان واحد ممكن يحمل كذا اسم (var A=1, B=2, C): كلهم أسماء عامة، وكلهم نفس الجسم. */
          const body = src.slice(i, e + 1);
          for (const name of declaratorNames(src, mask, i, e)) out.push({ name, body });
          i = e + 1;
          continue;
        }
      }
    }
    i++;
  }
  return out;
}

/* بنمسح كل بلوك سكريبت لوحده: الحالة (نص/تعليق/عمق) بتبدأ من الأول في كل بلوك،
   فمفيش انزياح من بلوك لبلوك يخلي الماسح أعمى في آخر الملف. */
const blocks = [...page.matchAll(/<script(?![^>]*src=)[^>]*>([\s\S]*?)<\/script>/g)].map((m) => m[1]);
const decls = blocks.flatMap((b) => topLevelFunctions(b));
const varDecls = blocks.flatMap((b) => topLevelVars(b));

function groupByName(list) {
  const by = new Map();
  for (const d of list) {
    if (!by.has(d.name)) by.set(d.name, []);
    by.get(d.name).push(d.body);
  }
  return by;
}

const funcByName = groupByName(decls);
const varByName = groupByName(varDecls);
const dups = [...funcByName.entries()].filter(([, v]) => v.length > 1);
const varDups = [...varByName.entries()].filter(([, v]) => v.length > 1);

test('الماسح شايف الدوال والمتغيرات فعلًا (مش صفر)', () => {
  assert.ok(decls.length > 500, 'الماسح طلّع ' + decls.length + ' دالة بس — القناع مكسور');
  assert.ok(varDecls.length > 100, 'الماسح طلّع ' + varDecls.length + ' متغيّر بس — القناع مكسور');
  /* بعد التنضيف مفيش تكرار، فالحارس لازم يثبت نفسه على حالة مزروعة — وإلا بيبقى أعمى وبيقعد أخضر. */
  const probe = 'var a=1;\nvar b=2, c=3;\nfunction f(){}\nvar a=4;\nfunction f(){}\nvar d=5, b=6;\n';
  const fns = topLevelFunctions(probe).map((d) => d.name);
  const vs = topLevelVars(probe).map((d) => d.name);
  const dupF = [...new Set(fns.filter((n, i) => fns.indexOf(n) !== i))].sort();
  const dupV = [...new Set(vs.filter((n, i) => vs.indexOf(n) !== i))].sort();
  assert.deepEqual(dupF, ['f'], 'ماسح الدوال ما شافش التكرار المزروع');
  assert.deepEqual(dupV, ['a', 'b'], 'ماسح المتغيرات ما شافش التكرار المزروع (ولا اسم تاني في نفس الإعلان)');
});

test('كل زوج دالة مكرّر متطابق بايت ببايت', () => {
  const differ = dups.filter(([, v]) => new Set(v).size > 1).map(([k]) => k);
  assert.deepEqual(differ, [], 'دوال مكرّرة بأجسام مختلفة (النسخة الأخيرة بتدفن التانية): ' + differ.join(', '));
});

test('كل متغيّر عام مكرّر متطابق بايت ببايت', () => {
  const differ = varDups.filter(([, v]) => new Set(v).size > 1).map(([k]) => k);
  assert.deepEqual(differ, [], 'متغيرات مكرّرة بقيم مختلفة: ' + differ.join(', '));
});

test('عدد الدوال المكرّرة = السقف بالظبط (والسقف بينزل مع العدد)', () => {
  assert.equal(dups.length, FUNC_CEILING,
    'عدد الدوال المكرّرة بقى ' + dups.length + ' والسقف ' + FUNC_CEILING +
    ' — نزّل السقف مع العدد في نفس الكوميت، وماتزوّدوش أبدًا: ' + dups.map(([k]) => k).sort().join(', '));
  assert.equal(FUNC_CEILING, 0, 'السقف مش صفر — التنضيف اترجع');
});

test('عدد المتغيرات المكرّرة = السقف بالظبط (والسقف بينزل مع العدد)', () => {
  assert.equal(varDups.length, VAR_CEILING,
    'عدد المتغيرات المكرّرة بقى ' + varDups.length + ' والسقف ' + VAR_CEILING +
    ' — نزّل السقف مع العدد في نفس الكوميت، وماتزوّدوش أبدًا: ' + varDups.map(([k]) => k).sort().join(', '));
  assert.equal(VAR_CEILING, 0, 'السقف مش صفر — التنضيف اترجع');
});
