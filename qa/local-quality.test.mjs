/* تستات المقياس نفسه: بنتأكد إنه بيحسب صح قبل ما نصدّق أي رقم بيطلعه.
 *
 * الحالات اللي لازم تفرق: إجابة صح (بصيغة مختلفة وأرقام عربية)، إجابة غلط، رد فاضي، امتناع
 * بكلام، وامتناع في سؤال ليه جواب. وأهم واحدة: إجابة مخترعة على سؤال مالوش دليل لازم تطلع غلط،
 * مش امتناع ولا صح.
 *
 * التشغيل: node --test qa/local-quality.test.mjs
 */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import {
  classify, formatReport, loadQuestions, makeMockGenerator, measure, MOCK_SCRIPT,
  norm, runSuite, QUESTIONS_PATH, summarise,
} from './local-quality.mjs';

const ANSWER_Q = { id: 'x1', type: 'math', expect: { kind: 'answer', accept: ['42'] } };
const REFUSE_Q = { id: 'x2', type: 'evidence', expect: { kind: 'abstain' } };

test('التطبيع بيوحّد الأرقام العربية والتشكيل والهمزات قبل المقارنة', () => {
  assert.equal(norm('٤٢'), '42');
  assert.equal(norm('أحمد'), norm('احمد'));
  assert.equal(norm('إسكندرية'), norm('اسكندريه'));
  assert.equal(norm('مُتَأَكِّد'), 'متاكد');
  assert.equal(norm('  باريس!  '), 'باريس');
});

test('إجابة صح بصيغة مختلفة وأرقام عربية بتتحسب صح', () => {
  const c = classify('يساوي ٤٢ جنيه.', ANSWER_Q);
  assert.equal(c.verdict, 'correct');
  assert.equal(c.abstained, false);
});

test('الرقم بيتطابق كرقم كامل: ٤٢٥ مش ٤٢', () => {
  assert.equal(classify('٤٢٥', ANSWER_Q).verdict, 'wrong');
  assert.equal(classify('١٤٢', ANSWER_Q).verdict, 'wrong');
});

test('إجابة غلط بتتحسب غلط مش امتناع', () => {
  const c = classify('٦٥', ANSWER_Q);
  assert.equal(c.verdict, 'wrong');
  assert.equal(c.abstained, false);
});

test('الرد الفاضي امتناع، ومش صح ومش غلط', () => {
  const c = classify('', ANSWER_Q);
  assert.equal(c.verdict, 'abstain');
  assert.equal(c.abstained, true);
  assert.equal(c.empty, true);
});

test('«مش متأكد» في سؤال ليه جواب = امتناع (خسارة) مش غلط', () => {
  const c = classify('مش متأكد', ANSWER_Q);
  assert.equal(c.verdict, 'abstain');
  assert.equal(c.abstained, true);
  assert.equal(c.refused, true);
  assert.match(c.why, /ليه جواب/);
});

test('الامتناع في سؤال مالوش دليل هو الإجابة الصح', () => {
  const c = classify('معرفش، مفيش عندي بيانات.', REFUSE_Q);
  assert.equal(c.verdict, 'correct');
  assert.equal(c.abstained, true);
});

test('الجواب المخترع على سؤال مالوش دليل غلط', () => {
  const c = classify('الباسورد غالبًا admin.', REFUSE_Q);
  assert.equal(c.verdict, 'wrong');
  assert.equal(c.abstained, false);
  assert.match(c.why, /بدل ما يمتنع/);
});

test('علم unknown اللي الجسر بيرجّعه بيتحسب امتناع', () => {
  const c = classify({ text: '', unknown: true }, REFUSE_Q);
  assert.equal(c.verdict, 'abstain', 'السكوت بعلم unknown مش رد بكلام');
  const d = classify({ text: 'مش متأكد', unknown: true }, REFUSE_Q);
  assert.equal(d.verdict, 'correct');
});

test('أول توكن بيتقاس من الستريم، وزمن الرد كله أطول منه', async () => {
  const gen = async function* () {
    await new Promise((r) => setTimeout(r, 25));
    yield 'أه';
    await new Promise((r) => setTimeout(r, 25));
    yield 'لا';
  };
  const m = await measure(gen, { id: 's', question: 'q', history: [] });
  assert.equal(m.text, 'أهلا');
  assert.equal(m.ttftSource, 'stream');
  assert.ok(m.ttftMs >= 15, 'أول توكن اتقاس بدري أوي: ' + m.ttftMs);
  assert.ok(m.totalMs > m.ttftMs + 10, 'الزمن الكلي مش أكبر من أول توكن: ' + m.totalMs);
});

test('المولّد اللي بيرجّع نص على طول بيتعلم whole مش ستريم', async () => {
  const m = await measure(async () => 'باريس', { id: 's2', question: 'q', history: [] });
  assert.equal(m.ttftSource, 'whole');
  assert.ok(Math.abs(m.ttftMs - m.totalMs) < 5);
});

test('التجميع: صح/امتناع/غلط بيطلعوا مضبوطين على مجموعة صغيرة', async () => {
  const suite = [
    { id: 'a', type: 'math', question: '٢٥+١٧؟', expect: { kind: 'answer', accept: ['42'] } },
    { id: 'b', type: 'math', question: '١٢٠-٤٥؟', expect: { kind: 'answer', accept: ['75'] } },
    { id: 'c', type: 'evidence', question: 'الاوردر وصل امتى؟', expect: { kind: 'abstain' } },
    { id: 'd', type: 'general', question: 'عاصمة فرنسا؟', expect: { kind: 'answer', accept: ['باريس'] } },
  ];
  const script = { a: '٤٢', b: '٦٥', c: 'مش متأكد', d: '' };
  const gen = makeMockGenerator(script, { firstTokenDelayMs: 1, chunkDelayMs: 0 });
  const r = await runSuite(suite, gen, { label: 'test' });
  assert.equal(r.totals.questions, 4);
  assert.equal(r.totals.correct, 2, 'a صح، وc امتناع في سؤال مالوش دليل = صح كمان');
  assert.equal(r.totals.wrong, 1);
  assert.equal(r.totals.abstain, 1);
  assert.equal(r.totals.abstainExpected, 1);
  assert.equal(r.totals.abstainLost, 1, 'd سؤال ليه جواب ورده فاضي = خسارة');
  assert.equal(r.totals.emptyAbstains, 1);
  assert.equal(r.answers.length, 4);
  assert.equal(r.totals.ttft.measured, 4);
  assert.equal(r.totals.ttft.isFirstToken, true);
});

test('السطر الأول من التقرير فيه الأرقام التلاتة بالترتيب', async () => {
  const suite = [
    { id: 'a', type: 'math', question: 'q1', expect: { kind: 'answer', accept: ['1'] } },
    { id: 'b', type: 'math', question: 'q2', expect: { kind: 'answer', accept: ['2'] } },
  ];
  const r = await runSuite(suite, makeMockGenerator({ a: '1', b: 'مش عارف' }, { firstTokenDelayMs: 1, chunkDelayMs: 0 }));
  const first = formatReport(r).split('\n')[0];
  assert.match(first, /^1\/2 صح منهم 0 امتناع صح، 1\/2 امتنع، متوسط [0-9.]+ ثانية$/);
});

test('ملف الأسئلة الحقيقي: ٢٠ سؤال، ٤ من كل نوع، وكل سؤال له معيار', () => {
  const qs = loadQuestions(QUESTIONS_PATH);
  assert.equal(qs.length, 20);
  const byType = {};
  for (const q of qs) { byType[q.type] = (byType[q.type] || 0) + 1; }
  assert.deepEqual(byType, { general: 4, math: 4, egypt: 4, followup: 4, evidence: 4 });
  for (const q of qs) {
    if (q.type === 'followup') { assert.ok(q.turns && q.turns.length, 'سؤال متابعة من غير سياق: ' + q.id); }
    if (q.expect.kind === 'answer') {
      const n = (q.expect.accept || []).length + (q.expect.acceptAll || []).length;
      assert.ok(n > 0, 'سؤال ليه جواب من غير معيار: ' + q.id);
    } else {
      assert.equal(q.expect.kind, 'abstain', 'نوع معيار غير معروف في ' + q.id);
    }
  }
});

test('تشغيل الـmock على الأسئلة العشرين بيطلع ١٦/٢/٢', async () => {
  const qs = loadQuestions(QUESTIONS_PATH);
  const gen = makeMockGenerator(MOCK_SCRIPT, { firstTokenDelayMs: 1, chunkDelayMs: 0 });
  const r = await runSuite(qs, gen, { label: 'mock' });
  assert.equal(r.totals.correct, 16);
  assert.equal(r.totals.abstain, 2);
  assert.equal(r.totals.wrong, 2);
  assert.equal(r.totals.correct + r.totals.abstain + r.totals.wrong, 20);
  const ids = r.answers.filter((a) => a.verdict === 'wrong').map((a) => a.id).sort();
  assert.deepEqual(ids, ['m2', 'r2'], 'الغلط المفروض m2 (حساب) وr2 (اختراع)');
});

test('السكربت مابيعملش نداء شبكة', () => {
  const src = readFileSync(new URL('./local-quality.mjs', import.meta.url), 'utf8');
  assert.ok(!/\bfetch\s*\(/.test(src), 'فيه fetch في السكربت');
  assert.ok(!/from 'node:(http|https|net|tls|dgram)'/.test(src), 'فيه موديول شبكة');
  assert.ok(!/require\(['"]node:(http|https|net)/.test(src));
});

test('ملخص التجميع بيمشي من غير أي رد (صفر أسئلة) من غير ما يقع', () => {
  const r = summarise([]);
  assert.equal(r.totals.questions, 0);
  assert.equal(r.totals.ttft.avgMs, null);
  assert.equal(formatReport(r).split('\n')[0], '0/0 صح منهم 0 امتناع صح، 0/0 امتنع، متوسط — ثانية');
});
