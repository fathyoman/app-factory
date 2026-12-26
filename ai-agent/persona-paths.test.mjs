/* Test: مفيش نداء للموديل بيفوت personaLead().
 *
 * السبب (٢٦ ديسمبر): v136 عدّت تصليح «خمس مسارات»، لكن التصليح كان بيستبدل personaName()
 * بـpersonaLead(). ومسارين ماكانوش بينادوا personaName أصلًا — كانوا بيبعتوا نص حرفي:
 *   nvCatProve      → «أنت نوفا على موبايل فتحي…»            (اتكشف في v137)
 *   nvBrainProbe    → «أنت مساعد على الموبايل…»               (اتكشف في v138)
 * فالقاعدة هنا مش «مفيش نص حرفي» بس، دي: أي نداء للموديل لازم يوصل لهوية + خريطة + حالة.
 *
 * المستثنى الوحيد المسموح: محرك JSON للكتب (kind='books') — بيدوّر في الكتب ويرجّع JSON،
 * مش بيكلّم فتحي. كل موقع كتب لازم يكون فوقه سطر العلامة، وإلا التست بيفشل.
 *
 * Run: node --test ai-agent/persona-paths.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');

const BOOKS_MARK = 'books: محرك JSON للكتب';
const OK = /personaLead|GL_SYS|nvLocalSys/;

/* نص الحجة الأولى بعد اسم الدالة/النوع، تقريبي: لحد أول فاصلة. */
function argAt(idx) {
  const rest = html.slice(idx);
  return rest.split(',')[0].trim();
}

/* المتغير ممكن يكون باراميتر بيتعدّى زي ما هو (زي localAnswer(lsys,…)) — وقتها الفحص
   الحقيقي هو على مواضع النداء نفسها، وهي موجودة في sites() وبتتفحص لوحدها. */
function isParam(name, idx) {
  const re = /function\s+([A-Za-z_$][\w$]*)\s*\(([^)]*)\)/g;
  let last = null;
  let m;
  while ((m = re.exec(html)) && m.index < idx) last = m;
  if (!last) return false;
  return last[2].split(',').map((x) => x.trim()).includes(name);
}

/* لو الحجة متغير، بنجيب آخر إسناد ليه قبل الموقع. */
function resolvesToPersona(expr, idx) {
  if (OK.test(expr)) return true;
  const id = expr.match(/^([A-Za-z_$][\w$]*)$/);
  if (!id) return false;
  const name = id[1];
  if (isParam(name, idx)) return true;
  const re = new RegExp('(?:var\\s+|let\\s+|const\\s+)?\\b' + name + '\\s*=', 'g');
  let last = -1;
  let m;
  while ((m = re.exec(html)) && m.index < idx) last = m.index;
  if (last < 0) return false;
  return OK.test(html.slice(last, last + 600));
}

function sites() {
  const out = [];
  let m;
  const re1 = /(?:offlineJob|jobStart)\(\s*'(ask|books)'\s*,\s*/g;
  while ((m = re1.exec(html))) {
    out.push({ line: html.slice(0, m.index).split('\n').length, idx: m.index + m[0].length, kind: m[1], arg: argAt(m.index + m[0].length), before: html.slice(Math.max(0, m.index - 220), m.index) });
  }
  const re2 = /localAnswer\(\s*/g;
  while ((m = re2.exec(html))) {
    out.push({ line: html.slice(0, m.index).split('\n').length, idx: m.index + m[0].length, kind: 'ask', arg: argAt(m.index + m[0].length), before: html.slice(Math.max(0, m.index - 220), m.index) });
  }
  /* nvAsk بيبعت contents بس — مفيش system خالص، فالهوية لازم تكون في نفس النص (nvPlanUI، v138). */
  const re3 = /(?<!function )nvAsk\(\s*/g;  /* تعريف الدالة نفسه مش نداء */
  while ((m = re3.exec(html))) {
    out.push({ line: html.slice(0, m.index).split('\n').length, idx: m.index + m[0].length, kind: 'ask', arg: argAt(m.index + m[0].length), before: html.slice(Math.max(0, m.index - 220), m.index) });
  }
  return out;
}

test('كل نداء للموديل بيعدي على personaLead', () => {
  const bad = [];
  for (const s of sites()) {
    if (s.kind === 'books') continue;
    if (s.arg.startsWith("'") || s.arg.startsWith('"') || s.arg.startsWith('`')) {
      bad.push({ line: s.line, why: 'نص حرفي', arg: s.arg.slice(0, 60) });
      continue;
    }
    if (!resolvesToPersona(s.arg, s.idx)) bad.push({ line: s.line, why: 'مش personaLead', arg: s.arg.slice(0, 60) });
  }
  assert.deepEqual(bad, [], JSON.stringify(bad, null, 1));
});

test('كل نداء كتب معلّم بسطر يوضّح إنه محرك JSON', () => {
  const books = sites().filter((s) => s.kind === 'books');
  assert.ok(books.length >= 4, 'عدد مسارات الكتب قل: ' + books.length);
  const missing = books.filter((s) => !s.before.includes(BOOKS_MARK)).map((s) => s.line);
  assert.deepEqual(missing, [], 'مسارات كتب من غير علامة: ' + JSON.stringify(missing));
});

test('nvPlanUI بيبعت personaLead مع التقرير (اتكشف في v138)', () => {
  const i = html.indexOf('async function nvPlanUI(');
  assert.ok(i > 0, 'nvPlanUI مش موجود');
  const body = html.slice(i, i + 1200);
  assert.ok(body.includes("nvAsk(personaLead()"), 'nvPlanUI بيروح للموديل من غير هوية');
});

test('المسارين اللي اتكشفوا (nvCatProve وnvBrainProbe) على personaLead', () => {
  for (const name of ['nvCatProve', 'nvBrainProbe']) {
    const i = html.indexOf('function ' + name + '(');
    assert.ok(i > 0, name + ' مش موجود');
    const body = html.slice(i, i + 1400);
    assert.ok(body.includes('personaLead()'), name + ' رجع لبرومبت حرفي');
  }
});

test('نداءات السحابة اللي بتبعتها system prompt بتوصل من personaLead أو GL_SYS', () => {
  const bad = [];
  const re = /system_?[Ii]nstruction:\s*\{\s*parts:\s*\[\s*\{\s*text:\s*([A-Za-z_$][\w$]*|personaLead\(\))/g;
  let m;
  while ((m = re.exec(html))) {
    const expr = m[1];
    const ok = expr === 'personaLead()' ? true : resolvesToPersona(expr, m.index);
    if (!ok) bad.push({ line: html.slice(0, m.index).split('\n').length, expr });
  }
  assert.deepEqual(bad, [], JSON.stringify(bad));
});
