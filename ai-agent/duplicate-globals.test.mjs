/* تست الأسماء العامة المكرّرة (٢٧ ديسمبر)
 * الحكم: أي دالة معرّفة مرتين في نطاق عام لازم تكون **متطابقة بايت ببايت**، والأسماء المكرّرة
 * نفسها لازم تكون القايمة المعروفة بالظبط — أي اسم جديد مكرّر = الاختبار بيفشل ويسمّيه.
 * السبب: النسخة اللي بتكسب هي الأخيرة، فنسخة قديمة مختلفة بتدفن الجديدة في صمت.
 * الحذف ممنوع دلوقت لأن تستات بتستخرج الدوال بمكانها في الملف (٥ تستات وقعت لما اتشالت).
 * Run: node --test ai-agent/duplicate-globals.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

/* القايمة اللي اتقاست على ٢٧ ديسمبر: ٤٣ اسم، ٤٣ زوج، صفر مختلف.
   الاسم الجديد هنا لازم يكون مقصود — مش نتيجة نسخ ولصق. */
const KNOWN = [
  'closeForge', 'closeTool', 'confirmCard', 'dryOn', 'forgeRow', 'gateBroken', 'gateKind',
  'gateNote', 'gateRestore', 'gateSnap', 'ledgerKey', 'novaY', 'nvAdhanNative', 'nvAdhanTimes',
  'nvBackupLs', 'nvBackupPayload', 'nvCallRowsText', 'nvComposeLocalNames', 'nvComposeRunLocal',
  'nvComposeToolPage', 'nvComposeToolRunFromPage', 'nvDefineToolLocal', 'nvEffectDescribe',
  'nvNoteB64', 'nvNotePcm16', 'nvOpenComposeTool', 'nvPhoneDigits', 'nvPhotoBubble', 'nvPickedFile',
  'nvPrayAskLocation', 'nvPrayFmt', 'nvPrayNext', 'nvRestoreLs', 'nvShotWait', 'nvVoiceBubble',
  'openForge', 'openTool', 'planFor', 'profileBlock', 'renderForge', 'taskReset', 'thinkReset',
  'toolDeleteCurrent',
];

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

/* بنمسح كل بلوك سكريبت لوحده: الحالة (نص/تعليق/عمق) بتبدأ من الأول في كل بلوك،
   فمفيش انزياح من بلوك لبلوك يخلي الماسح أعمى في آخر الملف. */
const blocks = [...page.matchAll(/<script(?![^>]*src=)[^>]*>([\s\S]*?)<\/script>/g)].map((m) => m[1]);
const decls = blocks.flatMap((b) => topLevelFunctions(b));
const byName = new Map();
for (const d of decls) {
  if (!byName.has(d.name)) byName.set(d.name, []);
  byName.get(d.name).push(d.body);
}
const dups = [...byName.entries()].filter(([, v]) => v.length > 1);

test('الماسح شايف الدوال فعلًا (مش صفر)', () => {
  assert.ok(decls.length > 500, 'الماسح طلّع ' + decls.length + ' دالة بس — القناع مكسور');
  assert.ok(dups.length > 0, 'مفيش أسماء مكرّرة خالص — الماسح مش شايف الحقيقة');
});

test('كل زوج مكرّر متطابق بايت ببايت', () => {
  const differ = dups.filter(([, v]) => new Set(v).size > 1).map(([k]) => k);
  assert.deepEqual(differ, [], 'أسماء مكرّرة بأجسام مختلفة (النسخة الأخيرة بتدفن التانية): ' + differ.join(', '));
});

test('مفيش اسم عام مكرّر جديد بره القايمة المعروفة', () => {
  const fresh = dups.map(([k]) => k).filter((k) => !KNOWN.includes(k)).sort();
  assert.deepEqual(fresh, [], 'أسماء مكرّرة جديدة: ' + fresh.join(', ') + ' — ادمجها أو شيل النسخة الميتة، ماتسيبش نسختين');
});

test('القايمة المعروفة كلها لسه موجودة (مفيش زوج اتشال في صمت)', () => {
  const now = new Set(dups.map(([k]) => k));
  const gone = KNOWN.filter((k) => !now.has(k)).sort();
  assert.deepEqual(gone, [], 'أزواج كانت معروفة واختفت: ' + gone.join(', ') + ' — لو ده مقصود، حدّث القايمة وقل ليه');
});
