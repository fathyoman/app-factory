// «بترد بنص رسالة المستخدم» — التست ده بيشغّل قرار الرد نفسه، مش بيتأكد من وجود الشرط في الكود وبس.
//
// فتحي ٢٣ ديسمبر ٢:٠٩م (229772450): بترد بنص رسالته. بيحصل لما الموديل يرجّع اللي دخل، أو لما
// الرد يتاخد من الخانة بدل مخرَج الموديل.
//
// القاعدة: الرد اللي هو نص رسالة فتحي بالحرف (بعد trim وتوحيد المسافات) مش رد — بيتعامل كفشل،
// محاولة واحدة لوحده، وبعدها رسالة فشل بسببها. ونفس الحاجة لو الرد فاضي أو مسافات بس.
//
// التشغيل: node --test ai-agent/echo-not-reply.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function grab(name) {
  const start = page.indexOf('function ' + name + '(');
  assert.ok(start > 0, name + ' مش موجودة');
  /* الدالة async؟ الكلمة قبل function جزء من التعريف. */
  const isAsync = page.slice(Math.max(0, start - 6), start) === 'async ';
  let depth = 0;
  for (let i = page.indexOf('{', start); i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') {
      depth--;
      if (depth === 0) return (isAsync ? 'async ' : '') + page.slice(start, i + 1);
    }
  }
  throw new Error(name + ' مش مقفولة');
}

const NEWFNS = ['nvSpillNorm','nvSpillWords','nvSpillShingles','nvSpillIndex','nvSpillCover','nvSpillStripPrompt','nvToolNameList','nvStripSpecBlock','nvSpillCorpus','nvStripSpill','nvSpillExempt','nvOnlyQuestion','nvAllModelsBad'].map(grab).join('\n');

const sb = { console, Math, String, Object };
vm.createContext(sb);
vm.runInContext(
  /* ٢٦ ديسمبر: القرار بقى بينضّف تعريف الأداة الأول، فالساندبوكس لازم يعرّف الدالة دي. */
  grab('nvNormText') + '\n' + grab('nvSameText') + '\n'
  + page.split('\n').filter((l) => /^var NV_(TOOLDEF_(HEAD|DESC|RULE|SEP)|ECHO_|SPEC_|MIN_|SPILL_)/.test(l)).join('\n') + '\n'
  + grab('nvToolDefLines') + '\n' + grab('nvStripToolDef') + '\n'
  /* ٢٦ ديسمبر (v157): الحارس بقى بينضّف بلوك مواصفات ونسخة البرومبت كمان، فالساندبوكس بيعرّفهم. */
  + NEWFNS + '\n'
  + grab('nvReplyInvalid') + '\n' + grab('nvReplyDecide').replace(/^function /, 'async function '),
  sb,
);

const decide = (o) => vm.runInContext('nvReplyDecide', sb)(o);
/* نُسخ الكائنات اللي جاية من الـvm لكائنات عادية عشان المقارنة تكون على القيمة. */
const invalid = (r, u) => {
  const x = vm.runInContext('nvReplyInvalid', sb)(r, u);
  return x ? { why: String(x.why) } : null;
};

const USER = 'عايز أعرف سعر الدولار النهاردة ولو نزل تبلغني';

test('a reply that is exactly his message is not a reply', () => {
  assert.deepEqual(invalid(USER, USER), { why: 'echo-of-this-message' });
  /* نفس الكلام بمسافات وسطور زيادة */
  assert.deepEqual(invalid('  ' + USER.replace(/ /g, '   ') + '\n\n', USER), { why: 'echo-of-this-message' });
  /* حتى لو قصير: الطول مش شرط */
  assert.deepEqual(invalid('ايه الأخبار', 'ايه الأخبار'), { why: 'echo-of-this-message' });
  assert.equal(invalid('الدولار النهاردة ٤٨.٥ جنيه', USER), null, 'رد حقيقي اترفض');
});

test('an empty or whitespace-only reply is a failure, not a bubble', () => {
  for (const r of ['', '   ', '\n\n\t ', null, undefined]) {
    assert.deepEqual(invalid(r, USER), { why: 'empty' }, 'رد فاضي عدّ: ' + JSON.stringify(r));
  }
});

test('an echo gets one automatic retry, and a real answer from it is shown', async () => {
  const calls = [];
  const d = await decide({
    reply: USER,
    userText: USER,
    retry: async () => { calls.push('retry'); return { text: 'الدولار النهاردة ٤٨.٥ جنيه، ولو نزل تحت ٤٧ هقولك.', model: 'gemini' }; },
  });
  assert.equal(calls.length, 1, 'مفيش محاولة تانية');
  assert.equal(d.ok, true, 'الرد الحقيقي اللي جه من المحاولة اترفض');
  assert.equal(d.retried, true);
  assert.match(d.reply, /٤٨\.٥/, 'نص المحاولة التانية مش هو اللي اتعرض');
  assert.equal(d.model, 'gemini');
});

test('an echo twice ends in a failure with its reason, never in the chat', async () => {
  const d = await decide({
    reply: USER,
    userText: USER,
    retry: async () => ({ text: '  ' + USER + '  ', model: 'local' }),
  });
  assert.equal(d.ok, false, 'الإيكو عدّ كرد في المحاولة التانية');
  assert.equal(d.reply, null, 'فيه نص هيتعرض في الشات');
  assert.equal(d.why, '__nvEcho');
  assert.equal(d.retried, true);
});

test('an empty reply retries too, and says the empty reason', async () => {
  const d = await decide({ reply: '   ', userText: USER, retry: async () => ({ text: '' }) });
  assert.equal(d.ok, false);
  assert.equal(d.why, '__nvEmpty');
});

test('a normal reply is shown as it is, with no retry', async () => {
  let called = false;
  const real = 'الدولار النهاردة ٤٨.٥ جنيه في البنوك، و٤٩.١ في السوق السودا.';
  const d = await decide({ reply: real, userText: USER, retry: async () => { called = true; return { text: 'تاني' }; } });
  assert.equal(called, false, 'اتعملت محاولة تانية من غير داعي');
  assert.equal(d.ok, true);
  assert.equal(d.reply, real);
});

test('offline or an aborted turn does not retry, it just fails with the reason', async () => {
  let called = false;
  const retry = async () => { called = true; return { text: 'رد' }; };
  const off = await decide({ reply: USER, userText: USER, off: true, retry });
  assert.equal(called, false, 'محاولة تانية والوضع بدون نت');
  assert.equal(off.ok, false);
  const ab = await decide({ reply: USER, userText: USER, aborted: true, retry });
  assert.equal(called, false, 'محاولة تانية بعد ما الدور اتقطع');
  assert.equal(ab.why, '__nvEcho');
});

test('the reasons reach the user in words, not as internal codes', () => {
  const why = new Function(grab('nvWhyHuman') + '\nreturn nvWhyHuman;')();
  assert.match(why('__nvEcho'), /نص رسالتك/, 'سبب الإيكو مش مفهوم');
  assert.doesNotMatch(why('__nvEcho'), /__nv/, 'الكود الداخلي ظاهر');
  assert.match(why('__nvEmpty'), /رد فاضي/);
  assert.doesNotMatch(why('__nvEmpty'), /__nv/);
});

test('send() decides before it draws anything', () => {
  const at = page.indexOf("var _dec=await nvReplyDecide({");
  assert.ok(at > 0, 'send() مش بتستخدم قرار الرد');
  /* ٢٧ ديسمبر: الرسم بقى بيمر على الحارس (nvTruthFirst) فالوسيط اسمه _final مش reply —
     الفحص بيدوّر على نداء الرسم نفسه بعد القرار، مش على اسم المتغيّر. */
  const draw = page.indexOf('nvShapeRender(thinking,', at);
  assert.ok(draw > at, 'الرسم بيحصل قبل قرار الرد');
  const block = page.slice(at, at + 700);
  assert.match(block, /reply=null;lastErr=_dec\.why;/, 'الرد المرفوض مش بيتحول لفشل');
  assert.match(block, /retry:function\(\)\{return repairAsk\(_t\);\}/, 'مفيش محاولة تانية لوحدها');
});
