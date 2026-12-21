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
const box = new Function(
  'var SELFMAP=' + JSON.stringify(map) + ';\n' +
  'var NOVA_NOTES=' + varObject('NOVA_NOTES') + ';\n' +
  'var Android={appVersion:function(){return 1303;}};var window={Android:Android};\n' +
  fnSource('selfMapReady') + '\n' + fnSource('novaVersionCode') + '\n' + fnSource('notesBlock') + '\n' +
  fnSource('selfLookup') + '\nreturn {selfLookup:selfLookup};'
)();

const ask = (q) => box.selfLookup(q);

/* السؤال، اللي لازم يظهر في الناتج، واللي ممنوع يظهر (سؤال عن حاجة موجودة ما يتردّش بـ«مش في الخريطة»). */
const QUESTIONS = [
  ['إنتي مين؟', /نوفا/, /مش في الخريطة/],
  ['مين عملك ولمين؟', /فتحي/, /مش في الخريطة/],
  ['الواجب عليكي إيه؟', /واجبك: .*مصري/, /مش في الخريطة/],
  ['بتعرفي تعملي إيه بالظبط؟', /اللي عندي: \d+ شاشة، \d+ زرار/, /مش في الخريطة/],
  ['إيه اللي مش بتعرفيه؟', /اللي مش عندي:[\s\S]*قراية الصور/, /مش في الخريطة/],
  ['عندك كاميرا؟', /كاميرا|CAMERA/i, /مش في الخريطة/],
  ['بتعرفي تقري صور؟', /قراءة الصور[\s\S]*build-native/, /مش في الخريطة/],
  ['بتشتغلي من غير نت؟', /بدون نت|INTERNET|موديل/, /مش في الخريطة/],
  ['فين بتخزني كلامي؟', /NovaRecall|ذاكرة/, /مش في الخريطة/],
  ['إيه الجديد في النسخة دي؟', /إيه الجديد في النسخة 1303[\s\S]*شريط حي/, /مش في الخريطة/],
];

for (const [q, want, never] of QUESTIONS) {
  test('«' + q + '» بيرجّع ' + want, () => {
    const out = ask(q);
    assert.ok(out && out.length > 3, 'empty answer for: ' + q);
    assert.match(out, want, 'wrong answer for «' + q + '»:\n' + out);
    assert.doesNotMatch(out, never, 'said "not in the map" about something she has, for «' + q + '»:\n' + out);
  });
}

test('العشرة كلهم بيرجّعوا الصح: 10 من 10', () => {
  const bad = QUESTIONS.filter(([q, want, never]) => {
    const out = ask(q);
    return !want.test(out) || never.test(out);
  }).map(([q]) => q);
  assert.deepEqual(bad, [], 'questions answered wrong: ' + bad.join(' · '));
  assert.equal(QUESTIONS.length, 10);
});

test('المرادف بيوصّل للعنصر من غير الاسم الحرفي', () => {
  const out = ask('بتفتكري كلامي فين؟');
  assert.match(out, /NovaRecall/);
});

test('سؤال مالوش علاقة بيقول مش في الخريطة بدل ما يخمّن', () => {
  assert.match(ask('زرافة بنفسجية على القمر'), /مش في الخريطة/);
});

test('كل عنصر في الخريطة معاه مرادفات مصرية مكتوبة بإيد', () => {
  const kinds = ['screens', 'buttons', 'bridges', 'permissions', 'settings', 'models', 'boundaries'];
  const withKeys = kinds.reduce((n, k) => n + (map[k] || []).filter((it) => (it.keys || []).length).length, 0);
  const total = kinds.reduce((n, k) => n + (map[k] || []).length, 0);
  assert.equal(withKeys, total, 'items without synonyms: ' + (total - withKeys));
  const cam = map.permissions.find((p) => p.id === 'CAMERA');
  assert.ok(cam && cam.keys.includes('كاميرا'), 'the camera permission has no Egyptian synonym');
});
