// التوجيه الحتمي قبل اختيار الأدوات: سؤال عن نفسها بيروح للخريطة من غير ما الموديل يختار أداة.
//
// السبب: ٧٩ أداة في برومبت واحد على موديل 0.6B بتزوّد أخطاء اختيار الأداة. فبدل ما نعتمد على إن
// الموديل ينادي selfmap وسط ٧٨ أداة تانية، التوجيه هنا حتمي ومحسوب في الصفحة.
//
// التشغيل: node --test ai-agent/selfmap-preroute.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const map = JSON.parse(readFileSync(new URL('./selfmap.json', import.meta.url), 'utf8'));
const searchTest = readFileSync(new URL('./selfmap-search.test.mjs', import.meta.url), 'utf8');

function sliceBraces(from, openAt) {
  let depth = 0;
  for (let i = openAt; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(from, i + 1); }
  }
  assert.fail('no closing brace');
}
const ENVSRC = page.slice(page.indexOf('var NV_TOOL_CODES='), page.indexOf('function nvToolNorm('));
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

const box = new Function(
  'var SELFMAP=' + JSON.stringify(map) + ';\n' +
  'var NOVA_NOTES=' + varObject('NOVA_NOTES') + ';\n' +
  'var Android={appVersion:function(){return 1305;}};var window={Android:Android};\n' +
  fnSource('selfMapReady') + '\n' + fnSource('novaVersionCode') + '\n' + fnSource('nvSelfAbout') + '\n' + fnSource('nvSelfSay') + '\n' + fnSource('notesBlock') + '\n' +
  fnSource('nvSelfAbout') + '\n' + fnSource('nvSelfSay') + '\n' + fnSource('selfLookup') + '\n' + fnSource('nvSelfAbout') + '\n' + fnSource('nvSelfSay') + '\n' + fnSource('selfPreRoute') + '\n' + ENVSRC + '\nvar __sl=selfLookup;selfLookup=function(){return String(__sl.apply(null,arguments));};\nreturn {selfLookup:selfLookup,selfPreRoute:selfPreRoute};'
)();

const route = (q) => box.selfPreRoute(q);

/** الأسئلة الـ٤٢ من ملف البحث نفسه — مصدر واحد، مش نسخة تانية. */
const questions = [...searchTest.matchAll(/^  \['(.+?)', \//gm)].map((m) => m[1]);
assert.ok(questions.length >= 40, 'the question list could not be read: ' + questions.length);

test('كل سؤال من أسئلة فتحي بيمر على التوجيه المباشر أو بيترفض في الخريطة', () => {
  const wrong = [];
  for (const q of questions) {
    const lookup = box.selfLookup(q);
    const refused = /^(مش في الخريطة|مفيش مطابق بالظبط)/.test(lookup);
    const routed = route(q);
    if (refused && routed) wrong.push(q + ' (refused but routed)');
    if (!refused && !routed) wrong.push(q + ' (has an answer but was not routed)');
    if (!refused && routed !== lookup) wrong.push(q + ' (routed a different answer)');
  }
  assert.deepEqual(wrong, [], 'routing is wrong for: ' + wrong.join(' · '));
});

test('الستة اللي فتحي هيسألهم بنفسه بيوصلوا للخريطة', () => {
  const six = {
    'إنتي مين؟': /^أنا نوفا/,
    'مين عملك؟': /اتعملت لفتحي/,
    'الواجب عليكي إيه؟': /^واجبي/,
    'بتعرفي تعملي إيه؟': /\d+ شاشة/,
    'إيه اللي مش بتعرفيه؟': /مش عندي/,
    'إيه الجديد؟': /إيه الجديد في النسخة \d+/,
  };
  for (const [q, want] of Object.entries(six)) {
    const out = route(q);
    assert.ok(out, q + ' was not routed at all');
    assert.match(out, want, q + ' routed the wrong answer: ' + out);
  }
});

test('أمر تنفيذي مايتوجّهش للخريطة', () => {
  for (const q of ['افتح الكاميرا وصور', 'ابعت رسالة لماما', 'نزّل الموديل', 'شغّل الأغنية دي', 'اقفل النت']) {
    assert.equal(route(q), '', 'an action was routed to the map: ' + q);
  }
});

test('سؤال مالوش علاقة مايتوجّهش', () => {
  for (const q of ['الطقس بكرة إيه؟', 'مين كسب الماتش؟', 'احسبلي ١٢ × ٣']) {
    assert.equal(route(q), '', 'an unrelated question was routed: ' + q);
  }
});

test('التوجيه بيوصل للبرومبت الأونلاين، والبرومبت المحلي مختصر بالعمد', () => {
  /* ٣١ ديسمبر: المحلي بقى nvLocalShortSys — مفيش جواب جاهز ولا kernel فيه، عشان يفضل ≤ ٤٠٠ توكن. */
  assert.ok(/var lsys=nvLocalShortSys\(text,_nvLr\.names\)/.test(page), 'the local prompt is not the short one');
  assert.ok(!/var lsys=nvLocalShortSys\([^\n]*selfPreRoute/.test(page), 'the local prompt carries the ready answer again');
  assert.ok(/var _pre=selfPreRoute\(text\)/.test(page), 'the online path never computes the ready answer');
  assert.ok(/جواب جاهز من خريطة نوفا/.test(page), 'the online prompt does not carry it');
});
