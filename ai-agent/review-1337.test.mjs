// مراجعة سلمى على 1337 (٢٤ ديسمبر): أربع ادعاءات، وكل واحدة بتتقاس من الكود نفسه.
//
// التشغيل: node --test ai-agent/review-1337.test.mjs
//
// (أ) الصوت: مفيش صوت بيروح لجوجل من غير موافقة — بوابة واحدة بتتندى من كل مسار.
// (ب) «احذف» على حزمة مرفوضة ميلامسش علامات الحزمة الشغالة.
// (ج) الفحص التلقائي بيستخدم نفس قاعدة nvOtaBaseOk مش شرط تاني، ومابيرجعش بصمت.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const PAGE = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

test('(أ) بوابة واحدة للصوت، وكل نداء مباشر بيروح عليها', () => {
  assert.match(PAGE, /function nvStartVoiceInput\(\)/, 'مفيش بوابة واحدة');
  assert.match(PAGE, /function nvVoiceInputAllowed\(\)/, 'مفيش فحص موافقة');
  /* النداءات المباشرة المسموحة: جوه البوابة نفسها بس (ومحرّك المايك المقفول أصلًا بـnvAsrCloudOk). */
  const calls = (PAGE.match(/Android\.startVoiceInput\(\)/g) || []).length;
  assert.ok(calls <= 2, 'فيه نداء صوتي مباشر بره البوابة: ' + calls);
  const gw = PAGE.slice(PAGE.indexOf('function nvStartVoiceInput()'), PAGE.indexOf('function nvStartVoiceInput()') + 700);
  assert.match(gw, /nvVoiceInputAllowed\(\)/, 'البوابة مش بتفحص الموافقة');
  assert.match(gw, /Android\.startVoiceInput\(\)/, 'البوابة مش بتنادي الإدخال');
  /* المسارات التلاتة اللي كانت بتتخطى الموافقة. */
  ['_vi=', '_vi2=', '_vi3=', '_vi4='].forEach((m) => {
    assert.ok(PAGE.indexOf(m) > 0, 'مسار صوتي لسه من غير البوابة: ' + m);
  });
  assert.match(PAGE, /مش هبعت صوتك من غير موافقتك/, 'مفيش رسالة رفض بالسبب');
});

test('(ب) «احذف» ميلامسش nvOtaArt ولا nvOtaSha', () => {
  const dels = PAGE.match(/del:function\(\)\{[^}]*\}/g) || [];
  assert.ok(dels.length >= 2, 'مش لاقي معالجات الحذف');
  dels.forEach((d) => {
    assert.ok(!/nvOtaArt/.test(d), 'الحذف لسه بيمسح علامة الحزمة الشغالة: ' + d);
    assert.ok(!/nvOtaSha/.test(d), 'الحذف لسه بيمسح بصمة الحزمة الشغالة: ' + d);
  });
});

test('(ج) الفحص التلقائي بيستخدم nvOtaBaseOk ومابيرجعش بصمت', () => {
  const at = PAGE.indexOf('async function nvAutoOta(');
  assert.ok(at > 0, 'مفيش فحص تلقائي');
  const body = PAGE.slice(at, at + 1400);
  assert.match(body, /nvOtaBaseOk\(/, 'الفحص التلقائي مش بيستخدم نفس قاعدة الصفحة');
  assert.ok(!/info\.base\)<VC\)\{return;\}/.test(body), 'لسه بيرجع بصمت على base<VC');
  assert.match(body, /auto skip/, 'التخطي مش بيتسجل');
});

test('التقرير مايخترعش: قاعدة «مش مقيس» والوقت في السياق', () => {
  assert.match(PAGE, /ممنوع تذكر أسماء ملفات أو أدوات أو ميزات مش موجودة/, 'مفيش قاعدة ضد الاختراع');
  assert.match(PAGE, /: مش مقيس/, 'مفيش بديل «مش مقيس» لما القياس يفشل');
});

test('«امسح الذاكرة» بيمسح الذاكرة الشخصية ويقول الحقيقة', () => {
  const at = PAGE.indexOf('async function clearChat(');
  assert.ok(at > 0, 'مفيش clearChat');
  const body = PAGE.slice(at, at + 1400);
  /* memoryCommand على AccessApi (جسر NovaBridge) مش Android — والنداء عبر nvB بالاسم. */
  assert.match(body, /nvB\('memoryCommand'\)\.memoryCommand\('clear yes'\)/, 'مسح الذاكرة الشخصية مش متوصل');
  assert.ok(!/Android\.memoryCommand/.test(body), 'لسه بينادي Android.memoryCommand — الشكل الغلط');
  assert.match(body, /لسه قاعدة الدماغ على الجهاز/, 'الرسالة مش بتقول اللي لسه موجود');
  assert.ok(!/الذاكرة اتمسحت كلها/.test(PAGE), 'لسه فيه جملة بتقول إن كل حاجة اتمسحت');
});

test('نوفا بتعرف نسختها وحزمتها من حقائق محقونة كل دور', () => {
  assert.match(PAGE, /function nvVersionFacts\(\)/, 'مفيش حقائق نسخة');
  const f = PAGE.slice(PAGE.indexOf('function nvVersionFacts()'), PAGE.indexOf('function nvVersionFacts()') + 1800);
  ['versionCode', 'nvOtaVer', 'nvOtaSeq', 'nvOtaBase', 'NOVA_NOTES'].forEach((k) => {
    assert.ok(f.indexOf(k) >= 0, 'حقائق النسخة ناقصة: ' + k);
  });
  assert.match(f, /مش مقيس/, 'مفيش بديل لما الحقيقة مش متاحة');
  assert.match(f, /ممنوع تقول «مش موجود»/, 'مفيش قاعدة ضد «مش موجود»');
  /* الحقن في كل دور، مش في تقرير التطوير بس. */
  const inj = PAGE.indexOf('nvVersionFacts().join');
  assert.ok(inj > 0, 'حقائق النسخة مش بتتحقن');
  const around = PAGE.slice(Math.max(0, inj - 400), inj + 200);
  assert.match(around, /NV_FACTS\.push/, 'حقائق النسخة مش داخلة في NV_FACTS');
});

test('مفيش كود بيمسح رسايله القديمة تلقائي (فتحي: الذاكرة تكبر)', () => {
  assert.ok(PAGE.indexOf('DB.trim') < 0, 'لسه فيه تقليم تلقائي لمخزن الصفحة');
  assert.ok(!/trim:function/.test(PAGE), 'دالة التقليم لسه موجودة');
  const at = PAGE.indexOf('add:function(role,text,extra)');
  const body = PAGE.slice(at, at + 400);
  assert.ok(!/removeItem|delete\(|clear\(/.test(body), 'الإضافة بتمسح حاجة');
});
