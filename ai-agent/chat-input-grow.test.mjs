import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

/* طلب فتحي (٢٥ ديسمبر ٨:٢١ص): مربع الكتابة يكبر زي تلجرام، ومفيش سقف على طول الرسالة. */
test('the chat box is a growing textarea, not a single-line input', () => {
  const tag = page.slice(page.indexOf('<textarea id="input"'), page.indexOf('</textarea>', page.indexOf('<textarea id="input"')));
  assert.ok(tag.length > 0, 'مربع الكتابة لسه input سطر واحد');
  assert.ok(tag.includes('oninput="nvGrowInput()"'), 'المربع مش بيكبر مع النص');
  assert.ok(!/\bmaxlength\b/i.test(tag), 'فيه سقف على عدد الحروف');
});

test('the box grows to a maximum and then scrolls inside itself', () => {
  const fn = page.slice(page.indexOf('function nvGrowInput('), page.indexOf('function nvPress('));
  assert.ok(fn.includes('scrollHeight'), 'مفيش قياس للنص');
  assert.ok(/NV_INPUT_MAX_PX/.test(fn), 'مفيش حد أقصى للطول');
  assert.ok(fn.includes("classList.add('grow')"), 'مفيش سكرول جوه المربع بعد الحد الأقصى');
  const css = page.slice(page.indexOf('#input{resize:none'), page.indexOf('#input{resize:none') + 400);
  assert.ok(css.includes('max-height'), 'مفيش سقف ارتفاع في الستايل');
  assert.ok(page.includes('#input.grow{overflow-y:auto'), 'السكرول مش متظبط');
  assert.ok(/NV_INPUT_MAX_PX\s*=\s*1[0-9][0-9]/.test(page), 'الحد الأقصى مش ٥-٦ سطور');
});

test('no absolute rule tells the model to ask before acting', () => {
  assert.ok(!page.includes('اسمع واسأل سؤال واحد'), 'القاعدة القديمة «اسأل الأول» لسه موجودة');
  assert.ok(page.includes('لو الطلب واضح، نفّذه على طول من غير سؤال'), 'القاعدة الجديدة مش موجودة');
  assert.ok(page.includes('وممنوع ترد بأسئلة أو اقتراحات أو خطط بدل التنفيذ'),
    'الجزء اللي بيمنع الأسئلة/الاقتراحات بدل التنفيذ مش موجود');
});

test('the message is not cut before it is sent', () => {
  const send = page.slice(page.indexOf('async function send(source){'), page.indexOf('async function send(source){') + 2000);
  assert.ok(!/\.slice\(\s*0\s*,\s*\d{2,}\s*\)/.test(send), 'فيه قص صامت على نص الرسالة قبل الإرسال');
});

/* الحالتين اللي فتحي وصفهم (٢٥ ديسمبر ٨:٢٥ص): يسأل بدل ما ينفّذ، أو يرجّع موضوع قديم.
   التست هنا بيحرس القاعدة في الـprompt نفسه — السلوك الفعلي بيتقاس على الجهاز بموديل. */
test('the prompt says: a clear request is executed, not questioned', () => {
  assert.ok(page.includes('لو الطلب واضح، نفّذه على طول من غير سؤال'), 'قاعدة التنفيذ مش موجودة');
  assert.ok(page.includes('سؤال واحد محدد'), 'مفيش حد للسؤال لما يكون فيه نقص حقيقي');
});

test('the prompt says: the last message is the topic, and the old one is dropped', () => {
  assert.ok(page.includes('الرسالة الأخيرة من فتحي هي الموضوع'), 'قاعدة الموضوع مش موجودة');
  assert.ok(page.includes('لو الموضوع اتغيّر، اتبع الجديد واقطع القديم'), 'مفيش قطع للموضوع القديم');
  assert.ok(page.includes('مترجعش للموضوع القديم إلا لو هو نفسه طلب الرجوع'), 'الرجوع مش مضبوط');
});

/* الرسائل نفسها: النص بيلف وينزل تحت بعضه زي تلجرام، مش سطر أفقي ما بيخلصش. */
test('chat messages wrap and stack, they do not run in one horizontal line', () => {
  assert.ok(/\.msg,\.msg \*\{white-space:pre-wrap!important/.test(page), 'قاعدة اللف مش موجودة');
  assert.ok(page.includes('overflow-wrap:anywhere!important'), 'مفيش كسر للكلمات الطويلة');
  assert.ok(/max-width:min\(85%,42rem\)!important/.test(page), 'الفقاعة مش محدودة العرض');
  assert.ok(!/\.msg\{[^}]*white-space:nowrap/.test(page), 'في ستايل بيمنع اللف على الفقاعة');
});

/* فتحي ٢٥ ديسمبر: «حطيت رسالة كبيرة، ظهرت، ولما دوست إرسال اختفت في صمت».
   القاعدة اللي التست بيحرسها: المربع مايفضاشش قبل ما الرسالة تتدخل الشات، وأي فشل بيرجّع النص. */
test('the box is cleared only after the message is added to the chat', () => {
  assert.ok(!/_i\.value='';\s*\n\s*addMsg\('me',_t\);/.test(page),
    'فيه مسار بيفضي المربع قبل ما الرسالة تتدخل الشات');
  assert.ok(page.includes('function nvRestoreInput('), 'مفيش مسار بيرجّع النص للمربع');
  assert.ok(/catch\(e\)\{_nvSendFailed\(e\);\}/.test(page), 'الاستثناء المتزامن مش بيرجّع النص');
  assert.ok(/_pr\.catch\(_nvSendFailed\)/.test(page), 'رفض send غير المتزامن مش بيرجّع النص');
});

test('the prompt asks for detailed answers, with the simple-question exception', () => {
  assert.ok(page.includes('الرد الافتراضي مفصّل'), 'قاعدة التفصيل مش موجودة');
  assert.ok(page.includes('الاختصار المخل ممنوع'), 'منع الاختصار المخل مش موجود');
  assert.ok(page.includes('سؤال بسيط جدًا'), 'استثناء السؤال البسيط مش موجود');
});
