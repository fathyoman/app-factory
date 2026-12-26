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
  const i = page.indexOf('if(_pre){', pre);
  assert.ok(i > 0, 'فرع الرد المباشر مش موجود');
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
    tint: null, thinking: { classList: { remove() {} }, textContent: '' },
    HIST: [], DB: { add: async () => {} },
    voiceOn: false, liveOn: false,
    window: null,
    _pre: mapAnswer,
    nvSelfGapAnswer: (t) => (t === question ? mapAnswer : ''),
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
  assert.deepEqual(calls.msgs, [['bot', answer]], 'الرد مامشيش للشات زي ما هو: ' + JSON.stringify(calls.msgs));
  assert.ok(calls.busy >= 1, 'حالة الانتظار ماقفلتش');
});

test('سؤال مش عن نفسها: الفرع مابيتدخلش (الموديل بيكمل عادي)', async () => {
  const { calls } = run('فين القاهرة؟', '');
  await new Promise((r) => setTimeout(r, 30));
  assert.deepEqual(calls.msgs, [], 'رد من الخريطة على سؤال مش عن نفسها');
});
