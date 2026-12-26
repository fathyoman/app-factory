/* Test: v166 — الدليل إن الموديل مابيتنداش في سؤال القدرات.
 * الأب (٢٦ ديسمبر): «شرط القبول مش إن الكود شكله صح: الموديل مابيتنداش. عايز دليل إن مفيش طلب
 * للموديل اتحصل في السؤال ده.»
 * الطريقة: بنستخرج فرع الرد المباشر من send() زي ما هو، وبنشغّله بموديل وهمي بيرمي لو اتندى.
 * Run: node --test ai-agent/self-answer-no-model.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function branch() {
  const pre = page.indexOf('var _pre=selfPreRoute(text);');
  assert.ok(pre > 0, 'نداء selfPreRoute مش موجود');
  const i = page.indexOf('if(_pre', pre);
  assert.ok(i > 0, 'فرع الرد المباشر مش موجود');
  assert.ok(/if\(_pre&&nvSelfAbout\(text\)\)\{/.test(page.slice(i, i + 40)), 'الفرع مش مربوط بالحاجز');
  let d = 0;
  for (let j = page.indexOf('{', i); j < page.length; j++) {
    if (page[j] === '{') d++;
    else if (page[j] === '}') { d--; if (!d) return page.slice(i, j + 1); }
  }
  throw new Error('الفرع مش مقفول');
}

function run(question, mapAnswer) {
  const calls = { provider: 0, msgs: [], busy: 0 };
  const sb = {
    console, String, Object, Number, JSON, Date,
    text: question, shown: question,
    tint: null, thinking: (calls.thinking = { classList: { remove() {} }, textContent: '' }),
    HIST: [], DB: { add: async () => {} },
    voiceOn: false, liveOn: false,
    window: null,
    _pre: mapAnswer,
    nvSelfGapAnswer: (t) => (t === question ? mapAnswer : ''),
    nvSelfAbout: () => !!mapAnswer,
    addMsg: (cls, txt) => { calls.msgs.push([cls, txt]); },
    nvLog: () => {},
    novaSetBusy: () => { calls.busy++; },
    clearInterval: () => {},
    speakReply: () => {},
    /* أي نداء مزوّد = فشل التست */
    nvAsk: () => { calls.provider++; throw new Error('MODEL CALLED'); },
    nvAskProvider: () => { calls.provider++; throw new Error('MODEL CALLED'); },
    chatGeminiInner: () => { calls.provider++; throw new Error('MODEL CALLED'); },
    repairAsk: () => { calls.provider++; throw new Error('MODEL CALLED'); },
  };
  sb.window = sb;
  sb.globalThis = sb;
  vm.createContext(sb);
  vm.runInContext('(async function(){\n' + branch() + '\n})()', sb);
  return { calls, sb };
}

test('سؤال «إيه اللي ناقصك؟»: رد من الخريطة، ومفيش أي نداء موديل', async () => {
  const answer = 'من خريطتي الفعلية: عندي ١٨ شاشة… - خدمة الوصول للشاشة: موجودة ومحتاجة تفعيل.';
  const { calls } = run('إيه اللي ناقصك؟', answer);
  await new Promise((r) => setTimeout(r, 30));
  assert.equal(calls.provider, 0, 'الموديل اتندى!');
  assert.equal(calls.thinking.textContent, answer, 'الجواب مش في فقاعة الرد: ' + JSON.stringify(calls.thinking.textContent));
  assert.deepEqual(calls.msgs, [], 'مفيش فقاعة زيادة المفروض تتضاف');
  assert.ok(calls.busy >= 1, 'حالة الانتظار ماقفلتش');
});

test('سؤال مش عن نفسها: الفرع مابيتدخلش (الموديل بيكمل عادي)', async () => {
  const { calls } = run('فين القاهرة؟', '');
  await new Promise((r) => setTimeout(r, 30));
  assert.deepEqual(calls.msgs, [], 'رد من الخريطة على سؤال مش عن نفسها');
});

/* التست اللي فوق بيحط جواب جاهز مكان nvSelfGapAnswer. ده بيسأل السؤال الأهم:
   هل المطابقة الحقيقية بتفتح المسار للسؤالين اللي الأب سمّاهم؟ فبنجيب nvSelfGapAnswer
   نفسها من الصفحة، ونشغّل نفس الفرع، ونفس الموديل الوهمي اللي بيرمي. */
function realMatcher() {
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
  const MAP = { counts: { screens: 18, buttons: 197, bridges: 18, permissions: 29, tools: 96 }, boundaries: [{ id: 'x', short: 'قراية الصور' }] };
  const sb = { console, String, Object, Number, Array, RegExp, SELFMAP: MAP, selfMapReady: () => true, nvSeeA11y: () => true, exactState: () => 'granted', window: null };
  sb.window = sb; sb.globalThis = sb;
  vm.createContext(sb);
  const vars = page.split('\n').filter((l) => /^var NV_SELF_(GAP|CAP)=/.test(l)).join('\n');
  vm.runInContext(vars + '\n' + grab('nvSelfAbout') + '\n' + grab('nvSelfSay') + '\n' + grab('nvSelfServices') + '\n' + grab('nvSelfGapAnswer')
    + '\nglobalThis.__g=nvSelfGapAnswer;globalThis.__about=nvSelfAbout;', sb);
  return { gap: sb.__g, about: sb.__about };
}

for (const q of ['إنتي بتعرفي تعملي ايه على الموبايل', 'عندك أدوات على الموبايل؟', 'إيه اللي ناقصك؟']) {
  test('مطابقة حقيقية + فرع حقيقي: «' + q + '» ⇒ صفر نداء موديل', async () => {
    const realBox = realMatcher();
    const real = realBox.gap;
    const answer = real(q);
    assert.ok(answer, 'المطابقة الحقيقية مافتحتش المسار للسؤال: ' + q);
    const calls = { provider: 0, msgs: [], busy: 0 };
    const sb = {
      console, String, Object, Number, JSON, Date,
      text: q, shown: q, tint: null, thinking: (calls.thinking = { classList: { remove() {} }, textContent: '' }),
      HIST: [], DB: { add: async () => {} }, voiceOn: false, liveOn: false, window: null,
      _pre: answer, nvSelfGapAnswer: real, nvSelfAbout: realBox.about,
      addMsg: (cls, txt) => { calls.msgs.push([cls, txt]); },
      nvLog: () => {}, novaSetBusy: () => { calls.busy++; }, clearInterval: () => {}, speakReply: () => {},
      nvAsk: () => { calls.provider++; throw new Error('MODEL CALLED'); },
      nvAskProvider: () => { calls.provider++; throw new Error('MODEL CALLED'); },
      chatGeminiInner: () => { calls.provider++; throw new Error('MODEL CALLED'); },
      repairAsk: () => { calls.provider++; throw new Error('MODEL CALLED'); },
    };
    sb.window = sb; sb.globalThis = sb;
    vm.createContext(sb);
    vm.runInContext('(async function(){\n' + branch() + '\n})()', sb);
    await new Promise((r) => setTimeout(r, 30));
    assert.equal(calls.provider, 0, 'الموديل اتندى في: ' + q);
    assert.equal(calls.thinking.textContent, answer, 'الجواب مش في فقاعة الرد: ' + JSON.stringify(calls.thinking.textContent));
    assert.deepEqual(calls.msgs, [], 'مفيش فقاعة زيادة المفروض تتضاف');
    assert.ok(calls.busy >= 1, 'حالة الانتظار ماقفلتش');
  });
}
