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

/* ٣١ ديسمبر (فا على ١٤٤٩): المسار المحلي بقى له برومبت مختصر بالعمد — شخصية ٤ سطور + ٥ أدوات
   + دور واحد — عشان أول رد محلي يخلص قبل المهلة. السحابي لسه لازم يعدّي على personaLead.
   الفحص بقى: كل نداء إما personaLead (سحابي) أو البرومبت المحلي المختصر، ومفيش حاجة تالتة. */
function resolvesToShort(arg, idx) {
  const name = arg.trim().split(/[^A-Za-z0-9_$]/)[0];
  if (!name) return false;
  if (arg.includes('nvLocalShortSys(') || arg.includes('nvLocalShortLead(')) return true;
  const decl = new RegExp('(?:var|let|const)\\s+' + name + '\\s*=');
  const m = decl.exec(html.slice(Math.max(0, idx - 4000), idx));
  if (!m) return false;
  const tail = html.slice(Math.max(0, idx - 4000) + m.index, idx);
  return tail.includes('nvLocalShortSys(') || tail.includes('nvLocalShortLead(');
}

test('كل نداء للموديل بيعدي على personaLead أو على البرومبت المحلي المختصر', () => {
  const bad = [];
  for (const s of sites()) {
    if (s.kind === 'books') continue;
    if (s.arg.startsWith("'") || s.arg.startsWith('"') || s.arg.startsWith('`')) {
      bad.push({ line: s.line, why: 'نص حرفي', arg: s.arg.slice(0, 60) });
      continue;
    }
    if (resolvesToPersona(s.arg, s.idx)) continue;
    if (resolvesToShort(s.arg, s.idx)) continue;
    bad.push({ line: s.line, why: 'مش personaLead ولا البرومبت المختصر', arg: s.arg.slice(0, 60) });
  }
  assert.deepEqual(bad, [], JSON.stringify(bad, null, 1));
});

test('البرومبت المحلي المختصر: أقل من ٦٠٠ حرف، فيه اسم نوفا وسطر الأدوات', () => {
  const at = html.indexOf('function nvLocalShortLead(');
  assert.ok(at > 0, 'nvLocalShortLead مش موجودة');
  const lead = html.slice(at, html.indexOf('function nvLocalShortTools('));
  assert.ok(lead.includes('إنت نوفا'), 'البرومبت المختصر مافيهوش اسم نوفا');
  const tAt = html.indexOf('function nvLocalShortTools(');
  const tools = html.slice(tAt, html.indexOf('function nvLocalShortSys('));
  assert.ok(tools.includes('{"tool"'), 'سطر الأدوات مش في البرومبت المختصر');
  assert.ok(/slice\(0,5\)/.test(tools), 'سطر الأدوات مش محدود بخمسة');
});

test('مفيش نداء محلي بياخد البرومبت الطويل', () => {
  const long = /offlineJob\(\s*'ask'\s*,\s*(personaLead\(\)|nvLocalSys\()/;
  assert.ok(!long.test(html), 'فيه نداء محلي لسه بياخد personaLead/nvLocalSys الطويل');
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

test('المسارين اللي اتكشفوا (nvCatProve وnvBrainProbe) على البرومبت المحلي المختصر', () => {
  /* ٣١ ديسمبر: الاتنين مسار محلي (فحص ذاتي)، فبياخدوا البرومبت المختصر — مش personaLead الكامل. */
  for (const name of ['nvCatProve', 'nvBrainProbe']) {
    const i = html.indexOf('function ' + name + '(');
    assert.ok(i > 0, name + ' مش موجود');
    const body = html.slice(i, i + 1400);
    assert.ok(body.includes('nvLocalShortLead()'), name + ' رجع لبرومبت حرفي');
    assert.ok(!body.includes('personaLead()'), name + ' لسه بياخد البرومبت الطويل');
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
