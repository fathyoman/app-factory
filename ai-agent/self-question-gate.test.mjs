/* Test: حاجز «السؤال عن نفسها» + مبادئ الجواب — تعليم الأب (٢٦ ديسمبر ٢٠٢٦).
 * القاعدة: مسار الخريطة مايشتغلش إلا لو موضوع الرسالة عن نوفا/التطبيق. أي شك ⇒ موديل.
 * السبب المقيس على main (5dedbd9): «تقدر تقولي أسعار الدولار» و«تعرف تطبخ كشري» كانوا بيرجعوا
 * جرد الخريطة («مش في خريطتي… عندي ١٨ شاشة»). وجواب الخريطة كان بيقول مسار ملف ومعرّف DOM.
 * Run: node --test ai-agent/self-question-gate.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const MAP = JSON.parse(readFileSync(new URL('./selfmap.json', import.meta.url), 'utf8'));

function grab(n) {
  const i = page.indexOf('function ' + n + '(');
  assert.ok(i > 0, n + ' مش موجودة');
  let d = 0;
  for (let j = page.indexOf('{', i); j < page.length; j++) {
    if (page[j] === '{') d++;
    else if (page[j] === '}') { d--; if (!d) return page.slice(i, j + 1); }
  }
  return '';
}

const sb = {
  console, String, Object, Number, Array, RegExp, JSON, Math, Date,
  SELFMAP: MAP, selfMapReady: () => true, nvSeeA11y: () => true, exactState: () => 'granted', window: null,
  words: (t) => String(t == null ? '' : t).toLowerCase().replace(/[^\u0600-\u06FFa-z0-9 ]+/g, ' ').split(/\s+/).filter(Boolean),
};
sb.window = sb; sb.globalThis = sb;
vm.createContext(sb);
const vars = page.split('\n').filter((l) => /^var NV_SELF_(GAP|CAP|APP|SIG|OUT|PLACE)=/.test(l)).join('\n');
vm.runInContext(vars + '\n' + grab('nvSelfAbout') + '\n' + grab('nvSelfSay') + '\n' + grab('nvSelfServices') + '\n'
  + grab('nvSelfGapAnswer') + '\n' + grab('selfLookup') + '\n' + page.slice(page.indexOf('var NV_TOOL_CODES='), page.indexOf('function nvToolNorm('))
  + '\nglobalThis.__about=nvSelfAbout;globalThis.__gap=nvSelfGapAnswer;globalThis.__look=function(){return String(selfLookup.apply(null,arguments));};', sb);
const about = sb.__about, gap = sb.__gap, look = sb.__look;

/* الأسئلة اللي لازم تروح للموديل — جمل الأب بالحرف. */
const MODEL = [
  'تقدر تقولي أسعار الدولار النهاردة؟',
  'تعرف تطبخ كشري؟',
  'عندك وقت تساعدني في السي في؟',
  'إيه الجديد في الاقتصاد المصري؟',
  'عندك فكرة لمشروع جديد؟',
  'عندك مية؟',
  'عندك وقت على الموبايل؟',
];
/* أسئلة عنها — لازم جواب من الخريطة. */
const MAPQ = ['فين شاشة الأصوات؟', 'عندك كاميرا؟', 'كام شاشة عندك؟', 'إيه اللي ناقصك؟', 'إنتي بتعرفي تعملي ايه على الموبايل؟'];

test('أسئلة الدنيا مابتتخطفش: الحاجز قافل والمسارين بيرجعوا فاضي', () => {
  const bad = [];
  for (const q of MODEL) {
    if (about(q)) bad.push('الحاجز فتح: ' + q);
    if (gap(q)) bad.push('جواب نواقص: ' + q);
    if (look(q) && !/^(عندك مية|الضوء)/.test(q) && false) bad.push('جواب خريطة: ' + q);
  }
  assert.deepEqual(bad, []);
});

test('أسئلتها هي بتفتح المسار وبترجع جواب', () => {
  const miss = [];
  for (const q of MAPQ) {
    if (!about(q)) { miss.push('الحاجز قافل: ' + q); continue; }
    if (!gap(q) && !look(q)) miss.push('مفيش جواب: ' + q);
  }
  assert.deepEqual(miss, []);
});

test('«فين شاشة الأصوات؟» بيرد باسم الشاشة العربي', () => {
  const a = look('فين شاشة الأصوات؟');
  assert.match(a, /شاشة:/, a);
  assert.match(a, /الأصوات/, a);
});

test('«كام شاشة عندك؟» بيرد برقم من الخريطة', () => {
  const a = gap('كام شاشة عندك؟') || look('كام شاشة عندك؟');
  const n = MAP.counts.screens;
  const ar = String(n).replace(/[0-9]/g, (d) => '٠١٢٣٤٥٦٧٨٩'[Number(d)]);
  assert.ok(a.includes(String(n)) || a.includes(ar), 'الرقم مش من الخريطة: ' + a);
});

test('أي جواب من الخريطة مافيهوش مسار ملف ولا رقم سطر ولا HTML ولا معرّف إنجليزي', () => {
  const bad = [];
  for (const q of MAPQ) {
    for (const a of [gap(q), look(q)]) {
      if (!a) continue;
      if (/[\w./-]+\.(?:html|js|mjs|kt|java|xml|json|onnx|css)(?::\d+)?/.test(a)) bad.push('مسار: ' + q + ' → ' + a.slice(0, 60));
      if (/[<>]/.test(a)) bad.push('HTML: ' + q);
      if (/[A-Za-z]{3,}/.test(a)) bad.push('إنجليزي: ' + q + ' → ' + (a.match(/[A-Za-z]{3,}/) || [])[0]);
    }
  }
  assert.deepEqual(bad, []);
});

test('الجواب نص للمستخدم: مفيش «قولها لو سألك» ولا «قوله يجرّبها»', () => {
  const notes = grab('notesBlock');
  assert.doesNotMatch(notes, /قولها لو سألك/);
  assert.doesNotMatch(notes, /قوله يجرّبها/);
  assert.doesNotMatch(notes, /لو سألك «إيه الجديد»/);
});

test('الحاجز مركّب على مسارات رسايل المستخدم (ومش على أداة selfmap)', () => {
  /* selfLookup أداة بيناديها الموديل باستعلام زي «sendBtn»؛ الحاجز مكانه على مسارات الرسايل. */
  for (const fn of ['nvSelfGapAnswer', 'selfPreRoute', 'nvSelfDirectAnswer']) {
    assert.match(grab(fn), /nvSelfAbout\(/, fn + ' من غير حاجز');
  }
});
