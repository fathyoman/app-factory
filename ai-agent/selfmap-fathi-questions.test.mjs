// الأسئلة الستة اللي فتحي هيسألها بنفسه لبنتنا: الإجابة لازم تبقى جملة كاملة تقدر تقولها،
// ومبنية من الخريطة مش مكتوبة في مكان تاني.
//
// التشغيل: node --test ai-agent/selfmap-fathi-questions.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const map = JSON.parse(readFileSync(new URL('./selfmap.json', import.meta.url), 'utf8'));

function sliceBraces(from, openAt) {
  let depth = 0;
  for (let i = openAt; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(from, i + 1); }
  }
  assert.fail('no closing brace');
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

const box = new Function(
  'var SELFMAP=' + JSON.stringify(map) + ';\n' +
  'var NOVA_NOTES=' + varObject('NOVA_NOTES') + ';\n' +
  'var Android={appVersion:function(){return 1305;}};var window={Android:Android};\n' +
  fnSource('selfMapReady') + '\n' + fnSource('novaVersionCode') + '\n' + fnSource('nvSelfAbout') + '\n' + fnSource('nvSelfSay') + '\n' + fnSource('notesBlock') + '\n' +
  fnSource('nvSelfAbout') + '\n' + fnSource('nvSelfSay') + '\n' + fnSource('selfLookup') + '\nreturn {selfLookup:selfLookup};'
)();

const ask = (q) => box.selfLookup(q);

test('«إنتي مين؟» بتقول اسمها ومين عملها في جملة واحدة', () => {
  const out = ask('إنتي مين؟');
  assert.match(out, /^أنا نوفا/);
  assert.match(out, /فتحي/);
  assert.match(out, /مصري/);
  assert.match(out, /\.$/, 'the answer is not a finished sentence: ' + out);
});

test('«مين عملك؟» بتقول لفتحي وليه', () => {
  const out = ask('مين عملك؟');
  assert.match(out, /اتعملت لفتحي/);
  assert.match(out, /حاجاته|عشان/);
  assert.doesNotMatch(out, /^نوفا:/, 'the answer is still a labelled fragment');
});

test('«الواجب عليكي إيه؟» بتعدّ الواجبات كلها بجملة', () => {
  const out = ask('الواجب عليكي إيه؟');
  assert.match(out, /^واجبي/);
  for (const duty of map.identity.duty) {
    assert.ok(out.includes(duty), 'a duty is missing from the answer: ' + duty);
  }
});

test('«بتعرفي تعملي إيه؟» بتعدّ اللي عندها واللي مش عندها', () => {
  const out = ask('بتعرفي تعملي إيه؟');
  assert.match(out, new RegExp(map.counts.screens + ' شاشة'));
  assert.match(out, new RegExp(map.counts.buttons + ' زرار'));
  assert.match(out, new RegExp(map.counts.bridges + ' جسر'));
  assert.match(out, /اللي مش عندي/);
  for (const b of map.boundaries) {
    assert.ok(out.includes(b.short || b.id), 'a boundary is missing from the answer: ' + b.id);
  }
});

test('«إيه اللي مش بتعرفيه؟» بتقول الحد وسببه', () => {
  const out = ask('إيه اللي مش بتعرفيه؟');
  assert.match(out, /مش عندي/);
  for (const b of map.boundaries) {
    assert.ok(out.includes(b.short || b.id), 'a boundary is missing: ' + b.id);
    /* تعليم الأب (٢٦ ديسمبر): تفاصيل البناء (اسم workflow أو ملف) ممنوعة في جواب المستخدم. */
    if (!/[A-Za-z_]{3,}/.test(b.because)) {
      assert.ok(out.includes(b.because), 'the reason is missing for: ' + b.id);
    }
  }
});

test('«إيه الجديد؟» بتقول بنود النسخة الشغالة بس', () => {
  const out = ask('إيه الجديد؟');
  assert.match(out, /إيه الجديد في النسخة 1305/);
  const items = new Function('return ' + varObject('NOVA_NOTES'))()[1305];
  assert.ok(items && items.length > 0, '1305 has no notes at all');
  for (const item of items) {
    assert.ok(out.includes(item.t), 'a release item is missing from the answer: ' + item.t);
  }
  assert.doesNotMatch(out, /مش مسجلة/, 'the running version is not in the notes list');
});

test('الستة كلهم مابيخترعوش: كل إجابة بتيجي من الخريطة', () => {
  for (const q of ['إنتي مين؟', 'مين عملك؟', 'الواجب عليكي إيه؟', 'بتعرفي تعملي إيه؟', 'إيه اللي مش بتعرفيه؟', 'إيه الجديد؟']) {
    const out = ask(q);
    assert.doesNotMatch(out, /مش في الخريطة/, q + ' is answered with "not in the map": ' + out);
    assert.ok(out.length > 20, q + ' has an answer too short to be useful: ' + out);
  }
});
