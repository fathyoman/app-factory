/* Test: v165/v166 — صيغ السؤال الطبيعي اللي بيفتح مسار «الجواب من الخريطة»، والمسار بيرد من غير موديل.
 * الأب (٢٦ ديسمبر): فتحي سأل «إيه اللي ناقصك» وجوابه جه نثر من الموديل. السبب: _pre كان بيتحط في
 * البرومبت كتلميح والموديل بيتجاهله. دلوقتي سؤال القدرات بيرجع من send() على طول.
 * Run: node --test ai-agent/self-gap-phrasings.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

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

const MAP = { counts: { screens: 18, buttons: 197, bridges: 18, permissions: 29, tools: 96 }, boundaries: [{ id: 'x', short: 'قراية الصور في نسخة الإصدار' }] };
const sb = { console, String, Object, Number, Array, RegExp, SELFMAP: MAP, selfMapReady: () => true, nvSeeA11y: () => false, exactState: () => 'denied', selfLookup: () => 'مش في الخريطة' };
sb.window = sb; sb.globalThis = sb;
vm.createContext(sb);
const vars = page.split('\n').filter((l) => /^var NV_SELF_(GAP|CAP)=/.test(l)).join('\n');
vm.runInContext(vars + '\n' + grab('nvSelfServices') + '\n' + grab('nvSelfAbout') + '\n' + grab('nvSelfSay') + '\n' + grab('nvSelfGapAnswer') + '\nglobalThis.__g=nvSelfGapAnswer;', sb);
const answer = sb.__g;

/* الصيغ اللي لازم تفتح المسار — كلها أسئلة عن نفسها. */
const YES = [
  'إيه اللي ناقصك؟', 'ايه اللي ناقصك', 'إيه ناقصك في نفسك؟', 'ناقصك إيه؟', 'إيه نواقصك؟',
  'إيه قدراتك؟', 'قوللي إمكانياتك', 'إيه اللي مش عندك؟', 'مش عندك إيه؟', 'مش عندك؟',
  'إيه اللي مش موجود عندك؟', 'بتعرفي تعملي إيه؟', 'بتعرف تعمل إيه؟', 'بتقدري تعملي إيه؟',
  'إنتي بتشتغل إزاي؟', 'إنت مين؟', 'إيه مهاراتك؟',
  /* الأب (٢٦ ديسمبر): دول لازم يفضلوا داخلين مسار الخريطة. */
  'إنتي بتعرفي تعملي ايه على الموبايل', 'عندك أدوات على الموبايل؟',
  'عندك جسور؟', 'عندك كام شاشة؟',
];

/* أسئلة عادية — ممنوع المسار يخطفها. */
const NO = [
  'فين القاهرة؟', 'اكتبلي إيميل', 'مش عندك فلوس؟', 'مش عندك وقت؟', 'عندك مية؟',
  'إيه أسعار الدولار النهاردة؟', 'سجل تذكير بعد ساعة', 'بتعرف تطبخ كشري؟',
  /* «على الموبايل» مش كلمة سحرية: سؤال دنيا عليه لسه للموديل. */
  'عندك وقت على الموبايل؟', 'عندك أكل في التطبيق؟',
];

test('كل صيغة طبيعية عن نفسها بتفتح المسار', () => {
  const miss = YES.filter((q) => !answer(q));
  assert.deepEqual(miss, [], 'صيغ مش داخلة: ' + miss.join(' · '));
});

test('الأسئلة العادية مايتخطفش', () => {
  const bad = NO.filter((q) => answer(q));
  assert.deepEqual(bad, [], 'أسئلة عادية اتخطفت: ' + bad.join(' · '));
});

test('الجواب فيه أرقام الخريطة (مش نثر من الموديل)', () => {
  const a = answer('إيه اللي ناقصك؟');
  assert.match(a, /١٨ شاشة/, 'الجواب مش من الخريطة: ' + a);
  assert.match(a, /محتاجة تفعيل/, a);
});

test('send() بيرد من الخريطة ويرجع قبل أي نداء موديل', () => {
  const pre = page.indexOf('var _pre=selfPreRoute(text);');
  assert.ok(pre > 0, 'نداء selfPreRoute مش موجود');
  const after = page.slice(pre, pre + 1400);
  /* الشرط على الحاجز نفسه: «فين شاشة الأصوات؟» و«عندك كاميرا؟» لازم يردّوا من الخريطة كمان
     (بوابة v164: كانوا بيروحوا للموديل لأن الشرط كان nvSelfGapAnswer بس). */
  assert.ok(/if\(_pre&&nvSelfAbout\(text\)\)\{/.test(after), 'الفرع مش مربوط بالحاجز');
  /* الجواب بيحل محل فقاعة «بيفكر» نفسها (فقاعة واحدة، مش فقاعة فاضية + فقاعة جواب). */
  assert.ok(/thinking\.textContent=_pre/.test(after), 'الجواب مش بيتحط في فقاعة الرد');
  const ret = after.indexOf('return;');
  assert.ok(ret > 0, 'مفيش رجوع بدري');
  /* الرجوع لازم يكون قبل أي حاجة بتنده موديل جوه نفس الفرع. */
  const branch = after.slice(0, after.indexOf('}\n    }') + 1);
  assert.doesNotMatch(branch, /nvAsk|chatGeminiInner|nvAskProvider|repairAsk/, 'الفرع لسه بينادي موديل');
});
