/* Test: v163 — نوفا تجيب كلامها عن نفسها من الخريطة، مش من تخمين الموديل.
 * فتحي (٢٦ ديسمبر): «نوفا نفسها مش عارفة الكلام ده» — قالت إن Accessibility ناقصة وهي موجودة
 * ومحتاجة تفعيل بس. سؤال «إيه اللي ناقصك؟» مش اسم حاجة في الخريطة، فكان بيخرج للموديل يخترع.
 * Run: node --test ai-agent/self-map-answers.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function grab(name) {
  const start = page.indexOf('function ' + name + '(');
  assert.ok(start > 0, name + ' مش موجودة');
  let depth = 0;
  for (let i = page.indexOf('{', start); i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(start, i + 1); }
  }
  throw new Error(name + ' مش مقفولة');
}

const MAP = {
  counts: { screens: 18, buttons: 197, bridges: 18, permissions: 29, tools: 96 },
  boundaries: [
    { id: 'no-reader', short: 'قراية الصور في نسخة الإصدار' },
    { id: 'no-transcription', short: 'تفريغ صوتي محلي' },
  ],
};

function world(a11y, exact) {
  const sb = {
    console, String, Object, Number, Array,
    SELFMAP: MAP,
    selfMapReady: () => true,
    nvSeeA11y: () => a11y,
    exactState: () => exact,
    selfLookup: (q) => (/طيران/.test(String(q)) ? 'مش في الخريطة' : 'شاشة الإعدادات'),
    window: null,
  };
  sb.window = sb;
  sb.globalThis = sb;
  vm.createContext(sb);
  const vars = page.split('\n').filter((l) => /^var NV_SELF_(GAP|CAP)=/.test(l)).join('\n');
  vm.runInContext(vars + '\n' + grab('nvSelfServices') + '\n' + grab('nvSelfAbout') + '\n' + grab('nvSelfSay') + '\n' + grab('nvSelfGapAnswer')
    + '\nglobalThis.__x={gap:nvSelfGapAnswer,svc:nvSelfServices};', sb);
  return sb.__x;
}

test('«إيه اللي ناقصك؟» ⇒ AccessibilityService «موجودة ومحتاجة تفعيل» مش «ناقصة»', () => {
  const X = world(false, 'granted');
  const a = X.gap('إيه اللي ناقصك؟');
  assert.match(a, /خدمة الوصول للشاشة/, 'الخدمة مش مذكورة بالاسم: ' + a);
  assert.match(a, /محتاجة تفعيل/, 'الحالة مش مذكورة: ' + a);
  assert.doesNotMatch(a, /الوصول للشاشة[^\n]*ناقص/, 'لسه بتقول إنها ناقصة: ' + a);
});

test('لو الخدمة مفعّلة: «موجودة ومفعّلة»', () => {
  const X = world(true, 'granted');
  const a = X.gap('إيه قدراتك؟');
  assert.match(a, /موجودة ومفعّلة/, a);
  assert.doesNotMatch(a, /محتاجة تفعيل/, a);
});

test('الجدولة الدقيقة: denied ⇒ «بتتأخر شوية» مش «مش موجودة»', () => {
  const X = world(true, 'denied');
  const a = X.gap('إيه نواقصك؟');
  assert.match(a, /بتتأخر شوية/, a);
});

test('الأرقام من الخريطة نفسها', () => {
  const X = world(true, 'granted');
  const a = X.gap('بتعرف تعمل إيه؟');
  assert.match(a, /١٨ شاشة/, a);
  assert.match(a, /١٩٧ زرار/, a);
  assert.match(a, /٩٦ أداة/, a);
});

test('سؤال قدرات عن حاجة مش في الخريطة ⇒ جواب من الخريطة، مش اختراع', () => {
  const X = world(true, 'granted');
  /* «عندك طيران؟» سؤال عن الدنيا فبيروح للموديل (اتغيّر في v166). اللي بيفضل هنا: سؤال عن
     نواقصها، وجوابه من الخريطة مش من دماغ الموديل. */
  assert.equal(X.gap('عندك طيران؟'), '', 'سؤال عن الدنيا اتخطف');
  const a = X.gap('إيه اللي ناقصك في الطيران؟');
  assert.match(a, /١٨ شاشة/, 'الجواب مش من الخريطة: ' + a);
  assert.doesNotMatch(a, /أقدر أحجز طيران|عندي طيران/, 'اخترعت قدرة: ' + a);
});

test('سؤال مش عن نفسها مايتدخلش فيه', () => {
  const X = world(true, 'granted');
  assert.equal(X.gap('فين القاهرة؟'), '', 'السؤال العادي اتدخّل فيه');
  assert.equal(X.gap('اكتبلي إيميل'), '');
});
