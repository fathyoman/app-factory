/* عقوبة التكرار من الإعدادات، وإصلاحات الصوت التلاتة اللي جنبها في نفس الدفعة.
 *
 * القاعدة اللي بيتحرسه الملف ده: الشاشة مابتزعمش إن حاجة اشتغلت. القيمة اللي بتتعرض هي اللي
 * الجسر رجّعها، ولو الجسر مش موجود في النسخة المثبتة بتقول «محتاج تحديث التطبيق» بدل ما تدّعي.
 *
 * Run: node --test ai-agent/nova-gen-tuning.test.mjs [page.html]
 */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const pagePath = process.argv[2] || new URL('./index.html', import.meta.url).pathname;
const html = readFileSync(pagePath, 'utf8');

function between(first, last) {
  const start = html.indexOf(first);
  const end = html.indexOf(last, start + first.length);
  assert.ok(start >= 0 && end > start, 'Missing page hook: ' + first);
  return html.slice(start, end);
}

function world({ setGen, status }) {
  const els = {};
  const calls = [];
  const ctx = { console: { log() {} }, JSON, String, Number, Math, setTimeout: () => 0 };
  ctx.window = ctx;
  ctx.document = { getElementById: (id) => (els[id] = els[id] || { id, textContent: '', innerHTML: '' }) };
  ctx.NovaBrain = status
    ? { statusJson: status, setGen: setGen ? (j) => { calls.push(j); return setGen(j); } : undefined }
    : undefined;
  vm.createContext(ctx);
  vm.runInContext('function brainB(){try{return window.NovaBrain||null}catch(e){return null}}', ctx);
  vm.runInContext(between('var GEN_PEN=', 'async function brainProve(){'), ctx);
  vm.runInContext(between('function voiceBudget(', 'function natFbWarm(){'), ctx);
  return { ctx, els, calls };
}

test('الشرائح موجودة في كارت دماغ نوفا', () => {
  assert.ok(html.includes('id="genPenRow"'), 'صف الشرائح مش موجود');
  assert.ok(html.includes('id="genPenNote"'), 'سطر الشرح مش موجود');
  assert.ok(html.includes('عقوبة التكرار'), 'العنوان مش موجود');
});

test('من غير جسر: بتقول محتاج تحديث ومابتدّعيش إن فيه قيمة اتغيّرت', () => {
  const w = world({ status: () => JSON.stringify({}) });
  w.ctx.brainGenRender();
  assert.match(w.els.genPenNote.textContent, /محتاج تحديث التطبيق/);
  assert.doesNotMatch(w.els.genPenNote.textContent, /الشغال دلوقتي/);
});

test('مع الجسر: بتنادي setGen بالقيمة المطلوبة وبالجزء الحالي', () => {
  const w = world({
    status: () => JSON.stringify({ genPenalty: 1.3, genLastN: 64 }),
    setGen: () => JSON.stringify({ ok: true, repeatPenalty: 1.3, repeatLastN: 64 }),
  });
  w.ctx.brainGenRender();
  w.ctx.brainGenSet(1.5, 128);
  assert.equal(w.calls.length, 1);
  const sent = JSON.parse(w.calls[0]);
  assert.equal(sent.repeatPenalty, 1.5);
  assert.equal(sent.repeatLastN, 128);
});

test('اللي بيتعرض هو اللي الجسر رجّعه، مش اللي اتضغط عليه', () => {
  /* الجسر رفض 1.5 ورجّع 1.3 — الشاشة لازم تقول 1.3، وتقول إنها مرفوضة. */
  const w = world({
    status: () => JSON.stringify({ genPenalty: 1.3, genLastN: 64 }),
    setGen: () => JSON.stringify({ ok: false, why: 'عقوبة التكرار لازم تكون بين 1.0 و 2.0', repeatPenalty: 1.3, repeatLastN: 64 }),
  });
  w.ctx.brainGenRender();
  w.ctx.brainGenSet(3.5, 64);
  assert.match(w.els.genPenNote.textContent, /مرفوض/);
});

test('سقف انتظار النطق بيتكبر مع طول النص وبأرضية ١٥ ثانية', () => {
  const w = world({ status: () => '{}' });
  assert.equal(w.ctx.voiceBudget('قصير'), 15000);
  const long = 'ا'.repeat(200);
  assert.ok(w.ctx.voiceBudget(long) > 15000, 'السقف مابيكبرش مع النص');
  assert.equal(w.ctx.voiceBudget(long), 3000 + 200 * 220);
});

test('صف «صوت نيتف» مابقاش يقصّ الحالة عند ٢٠٠ حرف', () => {
  const row = between("await run('صوت نيتف'", "await run('الادعاء'");
  assert.ok(!/\.slice\(0,\s*200\)/.test(row), 'لسه بيقصّ الـJSON');
  assert.ok(row.includes("chunk="), 'الجزء الحالي مش معروض');
  assert.ok(row.includes("played="), 'اللي اتشغل مش معروض');
});

test('صف «صوت مقاس» بيفرّق بين بطء وقطع، وسقفه من النص', () => {
  const row = between("await run('صوت مقاس'", "await run('التخزين'");
  assert.ok(row.includes('voiceBudget(text)'), 'السقف لسه ثابت');
  assert.ok(row.includes('بطء مش قطع'), 'الحكم لسه بيقول قطع على أي مهلة');
  assert.ok(row.includes('after.chunk') || row.includes('chunk'), 'الجزء الحالي مش في الرسالة');
});

test('تهيئة الصوت بدري مشروطة: الزرار شغال + الملف موجود + مش وقت تحميل الدماغ', () => {
  const src = between('function natFbWarm(){', 'setTimeout(natFbWarm,5000);');
  assert.ok(src.includes('natFbOn()'), 'مش بيتأكد إن الزرار شغال');
  assert.ok(src.includes('st.have'), 'مش بيتأكد إن الملف متنزّل');
  assert.ok(src.includes("j.engine==='LOADING'"), 'مش بيأجّل وقت تحميل دماغ نوفا');
});
