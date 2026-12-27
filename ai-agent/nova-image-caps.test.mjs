/* صورة مرفقة + رد بقايمة قدرات = ممنوع.
 *
 * ٢٧ ديسمبر ٥:١٥ (فتحي، حزمة ١٨٥): رفع سكرين شوت، والرد طلع قايمة قدرات
 * («الرسائل والمشاركة · الإنترنت · الورد والروحانيات … تحب أعمل إيه من دول دلوقتي؟»).
 * البوابة عدّت لأن الثقة كانت عالية والنص بلا معنى. القاعدة اللي بتتقاس هنا:
 *  ١) القايمة بتتعرف من نصها (أسماء القدرات أو سؤال «تحب أعمل إيه من دول»).
 *  ٢) أي رد زي ده في دور فيه صورة بيتشال، وبيتقال «مقدرتش أقرا الصورة» + زرار يرجّع الكارت.
 *  ٣) البرومبت نفسه بيقول ممنوع، قبل ما الموديل يغلط.
 *
 * Run: node --test ai-agent/nova-image-caps.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function slice(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, name + ' مش موجودة في الصفحة');
  let i = page.indexOf('{', at), depth = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return page.slice(at, i);
}

const namesAt = page.indexOf('var NV_CAP_NAMES=[');
assert.ok(namesAt > 0, 'قايمة أسماء القدرات مش موجودة');
const namesSrc = page.slice(namesAt, page.indexOf('];', namesAt) + 2);
const ctx = vm.createContext({ console, String, RegExp, Array });
vm.runInContext(namesSrc + '\n' + slice('nvLooksCapabilityList'), ctx);
const looks = (t) => vm.runInContext('nvLooksCapabilityList(' + JSON.stringify(t) + ')', ctx);

/* النص اللي فتحي شافه على تليفونه، بالحرف. */
const HIS_REPLY = 'الرسائل والمشاركة · الإنترنت · الورد والروحانيات · الشغل والتنظيم · الحساب والتفكير · الأمان والنسخ الاحتياطي · بناء التطبيقات. تحب أعمل إيه من دول دلوقتي؟';

test('الرد اللي وصله على تليفونه بيتعرف كقايمة قدرات', () => {
  assert.equal(looks(HIS_REPLY), true);
  assert.equal(looks('أنا أقدر أساعدك في: بناء التطبيقات وصنع الأدوات، الإنترنت، الشغل والتنظيم. تحب أعمل إيه من دول دلوقتي؟'), true);
  assert.equal(looks('بناء التطبيقات · صنع الأدوات · الرسائل والمشاركة'), true, 'أسماء القدرات لوحدها كفاية');
});

test('وصف صورة حقيقي مش قايمة', () => {
  assert.equal(looks('دي لقطة شاشة لشاشة الإعدادات في نوفا، فيها صفوف: الرسائل والمشاركة، الإنترنت، إلخ. مفيش حاجة غلط ظاهرة، والخطوة الجاية إنك تدوس على الإنترنت.'), false);
  assert.equal(looks('الفاتورة فيها ٣ بنود والإجمالي ٢٣٣٫٧٠ جنيه بتاريخ ٢٠/١٢/٢٠٢٦.'), false);
  assert.equal(looks('مقدرتش أقرا الصورة.'), false);
});

test('الحارس موجود في الدور: صورة + قايمة = الرد بيتشال', () => {
  const at = page.indexOf('if(reply&&_imgTurn&&nvLooksCapabilityList(reply)){');
  assert.ok(at > 0, 'الحارس مش في مسار الرد');
  const block = page.slice(at, at + 700);
  assert.match(block, /مقدرتش أقرا الصورة محليًا/, 'الرد البديل مش بيقول الحقيقة');
  assert.match(block, /nvImgRetryArm\(/, 'مفيش زرار يرجّع الصورة');
  assert.match(block, /nvImgRetryBubble\(thinking/, 'الكارت/الزرار مش بيتعرض');
  assert.match(block, /NV_IMG_ASK=1/, 'الزرار مش هيسأل قبل ما يبعت');
});

test('بايتات الصورة بتتحفظ قبل ما المرفق يتحول نص', () => {
  assert.match(page, /var _imgKeep=_imgTurn\?\{name:att\.name,image:att\.image,mime:att\.mime\}:null;/, 'الصورة مش محفوظة للزرار');
});

test('البرومبت بيقول ممنوع قبل ما الموديل يغلط', () => {
  const at = page.indexOf('النص اللي في الصورة (قراية آلية من الصورة');
  assert.ok(at > 0, 'بلوك القراية مش موجود');
  const block = page.slice(at, at + 600);
  assert.match(block, /ممنوع ترد بقايمة قدرات/, 'القاعدة مش في البرومبت');
  assert.match(block, /مقدرتش أقرا الصورة/, 'البرومبت مش بيقول يقول إيه بدالها');
});

test('زرار «جرّب تاني» بيسأل الكارت لما الحالة تكون محتاجة موافقة', () => {
  const retry = slice('nvImgRetry');
  assert.match(retry, /NV_IMG_APPROVE=NV_IMG_ASK\?'':nvImgFp\(pendingAttach\)/, 'الزرار بيبعت من غير سؤال');
  assert.match(retry, /NV_IMG_ASK=0;/, 'العلم مش بيتصفّر بعد الاستخدام');
});
