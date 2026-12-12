/* تستات «الكلام بصوت»: نفس الرد المكتوب بيتقال من غير رموز، ومن غير ما يضيّع حاجة فيه.
 * اللي بيتأكد منه: المحتوى بيفضل، والكود واللينك بيتقال مكانهم بدل ما يتقروا، والرد الطويل بيتقرا لآخره.
 * اللي مابيتأكدش منه: إن الصوت نفسه مسموع على تليفون فتحي — ده محتاج جهاز.
 * التشغيل: node ai-agent/persona-text.test.mjs */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
(0, eval)(readFileSync(join(here, 'persona-text.js'), 'utf8'));
const T = globalThis.NovaText;

let bad = 0;
const ok = (m) => console.log('PASS: ' + m);
const no = (m) => { bad++; console.log('FAIL: ' + m); };

/* 1) الماركداون بيتشال والكلام بيفضل */
{
  const say = T.speech('**المهمة** خلصت، و*التاني* لسه.\n## ملخص');
  if (/\*|#/.test(say)) no('markup reached the voice: ' + JSON.stringify(say));
  else if (say.indexOf('المهمة خلصت') < 0 || say.indexOf('التاني لسه') < 0) no('words were lost: ' + JSON.stringify(say));
  else ok('علامات الماركداون بتتشال والكلام بيفضل');
}

/* 2) النقاط والترقيم بيتحوّلوا لوقفات */
{
  const say = T.speech('• نقطة أولى\n• نقطة تانية\n1. تالتة');
  if (/•|\b1\./.test(say)) no('bullet or number reached the voice: ' + JSON.stringify(say));
  else if (say.indexOf('نقطة أولى') < 0 || say.indexOf('تالتة') < 0) no('list content lost: ' + JSON.stringify(say));
  else if (say.indexOf('. ') < 0) no('no pause between the items');
  else ok('النقاط بتتحول لوقفات من غير ما تتوه');
}

/* 3) الإيموجي بيتشال */
{
  const say = T.speech('تم ✅ والملف 📁 اتحفظ 🎉');
  if (/✅|📁|🎉/.test(say)) no('emoji reached the voice: ' + JSON.stringify(say));
  else if (say.indexOf('اتحفظ') < 0) no('text around the emoji was lost');
  else ok('الإيموجي بيتشال من الكلام');
}

/* 4) اللينك: مكانه بيتقال، من غير ما يتقرا حرفيًا */
{
  const shown = T.speech('شوف التفاصيل هنا: https://example.com/a/b?c=1');
  const hidden = T.speech('شوف التفاصيل هنا: https://example.com/a/b?c=1', { shown: false });
  if (shown.indexOf('https://') >= 0) no('the URL was read literally');
  else if (shown.indexOf('اللينك في الشات') < 0) no('the shown link was not named: ' + JSON.stringify(shown));
  else if (hidden.indexOf('في الشات') >= 0) no('voice-only claimed the link is in the chat: ' + JSON.stringify(hidden));
  else if (hidden.indexOf('لينك') < 0) no('the voice-only link was dropped in silence: ' + JSON.stringify(hidden));
  else ok('اللينك بيتقال مكانه، ولو مفيش شات ما بيدّعيش إنه فيه');
}

/* 5) لينك بصيغة ماركداون */
{
  const say = T.speech('التقرير [من هنا](https://example.com/r)');
  if (say.indexOf('https://') >= 0) no('markdown link URL read out');
  else if (say.indexOf('من هنا') < 0) no('the link label was lost');
  else if (say.indexOf('اللينك في الشات') < 0) no('the link was not named');
  else ok('لينك الماركداون بيفضل بكلماته ويتقال مكانه');
}

/* 6) الكود: بيتقال إنه موجود، وما بيتقراش */
{
  const shown = T.speech('جرب ده:\n```js\nconsole.log(1)\n```\nوبعدها قوللي.');
  const hidden = T.speech('جرب ده:\n```js\nconsole.log(1)\n```', { shown: false });
  if (shown.indexOf('console') >= 0) no('code was read out: ' + JSON.stringify(shown));
  else if (shown.indexOf('فيه كود في الشات') < 0) no('the code block was dropped in silence: ' + JSON.stringify(shown));
  else if (shown.indexOf('جرب ده') < 0 || shown.indexOf('قوللي') < 0) no('the words around the code were lost');
  else if (hidden.indexOf('في الشات') >= 0) no('voice-only claimed the code is in the chat');
  else ok('الكود بيتقال إنه موجود، وما بيتقراش حرف بحرف');
}

/* 7) الكود السطري بكلماته */
{
  const say = T.speech('استخدم `npm i` بعد كده');
  if (say.indexOf('npm i') < 0) no('inline code content was lost');
  else if (say.indexOf('`') >= 0) no('backticks reached the voice');
  else ok('الكود السطري بيتقال بكلماته');
}

/* 8) رد طويل ما بيتقصّش */
{
  let long = '';
  for (let i = 0; i < 80; i++) long += 'دي جملة رقم ' + i + ' في ملخص طويل. ';
  const say = T.speech(long);
  if (say.indexOf('جملة رقم 0 ') < 0) no('the start of the long summary was lost');
  else if (say.indexOf('جملة رقم 79 ') < 0) no('the tail of the long summary was lost');
  else if (say.length < long.trim().length - 5) no('the summary was shortened: ' + say.length + ' vs ' + long.length);
  else ok('الملخص الطويل بيتقرا لآخره من غير قص');
}

/* 9) التحذيرات والاقتباسات بتفضل زي ما هي */
{
  const warn = 'خد بالك: التحويل بياخد 3 أيام عمل، والحد الأقصى 5000 جنيه.';
  const quote = 'النص اللي طلبت نسخه: «ما تحولش الفلوس قبل التأكيد».';
  const a = T.speech(warn), b = T.speech(quote);
  if (a.indexOf('3 أيام عمل') < 0 || a.indexOf('5000 جنيه') < 0) no('warning numbers were lost: ' + JSON.stringify(a));
  else if (b.indexOf('«ما تحولش الفلوس قبل التأكيد»') < 0) no('the exact quote was changed: ' + JSON.stringify(b));
  else ok('التحذير والاقتباس بيفضلوا زي ما هما');
}

/* 10) نص عادي ما بيتغيرش، والفاضي يفضل فاضي */
{
  const plain = 'العقد في التنزيلات، والمكالمة بكرة الساعة 10.';
  if (T.speech(plain) !== plain) no('a plain reply was rewritten: ' + JSON.stringify(T.speech(plain)));
  else if (T.speech('   ') !== '' || T.speech(null) !== '') no('empty input produced text');
  else ok('النص العادي بيفضل زي ما هو');
}

/* 11) الجدول بيفضل بكلماته */
{
  const say = T.speech('| المهمة | الحالة |\n| العقد | خلص |');
  if (say.indexOf('العقد') < 0 || say.indexOf('خلص') < 0) no('table cells were lost: ' + JSON.stringify(say));
  else if (say.indexOf('|') >= 0) no('pipe characters reached the voice');
  else ok('الجدول بيتقال بكلماته من غير خطوط');
}

if (bad) { console.log('---'); console.log(bad + ' فشل'); process.exit(1); }
console.log('---');
console.log('كل تستات الكلام بصوت نجحت');
