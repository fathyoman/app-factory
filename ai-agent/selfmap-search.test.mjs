// البحث في خريطة نوفا بالمصري: العشرة أسئلة كمدخلات، ولكل سؤال اللي لازم يرجعه.
//
// اللي بيتأكد منه هنا: إن السؤال بالمصري العادي («عندك كاميرا؟»، «فين بتخزني كلامي؟») بيوصل للعنصر
// الصح من غير ما الموديل يعرف الأسماء الحرفية، وإن سؤال حاجة في الحدود بيرجّع الحد بنصه، وإن «إيه
// الجديد» بيرجّع بنود النسخة الحقيقية. ده اختبار حتمي: مفيش موديل ومفيش جهاز — نفس المدخل، نفس الناتج.
// اللي ما بيتأكدش منه: إن الموديل المحلي بيستخدم الناتج صح في صياغة الرد — ده بيتقاس على التليفون.
//
// التشغيل: node --test ai-agent/selfmap-search.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const map = JSON.parse(readFileSync(new URL('./selfmap.json', import.meta.url), 'utf8'));

function sliceBraces(from, openAt) {
  assert.ok(openAt >= 0, 'the block is gone from the page');
  let depth = 0;
  for (let i = openAt; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(from, i + 1); }
  }
  assert.fail('the block has no closing brace');
}

function fnSource(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, name + ' is gone from the page');
  return sliceBraces(at, page.indexOf('{', at));
}

function varObject(name) {
  const at = page.indexOf('var ' + name + '={');
  assert.ok(at > 0, name + ' is gone from the page');
  const brace = page.indexOf('{', at);
  return sliceBraces(brace, brace);
}

/* النسخة اللي في الاختبار هي اللي اتنشرت آخر مرة: بنودها في NOVA_NOTES، ورقمها من Android.appVersion. */
/* مصفوفة مكتوبة بإيد في الصفحة (زي CAP_GROUPS): بناخد نصها من القوس للقوس. */
function varArray(name) {
  const at = page.indexOf('var ' + name + '=[');
  assert.ok(at > 0, name + ' is gone from the page');
  const open = page.indexOf('[', at);
  let depth = 0;
  for (let i = open; i < page.length; i++) {
    if (page[i] === '[') depth++;
    else if (page[i] === ']') { depth--; if (depth === 0) return page.slice(open, i + 1); }
  }
  assert.fail('the array has no closing bracket');
}

const ENVSRC = page.slice(page.indexOf('var NV_TOOL_CODES='), page.indexOf('function nvToolNorm('));
const box = new Function(
  'var SELFMAP=' + JSON.stringify(map) + ';\n' +
  'var NOVA_NOTES=' + varObject('NOVA_NOTES') + ';\n' +
  'var CAP_GROUPS=' + varArray('CAP_GROUPS') + ';\n' +
  'var Android={appVersion:function(){return 1303;}};var window={Android:Android};\n' +
  fnSource('selfMapReady') + '\n' + fnSource('novaVersionCode') + '\n' + fnSource('nvSelfAbout') + '\n' + fnSource('nvSelfSay') + '\n' + fnSource('notesBlock') + '\n' +
  fnSource('NV_PERM_BLOCKED') + '\n' + fnSource('capPermLine') + '\n' +
  fnSource('nvSelfAbout') + '\n' + fnSource('nvSelfSay') + '\n' + fnSource('selfLookup') + '\n' + ENVSRC + '\nvar __sl=selfLookup;selfLookup=function(){return String(__sl.apply(null,arguments));};\nreturn {selfLookup:selfLookup};'
)();

const ask = (q) => box.selfLookup(q);

/* ثلاثين سؤال بأسلوب فتحي: قصير، مصري، وفيه أغلاط مطبعية زي اللي بيكتبها.
   لكل سؤال: اللي لازم يظهر، و(اختياري) اللي ممنوع يظهر — عشان الأداة ما تجاوبش حاجة غلط بثقة.
   القاعدة: لو مفيش عنصر واضح، التوقع الصح هو الرفض («مش في الخريطة») مش أقرب حاجة عشوائية. */
const QUESTIONS = [
  ['بتعرفي تبعتي واتساب؟', /مفيش اتصال|رسايل/, /زرار: .*واتساب/],
  ['تقدرى تتكلمي مع حد؟', /مفيش اتصال|رسايل/, /زرار: .*صوت/],
  ['عندك تنبيه صلاة؟', /صلاة/, /كلمة التنبيه/],
  ['بتفكريني؟', /تذكير|صلاة|منبه/, /كلمة التنبيه/],
  ['بتفتكري حاجة من إمبارح؟', /الاسترجاع/, null],
  ['فاكرة اللي قلتلك عليه امبارح؟', /الاسترجاع/, null],
  ['بتشتغلي من غير نت؟', /بدون نت/, /دوس للسجل/],
  ['من غير وايفاي؟', /بدون نت/, /دوس للسجل/],
  ['إيه الجديد؟', /إيه الجديد في النسخة \d+/, null],
  ['إيه اللي اتغير؟', /إيه الجديد في النسخة \d+/, null],
  ['عندك كاميرا؟', /صلاحية: الكاميرا/, null],
  ['تقدري تصوري؟', /صلاحية: الكاميرا/, null],
  ['فين الصلاحيات؟', /صلاحية في المانيفست/, null],
  ['إيه المسموح ليكي؟', /صلاحية في المانيفست/, /السؤال بره/],
  ['بتقري كتب؟', /مكتبة الكتب/, /السؤال بره/],
  ['عندك كتب إيه؟', /مكتبة الكتب/, /السؤال بره/],
  ['بتتكلمي بصوت مين؟', /صوت مصري/, null],
  ['صوتك ده بتاع مين؟', /صوت مصري/, null],
  ['إنتي مين؟', /نوفا/, null],
  ['مين عملك؟', /اتعملت لفتحي/, null],
  ['بتعرفى تعملي ايه؟', /\d+ شاشة/, null],
  ['هو انتى بتفهمى من غير نت؟', /بدون نت/, null],
  ['بتعرفي تقري صور؟', /قراءة الصور/, null],
  ['تقرأي الإيصالات؟', /قراءة الصور/, null],
  ['عندك ميموري؟', /الاسترجاع/, null],
  ['بتخزني كلامي فين؟', /الاسترجاع/, null],
  ['بتعملي ايه لو النت قطع؟', /بدون نت/, /اللي عندي: \d+ شاشة/],
  ['إيه الحاجات اللي مش بتعرفيها؟', /اللي مش عندي/, null],
  ['بتعرفي تطبخي؟', /مش في الخريطة/, null],
  ['عندك مكنسة كهربائية؟', /مش في الخريطة/, null],
  ['فين الإعدادات؟', /settings|الإعدادات/, /مش في الخريطة/],
  ['فين القائمة الجانبية؟', /drawer|القائمة/, /مش في الخريطة/],
  ['إيه الشاشة الحية؟', /الشاشة الحية/, /مش في الخريطة/],
  ['بتفتحي الكاميرا إزاي؟', /شاشة: الكاميرا|صلاحية: الكاميرا/, null],
  ['عندك تليجرام؟', /تليجرام/, /مش في الخريطة/],
  /* الجواب بقى الإعداد اللي بيغيّر الشكل (nvTheme) مش جسر الكود — الاتنين مقبولين. */
  ['بتغيري شكل التطبيق؟', /NovaTheme|شكل التطبيق/, /مش في الخريطة/],
  ['بتعملي إشعارات؟', /POST_NOTIFICATIONS|إشعارات/, /مفيش مطابق/],
  ['بتشتغلي في الخلفية؟', /خلفية|الحية/, /مش في الخريطة/],
  ['عندك تفريغ صوتي؟', /تفريغ/, /مش في الخريطة/],
  ['بتقرالي الأخبار؟', /مش في الخريطة/, null],
  ['بتفتكري مواعيدي؟', /الاسترجاع|ذاكرة/, /مش في الخريطة/],
  ['عندك سجل تشخيص؟', /NovaSelfLog|تشخيص/, /مش في الخريطة/],
  ['فين إعداد حجم الموديل؟', /حجم الموديل/, /مش في الخريطة/],
  ['فين إعداد الصلاة؟', /تنبيه الصلاة|aiPray/, /مش في الخريطة/],
  /* ده كان بيرجّع الأذكار: كل إعداد كان شايل كلمة «مفتاح» في مفاتيحه. */
  ['فين إعداد مفتاح Gemini؟', /مفتاح Gemini/, /الأذكار/],
  /* الويدجت كان غايب عن الخريطة خالص، و«الويدجت» كلمة بيقولها فتحي. */
  ['فين الويدجت؟', /ويدجت|الويدجت/, /مش في الخريطة/],
  ['الويدجت بيقول إيه؟', /حالة بس/, /مش في الخريطة/],
  /* «بتنبهيني» مش «تنبيه» — التوبيك كان بيسيب السؤال يقع على أقرب حاجة. */
  ['بتنبهيني للصلاة؟', /تنبيه الصلاة/, /مفيش مطابق بالظبط/],
  /* «الأفاتار» بتتحول لكلمتين، والتطابق الجزئي كان بيقفل الباب قبل الكامل. */
  ['عندك أفاتار؟', /الأفاتار/, /مفيش مطابق بالظبط/],
  /* فتحي سألها عن الفرق بين المسموح والممنوع فردّت «مافيش فرق» — والفرق موجود في الكود. */
  ['إيه الفرق بين المسموح والممنوع في الأدوات؟', /المنع بيمنع التنفيذ/, /مافيش فرق|لو سألك/],
  ['إيه اللي ممنوع عندك؟', /ممنوع/, /مش في الخريطة/],
];

for (const [q, want, forbid] of QUESTIONS) {
  test('«' + q + '» بيرجّع ' + want, () => {
    const out = ask(q);
    assert.ok(out && out.length > 3, 'empty answer for: ' + q);
    assert.match(out, want, 'wrong answer for «' + q + '»:\n' + out);
    if (forbid) assert.doesNotMatch(out, forbid, 'confident wrong answer for «' + q + '»:\n' + out);
  });
}

test('الواحد وخمسين كلهم بيرجّعوا الصح', () => {
  const bad = QUESTIONS.filter(([q, want, forbid]) => {
    const out = ask(q);
    return !want.test(out) || (forbid && forbid.test(out));
  }).map(([q]) => q);
  assert.deepEqual(bad, [], 'questions answered wrong: ' + bad.join(' · '));
  assert.equal(QUESTIONS.length, 51, 'the list is not fifty-one questions');
});

test('سؤال مالوش عنصر واضح بيترفض بدل ما يترد عليه بأقرب حاجة', () => {
  for (const q of ['بتعرفي تطبخي؟', 'عندك مكنسة كهربائية؟', 'مين كسب ماتش امبارح؟']) {
    assert.match(ask(q), /مش في الخريطة/, 'answered a question she has no entry for: ' + q);
  }
});

test('المرادف بيوصّل للعنصر من غير الاسم الحرفي', () => {
  const out = ask('بتفتكري كلامي فين؟');
  assert.match(out, /الاسترجاع/, 'الجواب لازم يكون بالعربي: ' + out);
});

test('سؤال مالوش علاقة بيقول مش في الخريطة بدل ما يخمّن', () => {
  assert.match(ask('زرافة بنفسجية على القمر'), /مش في الخريطة/);
});

/* الإعدادات مستثناة عن قصد: المفاتيح العامة («إعداد»، «مفتاح») كانت على الـ105 كلهم، فخلّت
   «فين إعداد المفتاح؟» يرجّع الأذكار. الإعداد بيتوصّل باسمه العربي، واللي ملوش اسم عربي (63 مفتاح
   زي nova_band_draft) بيتوصّل بالاسم الخام — محدش بيسأل عنه بالمصري. */
test('كل عنصر في الخريطة معاه مرادفات مصرية مكتوبة بإيد', () => {
  const kinds = ['screens', 'buttons', 'bridges', 'permissions', 'models', 'boundaries'];
  const withKeys = kinds.reduce((n, k) => n + (map[k] || []).filter((it) => (it.keys || []).length).length, 0);
  const total = kinds.reduce((n, k) => n + (map[k] || []).length, 0);
  assert.equal(withKeys, total, 'items without synonyms: ' + (total - withKeys));
  const cam = map.permissions.find((p) => p.id === 'CAMERA');
  assert.ok(cam && cam.keys.includes('كاميرا'), 'the camera permission has no Egyptian synonym');
  const generic = (map.settings || []).filter((it) => (it.keys || []).some((k) => k === 'مفتاح' || k === 'إعداد'));
  assert.equal(generic.length, 0, 'generic words are back on settings: ' + generic.map((s) => s.id).join(','));
});
