/* Test: v165 — صيغ السؤال الطبيعي اللي بيفتح مسار «الجواب من الخريطة».
 * الأب (٢٦ ديسمبر): فتحي سأل على تليفونه وجوابه جه نثر من الموديل (٤ نقط، مفيش رقم من الخريطة).
 * اتأكدنا إن الشرط كان ضيّق، والشرط هنا مكتوب كعبارات ومتغطي بصيغ فعلية + صيغ عادية مايتخطفش.
 * Run: node --test ai-agent/self-gap-phrasings.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const line = page.split('\n').find((l) => l.startsWith('var NV_SELF_GAP='));
assert.ok(line, 'NV_SELF_GAP مش موجودة');

const sb = { console, String, RegExp, Array };
vm.createContext(sb);
vm.runInContext(line + '\nglobalThis.__re=NV_SELF_GAP;', sb);
const re = sb.__re;

/* الصيغ اللي لازم تفتح المسار — كلها أسئلة عن نفسها. */
const YES = [
  'إيه اللي ناقصك؟',
  'ايه اللي ناقصك',
  'إيه ناقصك في نفسك؟',
  'ناقصك إيه؟',
  'إيه نواقصك؟',
  'إيه قدراتك؟',
  'قوللي إمكانياتك',
  'إيه اللي مش عندك؟',
  'مش عندك إيه؟',
  'إيه اللي مش موجود عندك؟',
  'بتعرفي تعملي إيه؟',
  'بتعرف تعمل إيه؟',
  'بتقدري تعملي إيه؟',
  'إنتي بتشتغل إزاي؟',
  'إنت مين؟',
  'إيه مهاراتك؟',
];

/* أسئلة عادية — ممنوع المسار يخطفها. */
const NO = [
  'فين القاهرة؟',
  'اكتبلي إيميل',
  'مش عندك فلوس؟',
  'عندك مية؟',
  'إيه أسعار الدولار النهاردة؟',
  'سجل تذكير بعد ساعة',
  'بتعرف تطبخ كشري؟',
];

test('كل صيغة طبيعية عن نفسها بتفتح المسار', () => {
  const miss = YES.filter((q) => !re.test(q));
  assert.deepEqual(miss, [], 'صيغ مش داخلة: ' + miss.join(' · '));
});

test('الأسئلة العادية مايتخطفش', () => {
  const bad = NO.filter((q) => re.test(q));
  assert.deepEqual(bad, [], 'أسئلة عادية اتخطفت: ' + bad.join(' · '));
});

test('المسار بيرجّع أرقام الخريطة فعلاً (مش نثر)', () => {
  const MAP = { counts: { screens: 18, buttons: 197, bridges: 18, permissions: 29, tools: 96 }, boundaries: [{ id: 'x', short: 'قراية الصور في نسخة الإصدار' }] };
  const s2 = { console, String, Object, Number, Array, SELFMAP: MAP, selfMapReady: () => true, nvSeeA11y: () => false, exactState: () => 'denied', selfLookup: () => 'مش في الخريطة' };
  s2.window = s2; s2.globalThis = s2;
  vm.createContext(s2);
  const vars = page.split('\n').filter((l) => /^var NV_SELF_(GAP|CAP)=/.test(l)).join('\n');
  const grab = (n) => {
    const i = page.indexOf('function ' + n + '(');
    let d = 0;
    for (let j = page.indexOf('{', i); j < page.length; j++) {
      if (page[j] === '{') d++;
      else if (page[j] === '}') { d--; if (!d) return page.slice(i, j + 1); }
    }
    return '';
  };
  vm.runInContext(vars + '\n' + grab('nvSelfServices') + '\n' + grab('nvSelfGapAnswer') + '\nglobalThis.__g=nvSelfGapAnswer;', s2);
  const a = s2.__g('إيه اللي ناقصك؟');
  assert.match(a, /١٨ شاشة/, 'الجواب مش من الخريطة: ' + a);
  assert.match(a, /محتاجة تفعيل/, a);
});
