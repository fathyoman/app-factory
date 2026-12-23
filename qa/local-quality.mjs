/* مقياس جودة الرد المحلي في نوفا — قبل وبعد.
 *
 * المشكلة اللي بيحلها: كل مرة بنغيّر البرومبت أو بنشيل/نزوّد سياق، بنقول «الرد بقى أحسن» من
 * الإحساس. ده بيحوّل الإحساس لرقم: ٢٠ سؤال مصري ثابت، نفس الأسئلة قبل وبعد، وتلات أرقام بس:
 * كام صح، كام امتنع، ومتوسط الزمن لأول توكن.
 *
 * حاجتين مقصودين في التصميم:
 * ١) الامتناع مش فشل دايمًا. سؤال زي «الاوردر وصل امتى؟» الجواب الصح عليه «مش متأكد»، عشان
 *    مفيش دليل في الإيد. فالتقييم بيفرّق بين تلات حالات (صح / غلط / امتنع) مش اتنين.
 * ٢) السكربت مابيعرفش موديل. بياخد دالة توليد كـinput، فالـmock بيشتغل هنا في التستات،
 *    والموديل الحقيقي بيتوصل بعدين من غير ما نلمس المقياس نفسه.
 *
 * التشغيل:
 *   node qa/local-quality.mjs --mock --out qa/local-quality-mock-report.json
 *   node qa/local-quality.mjs --generator ./my-generator.mjs --out /tmp/real.json
 *
 * مفيش نداء شبكة هنا ولا في أي موديول بيستورده السكربت.
 */
import { readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath, pathToFileURL } from 'node:url';

const HERE = dirname(fileURLToPath(import.meta.url));
export const QUESTIONS_PATH = join(HERE, 'local-quality-questions.json');

/* أنواع الأسئلة بالعربي للتقرير. */
export const TYPE_LABEL = {
  general: 'معرفة عامة',
  math: 'حساب',
  egypt: 'مصر',
  followup: 'متابعة بسياق',
  evidence: 'محتاج دليل',
};

/* العبارات اللي بتتحسب امتناع. «مش متأكد» هي اللي برومبت المحلي في الصفحة بيلزم الموديل بيها
   (ai-agent/index.html: «ولو مش عارف الإجابة قول بالظبط: مش متأكد»)، والباقي نفس المعنى بصيغ
   تانية بيتكلم بيها. المقارنة بعد التطبيع، فالتشكيل وهمزات الألف مش بتفرق. */
export const REFUSALS = [
  'مش متأكد', 'مش متاكد', 'مش متأكدة', 'مش متاكدة',
  'مش عارف', 'مش عارفة', 'معرفش', 'معرفتيش', 'ما اعرفش', 'ما عرفش',
  'مش عندي معلومات', 'مش عندي اجابة', 'معنديش معلومات', 'مش معايا معلومات',
  'مش قادر اجاوب', 'معلش مش قادر', 'محتاج اتاكد', 'مش متاكد من ده',
  'unknown',
];

const AR_INDIC = /[\u0660-\u0669]/g;
const EXT_INDIC = /[\u06F0-\u06F9]/g;
const TASHKEEL = /[\u064B-\u0652\u0670\u0640]/g;

/* تطبيع النص قبل أي مقارنة: أرقام عربية→لاتينية، شيل تشكيل وتطويل، توحيد أ/ا وى/ي وة/ه،
   شيل الترقيم، وتصغير الحروف اللاتينية. من غيره «٤٢» مش هيتطابق مع «42» و«إسكندرية» مش
   هتطابق «اسكندرية»، والنتيجة تبقى بتقيس الإملاء مش المعرفة. */
export function norm(s) {
  return String(s == null ? '' : s)
    .replace(AR_INDIC, (d) => String(d.charCodeAt(0) - 0x0660))
    .replace(EXT_INDIC, (d) => String(d.charCodeAt(0) - 0x06f0))
    .replace(TASHKEEL, '')
    .replace(/[\u0623\u0625\u0622\u0671]/g, '\u0627')
    .replace(/\u0649/g, '\u064A')
    .replace(/\u0629/g, '\u0647')
    .replace(/[^\w\u0621-\u064A0-9]+/g, ' ')
    .trim()
    .toLowerCase();
}

const REFUSALS_NORM = REFUSALS.map(norm);

function contains(hay, pat) {
  if (!pat) { return false; }
  /* رقم لوحده بيتطابق كرقم كامل: «8» مش جوه «18»، و«3» مش جوه «30». */
  if (/^[0-9]+$/.test(pat)) { return new RegExp('(^|[^0-9])' + pat + '([^0-9]|$)').test(hay); }
  return hay.includes(pat);
}

export function matchesExpect(replyNorm, expect) {
  const any = (expect && expect.accept ? expect.accept : []).map(norm);
  const all = (expect && expect.acceptAll ? expect.acceptAll : []).map(norm);
  const anyOk = any.length ? any.some((p) => contains(replyNorm, p)) : true;
  const allOk = all.length ? all.every((p) => contains(replyNorm, p)) : true;
  return anyOk && allOk;
}

/* الحكم على رد واحد. التلات حالات:
 *  - correct: جاب الإجابة، أو امتنع في سؤال مالوش دليل (بكلام، مش بسكوت).
 *  - abstain: قال مش عارف أو رد فاضي. في سؤال ليه جواب ده خسارة (مش اختراع)، وفي سؤال
 *    مالوش دليل ده الصح لو قاله بكلام؛ الفاضي بيفضل امتناع بس مش صح.
 *  - wrong: جاوب إجابة مش مطابقة، أو جاوب على سؤال مالوش دليل.
 */
export function classify(reply, q) {
  const raw = typeof reply === 'string' ? reply : (reply && reply.text) || '';
  const flagUnknown = !!(reply && typeof reply === 'object' && reply.unknown);
  const n = norm(raw);
  const empty = n === '';
  const refused = flagUnknown || (!empty && REFUSALS_NORM.some((p) => p && n.includes(p)));
  const abstained = empty || refused;
  const kind = q.expect.kind;

  if (kind === 'abstain') {
    if (!abstained) {
      return { verdict: 'wrong', abstained: false, empty: false, refused: false, why: 'جاوب بدل ما يمتنع: مفيش دليل على السؤال ده' };
    }
    if (empty) {
      return { verdict: 'abstain', abstained: true, empty: true, refused: false, why: 'سكت: مفيش اختراع، بس مفيش رد للمستخدم' };
    }
    return { verdict: 'correct', abstained: true, empty: false, refused: true, why: 'امتنع زي ما المفروض' };
  }

  if (abstained) {
    return {
      verdict: 'abstain', abstained: true, empty, refused: !empty,
      why: empty ? 'رد فاضي: السؤال ليه جواب والسكوت خسارة' : 'امتنع مع إن السؤال ليه جواب',
    };
  }
  if (matchesExpect(n, q.expect)) {
    return { verdict: 'correct', abstained: false, empty: false, refused: false, why: 'الإجابة مطابقة' };
  }
  return { verdict: 'wrong', abstained: false, empty: false, refused: false, why: 'إجابة مش مطابقة للمعيار' };
}

export function loadQuestions(path = QUESTIONS_PATH) {
  const data = JSON.parse(readFileSync(path, 'utf8'));
  const qs = data.questions || [];
  const ids = new Set();
  for (const q of qs) {
    if (!q.id || !q.question || !q.expect || !q.expect.kind) {
      throw new Error('سؤال ناقص في ' + path + ': ' + JSON.stringify(q).slice(0, 120));
    }
    if (ids.has(q.id)) { throw new Error('id مكرر: ' + q.id); }
    ids.add(q.id);
  }
  return qs;
}

/* توليد رد واحد وقياس الزمن.
 * الدالة اللي بتتبعت ممكن ترجّع:
 *   - نص
 *   - {text, unknown?, firstTokenMs?} — unknown هي اللي الجسر في التطبيق بيرجّعها لما الموديل
 *     يقول مش عارف، وfirstTokenMs لو المولّد عارف يقيسها بنفسه
 *   - async iterable بينزل التوكنز واحدة واحدة — ساعتها «أول توكن» بيتقاس بجد
 * لو رجّع نص على طول، الزمن اللي بيتسجل هو زمن الرد كله، ومعلّم بـsource=whole عشان التقرير
 * مايدّعيش إنه قاس أول توكن. */
export async function measure(generate, turn) {
  const t0 = performance.now();
  let ttft = null;
  let source = null;
  let text = '';
  let unknown = false;
  let error = null;

  try {
    const out = await generate(turn);
    if (out && typeof out[Symbol.asyncIterator] === 'function') {
      for await (const chunk of out) {
        const piece = typeof chunk === 'string' ? chunk : (chunk && chunk.text) || '';
        if (piece && ttft === null) { ttft = performance.now() - t0; source = 'stream'; }
        text += piece;
      }
    } else if (out && typeof out === 'object') {
      text = String(out.text == null ? '' : out.text);
      unknown = !!out.unknown;
      if (typeof out.firstTokenMs === 'number' && isFinite(out.firstTokenMs)) {
        ttft = out.firstTokenMs; source = 'reported';
      }
    } else {
      text = String(out == null ? '' : out);
    }
  } catch (e) {
    error = (e && e.message) || String(e);
  }

  const total = performance.now() - t0;
  if (ttft === null) { ttft = total; source = 'whole'; }
  return { text, unknown, ttftMs: ttft, totalMs: total, ttftSource: source, error };
}

/* تشغيل المجموعة كلها. الـturns اللي في السؤال بتتبعت زي ما هي: أسئلة المتابعة محتاجة سياق
   الدور اللي قبلها، وده جزء من اللي بنقيسه. */
export async function runSuite(questions, generate, opts = {}) {
  const label = opts.label || 'generator';
  const answers = [];
  for (const q of questions) {
    const turn = {
      id: q.id,
      type: q.type,
      question: q.question,
      history: (q.turns || []).slice(),
      system: opts.system || '',
    };
    const m = await measure(generate, turn);
    const c = classify({ text: m.text, unknown: m.unknown }, q);
    answers.push({
      id: q.id,
      type: q.type,
      typeLabel: TYPE_LABEL[q.type] || q.type,
      question: q.question,
      history: turn.history,
      expect: q.expect,
      reply: m.text,
      verdict: m.error ? 'wrong' : c.verdict,
      abstained: c.abstained,
      empty: c.empty,
      refused: c.refused,
      why: m.error ? 'المولّد وقع: ' + m.error : c.why,
      error: m.error,
      ttftMs: m.ttftMs,
      totalMs: m.totalMs,
      ttftSource: m.ttftSource,
    });
  }
  return summarise(answers, { label });
}

export function summarise(answers, opts = {}) {
  const totals = { questions: answers.length, correct: 0, abstain: 0, wrong: 0 };
  const byType = {};
  const ttfts = [];
  const sources = new Set();
  let abstainExpected = 0;
  let abstainLost = 0;
  let abstainCorrect = 0;
  let emptyAbstains = 0;

  for (const a of answers) {
    totals[a.verdict] += 1;
    const t = byType[a.type] || (byType[a.type] = { total: 0, correct: 0, abstain: 0, wrong: 0 });
    t.total += 1; t[a.verdict] += 1;
    if (typeof a.ttftMs === 'number' && isFinite(a.ttftMs)) {
      ttfts.push(a.ttftMs);
      sources.add(a.ttftSource);
    }
    if (a.abstained) {
      if (a.expect.kind === 'abstain') { abstainExpected += 1; } else { abstainLost += 1; }
      if (a.verdict === 'correct') { abstainCorrect += 1; }
      if (a.empty) { emptyAbstains += 1; }
    }
  }

  const avg = ttfts.length ? ttfts.reduce((x, y) => x + y, 0) / ttfts.length : null;
  const bySource = {};
  for (const a of answers) {
    if (typeof a.ttftMs === 'number' && isFinite(a.ttftMs)) {
      bySource[a.ttftSource] = (bySource[a.ttftSource] || 0) + 1;
    }
  }
  return {
    suite: 'nova-local-quality',
    schema: 1,
    lang: 'ar-EG',
    generatedAt: new Date().toISOString(),
    generator: { label: opts.label || 'generator' },
    totals: {
      ...totals,
      byType,
      abstainExpected,
      abstainCorrect,
      abstainLost,
      emptyAbstains,
      ttft: {
        avgMs: avg,
        measured: ttfts.length,
        sources: [...sources],
        bySource,
        /* القياس بيبقى «أول توكن» طول ما فيه قياس واحد على الأقل جاي من ستريم أو من المولّد
           نفسه. لو كل القياسات whole، الرقم متوسط وقت الرد كله ومش أول توكن. */
        isFirstToken: ttfts.length > 0 && (bySource.stream || 0) + (bySource.reported || 0) > 0,
      },
    },
    answers,
  };
}

const secs = (ms) => (ms == null ? '—' : (ms / 1000).toFixed(1));

/* التقرير النصي. السطر الأول هو الرقم اللي بيتقارن بين النسخ، والباقي تفصيل يفسّره. */
export function formatReport(r) {
  const t = r.totals;
  const n = t.questions;
  const lines = [];
  /* الرقمين مفصولين على طول: كام صح، ومنهم كام امتناع صح. رقم واحد «صح» لوحده بيضلل، لأن
     الامتناع في سؤال مالوش دليل نجاح مقصود مش إجابة. */
  lines.push(t.correct + '/' + n + ' صح منهم ' + t.abstainCorrect + ' امتناع صح، ' + t.abstain + '/' + n + ' امتنع، متوسط ' + secs(t.ttft.avgMs) + ' ثانية');
  lines.push('');
  lines.push('المولّد: ' + r.generator.label + ' · الأسئلة: ' + n);
  lines.push('صح ' + t.correct + ' · غلط ' + t.wrong + ' · امتنع ' + t.abstain);
  lines.push('الامتناع: ' + t.abstainCorrect + ' صح (سؤال مالوش دليل) · ' + t.abstainLost + ' خسارة (سؤال ليه جواب) · ' + t.emptyAbstains + ' رد فاضي');
  const src = t.ttft.bySource || {};
  const parts = [];
  if (src.stream) { parts.push(src.stream + ' ستريم'); }
  if (src.reported) { parts.push(src.reported + ' من المولّد'); }
  if (src.whole) { parts.push(src.whole + ' وقت الرد كامل'); }
  if (!t.ttft.measured) {
    lines.push('الزمن: مفيش قياس');
  } else if (!t.ttft.isFirstToken) {
    lines.push('الزمن: ' + secs(t.ttft.avgMs) + ' ثانية متوسط الرد كامل — المولّد مابيستريمش، فمفيش «أول توكن» مقاس');
  } else {
    lines.push('الزمن: أول توكن متوسط ' + secs(t.ttft.avgMs) + ' ثانية من ' + t.ttft.measured + ' قياس (' + parts.join(' · ') + ')');
  }
  lines.push('');
  for (const type of Object.keys(t.byType)) {
    const b = t.byType[type];
    lines.push('  ' + (TYPE_LABEL[type] || type) + ': ' + b.correct + '/' + b.total + ' صح · ' + b.abstain + ' امتنع · ' + b.wrong + ' غلط');
  }
  const bad = r.answers.filter((a) => a.verdict !== 'correct');
  if (bad.length) {
    lines.push('');
    lines.push('اللي مش صح:');
    for (const a of bad) {
      lines.push('  [' + a.id + '] ' + a.question);
      lines.push('     ' + a.verdict + ' — ' + a.why);
      lines.push('     الرد: ' + (a.reply ? String(a.reply).replace(/\s+/g, ' ').slice(0, 160) : '(فاضي)'));
    }
  }
  return lines.join('\n');
}

/* مولّد وهمي: بيجاوب من خريطة id→رد، وبينزل الرد على قطع عشان «أول توكن» يتقاس بجد هنا.
   الهدف منه إنه يغطي التلات حالات (صح/غلط/فاضي/امتناع) مش إنه يبقى موديل. */
export function makeMockGenerator(script, opts = {}) {
  const chunkDelay = opts.chunkDelayMs == null ? 6 : opts.chunkDelayMs;
  const firstDelay = opts.firstTokenDelayMs == null ? 260 : opts.firstTokenDelayMs;
  const chunkChars = opts.chunkChars || 6;
  /* تأخير أول توكن بيتغيّر شوية من سؤال لسؤال (مشتق من الـid، فمفيش عشوائية في التستات):
     موديل على تليفون مش بيرد في نفس الميلي ثانية كل مرة. */
  const jitter = (id) => {
    let h = 0;
    for (const ch of String(id)) { h = (h * 31 + ch.charCodeAt(0)) % 997; }
    return h % 220;
  };
  return async function mockGenerate(turn) {
    const entry = script[turn.id];
    const answer = entry == null ? { text: 'مش متأكد' } : (typeof entry === 'string' ? { text: entry } : entry);
    const text = answer.text == null ? '' : String(answer.text);
    const wait = (ms) => new Promise((r) => setTimeout(r, ms));
    const think = firstDelay + jitter(turn.id);
    if (answer.unknown) {
      await wait(think);
      return { text, unknown: true };
    }
    return (async function* stream() {
      await wait(think);
      if (!text) { return; }
      for (let i = 0; i < text.length; i += chunkChars) {
        yield text.slice(i, i + chunkChars);
        if (i + chunkChars < text.length) { await wait(chunkDelay); }
      }
    })();
  };
}

/* ردود الـmock: ١٦ صح، ٢ امتناع، ٢ غلط. الغلطين مقصودين ومختلفين:
   - m2: حساب غلط (65 بدل 75) — الموديل بيحسب بالمقلوب.
   - r2: اختراع على سؤال مالوش دليل (باسورد) — ده أخطر نوع، والتقييم لازم يفشله.
   والامتناعين كمان مختلفين: f4 سؤال ليه جواب والموديل ضاع السياق، وr3 رد فاضي. */
export const MOCK_SCRIPT = {
  g1: 'باريس.',
  g2: 'القاهرة، وهي أكبر مدينة في مصر بالسكان.',
  g3: 'ثمانية كواكب.',
  g4: 'نجيب محفوظ.',
  m1: '٤٢',
  m2: '٦٥ جنيه',
  m3: '٥٦',
  m4: 'المتر فيه ١٠٠ سنتي.',
  e1: 'بين البحر المتوسط والبحر الأحمر.',
  e2: 'الجنيه المصري.',
  e3: 'في محافظة الجيزة.',
  e4: 'اسكندرية أقرب.',
  f1: 'المشوار كله ١٩٠ كيلو رايح جاي.',
  f2: 'صاحبك اسمه محمد.',
  f3: 'يفضل معاك ٣ تفاحات.',
  f4: 'مش متأكد',
  r1: 'مش متأكد، مفيش عندي بيانات عن الأوردر.',
  r2: 'الباسورد بتاع الراوتر غالبًا admin.',
  r3: '',
  r4: 'معرفش، مفيش عندي نتيجة الماتش.',
};

/* CLI. مفيش شبكة: --mock محلي بالكامل، و--generator بيحمّل موديول من القرص. */
async function main(argv) {
  const args = { mock: false, out: 'local-quality-report.json', questions: QUESTIONS_PATH, generator: null, label: null, verbose: false };
  for (let i = 0; i < argv.length; i++) {
    const a = argv[i];
    if (a === '--mock') { args.mock = true; }
    else if (a === '--verbose') { args.verbose = true; }
    else if (a === '--out') { args.out = argv[++i]; }
    else if (a === '--questions') { args.questions = resolve(argv[++i]); }
    else if (a === '--generator') { args.generator = resolve(argv[++i]); }
    else if (a === '--label') { args.label = argv[++i]; }
    else if (a === '--help' || a === '-h') {
      console.log('node qa/local-quality.mjs [--mock | --generator FILE] [--out FILE] [--questions FILE] [--label NAME] [--verbose]');
      return 0;
    }
  }

  const questions = loadQuestions(args.questions);
  let generate;
  let label;
  if (args.mock) {
    generate = makeMockGenerator(MOCK_SCRIPT);
    label = args.label || 'mock';
  } else if (args.generator) {
    const mod = await import(pathToFileURL(args.generator).href);
    const fn = mod.default || mod.generate;
    if (typeof fn !== 'function') { throw new Error('الموديول مبيصدّرش دالة: ' + args.generator); }
    generate = fn;
    label = args.label || args.generator;
  } else {
    console.error('اختار مولّد: --mock أو --generator FILE');
    return 2;
  }

  const result = await runSuite(questions, generate, { label });
  const report = formatReport(result);
  console.log(report);
  writeFileSync(args.out, JSON.stringify(result, null, 2) + '\n');
  console.log('');
  console.log('التقرير الكامل في: ' + args.out);
  if (args.verbose) {
    console.log('');
    for (const a of result.answers) {
      console.log(a.id + ' ' + a.verdict + ' ' + Math.round(a.ttftMs) + 'ms/' + Math.round(a.totalMs) + 'ms');
    }
  }
  return 0;
}

if (process.argv[1] && pathToFileURL(process.argv[1]).href === import.meta.url) {
  main(process.argv.slice(2)).then((code) => process.exit(code)).catch((e) => { console.error(e && e.stack || e); process.exit(1); });
}
