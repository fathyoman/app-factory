/* تستات «صوت نوفا»: الرد المكتوب بيتشال منه الحشو اللي الشخصية بتمنعه، والمقروء بصوت بيتحوّل
 * لكلام من غير رموز ماركداون ولا إيموجي ولا لينكات مقروءة حرفيًا.
 * اللي بيتأكد منه: التحويل نفسه على نصوص حقيقية.
 * اللي مابيتأكدش منه: إن النبرة طلعت حلوة على تليفون فتحي — ده محتاج جهاز وسمع.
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

/* 1) الحشو في الأول */
{
  const out = T.reply('بالتأكيد! الملف اتحفظ في التنزيلات.');
  if (out !== 'الملف اتحفظ في التنزيلات.') no('opener not dropped: ' + JSON.stringify(out));
  else if (T.reply('أهلاً، جاهز.') !== 'جاهز.') no('second opener form');
  else ok('الرد ما بقاش يبدأ بـ«بالتأكيد»');
}

/* 2) رد هو كلمة واحدة مش حشو */
{
  if (T.reply('تمام') !== 'تمام') no('a one-word answer was emptied');
  else if (T.reply('حاضر.') !== 'حاضر.') no('a one-word answer with a dot was emptied');
  else ok('«تمام» لوحدها بتفضل رد كامل');
}

/* 3) الخاتمة الجاهزة */
{
  const a = T.reply('خلصت التلات مهام.\n\nهل تحتاج أي شيء آخر؟');
  const b = T.reply('العقد في المجلد. تحب حاجة تانية؟');
  const c = T.reply('اتعمل. أقدر أساعدك في حاجة؟');
  if (a !== 'خلصت التلات مهام.') no('closer 1: ' + JSON.stringify(a));
  else if (b !== 'العقد في المجلد.') no('closer 2: ' + JSON.stringify(b));
  else if (c !== 'اتعمل.') no('closer 3: ' + JSON.stringify(c));
  else ok('الرد ما بقاش يختم بسؤال «تحتاج حاجة تانية»');
}

/* 4) علامات الماركداون في الشات */
{
  const out = T.reply('## ملخص\n**المهمة** خلصت، و`npm i` اشتغل.\n- نقطة أولى\n- نقطة تانية');
  if (out.indexOf('#') >= 0) no('heading marker left: ' + JSON.stringify(out));
  else if (out.indexOf('**') >= 0) no('bold marker left');
  else if (out.indexOf('`') >= 0) no('code ticks left');
  else if (out.indexOf('- نقطة أولى') < 0) no('list structure was lost');
  else ok('الرد المكتوب بقى نضيف من غير رموز ماركداون');
}

/* 5) الكلام بصوت: نقاط وإيموجي ولينك */
{
  const say = T.speech('• **المهمة**: خلصت ✅\n• التاني: لسه https://example.com/x');
  if (/\*|•|✅/.test(say)) no('markup or emoji reached the voice: ' + JSON.stringify(say));
  else if (say.indexOf('الرابط في الشات') < 0) no('the link was not spoken as a pointer: ' + JSON.stringify(say));
  else if (say.indexOf('. ') < 0) no('no pause between the two items: ' + JSON.stringify(say));
  else ok('النقاط والإيموجي واللينك بيتقالوا كلام عادي');
}

/* 6) كود ما بيتقراش */
{
  const say = T.speech('جرب ده:\n```js\nconsole.log(1)\n```\nوبعدها قوللي.');
  if (say.indexOf('console') >= 0) no('code was read out: ' + JSON.stringify(say));
  else if (say.indexOf('جرب ده') < 0 || say.indexOf('قوللي') < 0) no('the speech around the code was lost: ' + JSON.stringify(say));
  else ok('الكود بيتشال من الكلام، واللي حواليه بيفضل');
}

/* 7) سطر جديد = وقفة، من غير نقط متكررة */
{
  const say = T.speech('خلصت الشغل.\nعندك مهمتين.');
  if (say.indexOf('..') >= 0) no('double dots: ' + JSON.stringify(say));
  else if (say !== 'خلصت الشغل. عندك مهمتين.') no('newline pause wrong: ' + JSON.stringify(say));
  else ok('السطر الجديد بيتحول لوقفة طبيعية');
}

/* 8) سقف الطول بيتقفل عند جملة */
{
  let long = '';
  for (let i = 0; i < 60; i++) long += 'دي جملة رقم ' + i + ' في رد طويل. ';
  const say = T.speech(long);
  if (say.length > 420) no('speech over the cap: ' + say.length);
  else if (!/[.؟!…]$/.test(say)) no('cut did not end on a sentence: ' + JSON.stringify(say.slice(-30)));
  else ok('الكلام الطويل بيتقفل عند جملة كاملة');
}

/* 9) فاضي يفضل فاضي */
{
  if (T.reply('') !== '' || T.speech('   ') !== '' || T.speech(null) !== '') no('empty input produced text');
  else ok('الفاضي بيفضل فاضي');
}

/* 10) نص عادي ما بيتغيرش */
{
  const plain = 'العقد في التنزيلات، والمكالمة بكرة الساعة 10.';
  if (T.reply(plain) !== plain) no('a plain reply was rewritten: ' + JSON.stringify(T.reply(plain)));
  else if (T.speech(plain) !== plain) no('plain speech changed: ' + JSON.stringify(T.speech(plain)));
  else ok('الرد العادي بيعدي زي ما هو');
}

if (bad) { console.log('---'); console.log(bad + ' فشل'); process.exit(1); }
console.log('---');
console.log('كل تستات صوت نوفا نجحت');
