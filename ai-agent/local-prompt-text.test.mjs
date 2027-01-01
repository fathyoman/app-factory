/* Test: السؤال مايتقطعش بصمت · سبب الفشل بالعربي · تنبيه المحرك المعلّق.
 *
 * ٣١ ديسمبر (فا):
 *  ١. السؤال الطويل كان بيوصل للموديل مقطوع عند ٢٠٠ حرف (والمسار الطويل عند ٣٠٠)، فالرد يبقى عن
 *     أول سطرين — أو «سؤالك مش واضح». السقف بقى ٢٥٠٠ حرف، والقطع بيتقال في الشاشة وفي الرد.
 *  ٢. سبب فشل المحرك كان بيتحط في الفقاعة خام بالإنجليزي وبأقواس التشخيص.
 *  ٣. حقل engineHung كان بيتحسب في statusJson ومفيش سطر في الصفحة بيقراه، فالتنبيه مش موجود.
 *
 * Run: node --test ai-agent/local-prompt-text.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');

function fn(name) {
  const re = new RegExp('(?:^|\\n)function ' + name + '\\s*\\(', 'g');
  const m = re.exec(html);
  if (!m) { throw new Error('not found: ' + name); }
  let i = html.indexOf('{', m.index + m[0].length - 1);
  let depth = 0;
  for (; i < html.length; i++) {
    if (html[i] === '{') { depth++; } else if (html[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return html.slice(m.index, i);
}
const sandbox = new Function(
  'var NV_ASK_CHARS=2500,NV_ASK_SLOW=1200;\n' +
  fn('nvModelText') + '\n' + fn('nvAskNote') + '\n' + fn('nvAskText') + '\n' +
  'return {nvModelText:nvModelText,nvAskNote:nvAskNote,nvAskText:nvAskText};'
);
const win = {};
globalThis.window = win;
const { nvModelText, nvAskNote, nvAskText } = sandbox();
const hungLine = new Function(fn('nvHungLine') + '\nreturn nvHungLine;')();

test('سؤال ١٢٠٠ حرف بيوصل كامل ومن غير تحذير', () => {
  const q = 'ا'.repeat(1200);
  assert.equal(nvAskNote(q.length), '');
  assert.equal(nvAskText(q).length, 1200);
  assert.equal(win.__nvAskNote, '');
});

test('سؤال بين ١٢٠٠ و٢٥٠٠ بيوصل كامل، ومعاه تحذير «ممكن ياخد وقت»', () => {
  const q = 'ب'.repeat(2000);
  assert.equal(nvAskNote(q.length), 'slow');
  assert.equal(nvAskText(q).length, 2000);
  assert.equal(win.__nvAskNote, 'slow');
  assert.ok(html.includes('سؤال طويل — ممكن ياخد وقت'), 'التحذير مش معروض');
});

/* ١ يناير: تصحيح عقد قديم. النص اللي بيتبعت للمحرك هو `inp.value.trim()` زي ما هو:
   سطر ١٦٨٦٠ → localAnswer → offlineJob → b.jobStart(kind, system, user) → NovaBrain.jobStart →
   askNow، ومفيش أي nvModelText على `user`. اللي بيتقص عند ٢٥٠٠ هو **نسخة التاريخ جوه البرومبت**
   بس. يعني «جاوبت على أوله» كانت ادّعاء بقص مش بيحصل — وده اللي اتشال. الحالة الصح لسؤال فوق
   ٢٥٠٠ هي 'slow' (تحذير وقت) مش 'cut'. */
test('سؤال أطول من ٢٥٠٠: تحذير وقت بس، ومفيش ادّعاء بقص', () => {
  const q = 'ج'.repeat(4000);
  assert.equal(nvAskNote(q.length), 'slow');
  const out = nvAskText(q);            // نسخة البرومبت/التاريخ — دي اللي بتتقص عند السقف
  assert.equal(out.length, 2500);
  assert.equal(win.__nvAskNote, 'slow');
  assert.ok(!html.includes('جاوبت على أوله'), 'لسه فيه ادّعاء بقص');
  assert.ok(!html.includes('قسمه على سؤالين'), 'لسه فيه ادّعاء بقص');
});

test('نص فاضي أو null مايكسرش', () => {
  assert.equal(nvModelText(null, 200), '');
  assert.equal(nvModelText(undefined, 200), '');
  assert.equal(nvAskNote(0), '');
});

/* ١ يناير: التاريخ بياخد نسخة ٢٠٠ حرف عمدًا عشان السؤال ما يتبعتش مرتين في البرومبت (مرة في
   الـsystem ومرة في `text`)؛ السؤال الكامل بيتبعت في `text`. العقد القديم كان بيبعته مرتين. */
test('الصفحة بتستخدم nvAskText للسؤال في المسارين', () => {
  assert.ok(html.includes("turn='فتحي: '+nvModelText(HIST[ui].text,200)"), 'نسخة التاريخ من السؤال لازم تكون ٢٠٠ حرف');
  assert.ok(html.includes("(m.role==='user'?nvAskText(m.text):nvModelText(m.text,300))"), 'المسار الطويل لسه بيقطع السؤال');
  assert.ok(!html.includes("String(HIST[ui].text).replace(/\\s+/g,' ').slice(0,200)"), 'القطع القديم لسه موجود');
});

test('سبب الفشل بيمر على brainHuman ومن غير أقواس', () => {
  assert.ok(html.includes('var _why=brainHuman((_tj&&(_tj.reason||_tj.kind))||\'\');'), 'السبب لسه خام');
  assert.ok(!html.includes("reply='الموديل مش قادر يجاوب السؤال ده دلوقتي.'+(_why?' ('+_why+')':'')"), 'الأقواس لسه موجودة');
  const human = new Function(fn('brainClean') + '\n' + fn('brainHuman') + '\nreturn brainHuman;')();
  const out = human('(out of memory while generating)');
  assert.match(out, /[\u0600-\u06FF]/, 'السبب مش عربي');
  assert.ok(!/out of memory/i.test(out), 'الإنجليزي لسه ظاهر');
  assert.ok(!/[()]/.test(out), 'أقواس التشخيص لسه ظاهرة');
});

test('تنبيه المحرك المعلّق: جملة احتمالية، من غير إلغاء ولا فك حجز', () => {
  const line = hungLine(23);
  assert.match(line, /ممكن يكون لسه شغال/);
  assert.match(line, /23/);
  assert.ok(!/هقفل|هلغي/.test(line));
  assert.ok(html.includes('_hj.engineHung'), 'الصفحة مش بتقرا engineHung');
  assert.ok(html.includes('nvHungLine(_sec)'), 'السطر مش مستخدم في حلقة الانتظار');
});
