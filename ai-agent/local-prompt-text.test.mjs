/* Test: السؤال مايتقطعش بصمت · سبب الفشل بالعربي · تنبيه المحرك المعلّق.
 *
 * ١ يناير: السؤال بيتبعت مرة واحدة كامل في رسالة الـuser، ومفيش نسخة منه في الـsystem ولا سقف
 *   قص في أي مكان. اللي فاضل من «السؤال الطويل» هو تحذير الوقت عند ١٢٠٠ حرف.
 * ٣١ ديسمبر (فا):
 *  ١. السؤال الطويل كان بيوصل للموديل مقطوع عند ٢٠٠ حرف (والمسار الطويل عند ٣٠٠)، فالرد يبقى عن
 *     أول سطرين — أو «سؤالك مش واضح».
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
  'var NV_ASK_SLOW=1200;\n' +
  fn('nvModelText') + '\n' + fn('nvAskNote') + '\n' +
  'return {nvModelText:nvModelText,nvAskNote:nvAskNote};'
);
const { nvModelText, nvAskNote } = sandbox();
const hungLine = new Function(fn('nvHungLine') + '\nreturn nvHungLine;')();

/* ١ يناير: nvAskText (نسخة السؤال جوه البرومبت) اتشالت مع الباني الطويل، فالسؤال مابيتقصش في
   أي مكان. اللي فاضل هنا هو عتبة التحذير: طويل = «ممكن ياخد وقت». */
test('سؤال ١٢٠٠ حرف: من غير تحذير', () => {
  assert.equal(nvAskNote(1200), '');
});

test('سؤال بين ١٢٠٠ و٢٥٠٠: تحذير «ممكن ياخد وقت»', () => {
  assert.equal(nvAskNote(2000), 'slow');
  assert.ok(html.includes('سؤال طويل — ممكن ياخد وقت'), 'التحذير مش معروض');
});

/* ١ يناير: تصحيح عقد قديم. النص اللي بيتبعت للمحرك هو `inp.value.trim()` زي ما هو:
   سطر ١٦٨٦٠ → localAnswer → offlineJob → b.jobStart(kind, system, user) → NovaBrain.jobStart →
   askNow، ومفيش أي nvModelText على `user`. اللي بيتقص عند ٢٥٠٠ هو **نسخة التاريخ جوه البرومبت**
   بس. يعني «جاوبت على أوله» كانت ادّعاء بقص مش بيحصل — وده اللي اتشال. الحالة الصح لسؤال فوق
   ٢٥٠٠ هي 'slow' (تحذير وقت) مش 'cut'. */
test('سؤال أطول من ٢٥٠٠: تحذير وقت بس، ومفيش قص ولا ادّعاء بقص', () => {
  assert.equal(nvAskNote(4000), 'slow');
  assert.ok(!html.includes('NV_ASK_CHARS'), 'سقف قص السؤال لسه موجود في الصفحة');
  assert.ok(!html.includes('جاوبت على أوله'), 'لسه فيه ادّعاء بقص');
  assert.ok(!html.includes('قسمه على سؤالين'), 'لسه فيه ادّعاء بقص');
});

test('نص فاضي أو null مايكسرش', () => {
  assert.equal(nvModelText(null, 200), '');
  assert.equal(nvModelText(undefined, 200), '');
  assert.equal(nvAskNote(0), '');
});

/* ١ يناير: نسخة الـ٢٠٠ حرف من السؤال اتشالت خالص. التعليل القديم («عشان السؤال ما يتبعتش مرتين»)
   كان هو نفسه العيب: آخر دور في HIST هو السؤال الحالي، فأي نسخة منه في الـsystem هي التكرار.
   السؤال بيتبعت مرة واحدة في `text`، والبرومبت المختصر مابيقراش HIST ولا بيقص أي نص سؤال. */
test('البرومبت المختصر مافيهوش أي نسخة من السؤال', () => {
  assert.ok(!html.includes("turn='فتحي: '+nvModelText(HIST[ui].text,200)"), 'نسخة ٢٠٠ حرف من السؤال لسه في الـsystem');
  const short = fn('nvLocalShortSys');
  assert.ok(!/HIST\s*\[/.test(short), 'nvLocalShortSys لسه بيقرا HIST وبيحط السؤال في الـsystem');
  assert.ok(!/nvModelText|nvAskText/.test(short), 'nvLocalShortSys لسه بيحط نص السؤال في الـsystem');
  assert.ok(html.includes("offlineJob('ask',_lsys,text,localBudget())"), 'السؤال مش بيتبعت كامل في رسالة الـuser');
  assert.ok(html.includes("nvLocalShortSys(text,null)") && html.includes("nvLocalShortSys(text,_nvLr.names)"),
    'المسار المحلي مش بيستخدم البرومبت المختصر');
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
