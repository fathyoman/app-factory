/* المكتبة المشحونة (١٩ كتاب جوه الـAPK) بترجع للطريق — كبحث حقيقي.
 *
 * اللي بيتأكد منه: المشي بيرجّع مقطع فعلي، والرد بيقتبسه بمصدره (اسم الكتاب + العنوان)،
 * ومفيش أي جملة مكتوبة مسبقًا بتتعرض مكان الكتاب. لو مفيش مقطع، الصفحة تكمّل للموديل.
 * والذاكرة: «مالقيتش» مابقاش يتحط في سياق الموديل كأنه معلومة.
 *
 * اللي مابيتأكدش منه: إن BrainWalk نفسه بيلاقي المقاطع الصح في الكتب الحقيقية — ده بيتقاس
 * على الجهاز، والتستات دي على الشكل والمسارات.
 *
 * التشغيل: node --test ai-agent/shipped-books-search.test.mjs */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const require = createRequire(import.meta.url);
const k = require(join(here, 'nova-knowledge.js'));
const page = readFileSync(join(here, 'index.html'), 'utf8');

function noBigLibrary() {
  globalThis.window = globalThis;
  globalThis.NovaKnowledge = {
    status: () => JSON.stringify({ ready: false, state: 'not_downloaded' }),
    search: () => JSON.stringify({ ok: true, hits: [], why: 'no_match' })
  };
}
function bigLibraryHit() {
  globalThis.window = globalThis;
  globalThis.NovaKnowledge = {
    status: () => JSON.stringify({ ready: true, state: 'ready' }),
    search: () => JSON.stringify({ ok: true, hits: [{ conf: 0.9, title: 'الفتوحات', ord: 3, quote: 'نص من القاعدة الكبيرة' }] })
  };
}
function walk(hits) {
  return () => JSON.stringify({
    ok: true, inBooks: true, answeredFromBooks: true,
    citations: hits || [{ book: 'الفتوحات المكية', heading: 'باب الصبر', text: 'الصبر حبس النفس عن الجزع', coverage: 0.8 }]
  });
}

test('المكتبة الكبيرة مش موجودة: المشحونة بتاخد الدور بمقطع حقيقي ومصدره', async () => {
  noBigLibrary();
  const r = await k.answerAsync('الكتاب بيقول ايه في الصبر', { limit: 2 }, walk());
  assert.equal(r.via, 'search', 'الرد لازم يكون بحث');
  assert.equal(r.source, 'shipped');
  assert.ok(r.text.includes('«الصبر حبس النفس عن الجزع»'), 'المقطع نفسه مقتبس');
  assert.ok(r.text.includes('📖 الفتوحات المكية — باب الصبر'), 'المصدر مكتوب: الكتاب والعنوان');
  assert.ok(r.text.includes('مكتبة التصوف المشحونة'), 'بيقول أي مكتبة');
  assert.ok(!r.text.includes('مش هخترع'), 'مفيش نص جاهز');
});

test('المشي مالقاش حاجة: الصفحة تكمّل للموديل، مش رد جاهز', async () => {
  noBigLibrary();
  const r = await k.answerAsync('ازاي أعمل شاي', { limit: 2 }, () => JSON.stringify({ ok: true, inBooks: false, answer: 'السؤال ده مش موجود في الكتب اللي عندي.' }));
  assert.equal(r.via, 'model', 'مالقاش = الموديل');
  assert.ok(!String(r.text || '').includes('«'), 'مفيش اقتباس مخترع');
});

test('الجسر واقع أو المشي رمى: الموديل', async () => {
  noBigLibrary();
  const a = await k.answerAsync('حاجة في الكتب', {}, () => { throw new Error('boom'); });
  assert.equal(a.via, 'model');
  const b = await k.answerAsync('حاجة في الكتب', {}, null);
  assert.equal(b.via, 'model');
  const c = await k.answerAsync('حاجة في الكتب', {}, () => JSON.stringify({ ok: false, kind: 'NOJOB' }));
  assert.equal(c.via, 'model');
});

test('المكتبة الكبيرة موجودة وردت: المشحونة ماتتنادىش', async () => {
  bigLibraryHit();
  let called = 0;
  const r = await k.answerAsync('الرقية الشرعية', { limit: 2 }, () => { called++; return JSON.stringify({ ok: true, inBooks: true, citations: [{ book: 'x', text: 'y' }] }); });
  assert.equal(r.via, 'search');
  assert.equal(called, 0, 'المشحونة اتنادت والمكتبة الكبيرة موجودة');
  assert.ok(r.text.includes('نص من القاعدة الكبيرة'));
});

test('مقاطع المشحونة بتتاخد بالشكل الصح من JSON المشي', () => {
  const hits = k.shippedHits(JSON.stringify({ ok: true, inBooks: true, citations: [
    { book: 'كتاب أ', heading: 'فصل', text: '  نص   فيه مسافات  ' },
    { book: 'كتاب ب', text: '' }
  ] }));
  assert.equal(hits.length, 1, 'المقطع الفاضي بيتشال');
  assert.equal(hits[0].title, 'كتاب أ');
  assert.equal(hits[0].heading, 'فصل');
  assert.equal(hits[0].quote, 'نص فيه مسافات', 'المسافات بتتوحد');
});

test('الصفحة: مسار الكتب بيستنى answerAsync بجسر المهام، مش النداء المتزامن', () => {
  assert.match(page, /NovaKnowledgePage\.answerAsync\(_t,\{limit:2\}/, 'الصفحة لسه على النداء القديم');
  assert.match(page, /offlineJob\('books','',q,/, 'المشي مش عن طريق جسر المهام');
  assert.doesNotMatch(page, /NovaBrain\.askBooks\(/, 'نداء متزامن بيجمّد الصفحة');
});

test('الذاكرة: «مالقيتش» مابيتحطش في سياق الموديل', () => {
  assert.match(page, /_ma\.text&&!_ma\.miss/, 'الحقائق بتتحط من غير شرط على miss');
  assert.doesNotMatch(page, /مفيش موديل اشتغل على السؤال ده/, 'جملة «مفيش موديل اشتغل» لسه موجودة');
  assert.match(page, /function nvMemMiss\(q\)\{\s*return 'مالقيتش حاجة في كلامك المحفوظ/, 'nvMemMiss لسه بيرجّع نص');
});

/* ---- الشرط: المشي على الكتب بس لسؤال كتب، ومش على أمر ---- */
function fnOf(src, name) {
  const start = src.indexOf('function ' + name + '(');
  if (start < 0) { return null; }
  const end = src.indexOf('\n}', start);
  return end < 0 ? null : src.slice(start, end + 2);
}
const booksWord = /var BOOKS_WORD=[^;]*;/.exec(page);
const booksAskedSrc = fnOf(page, 'booksAsked');
const allowedSrc = fnOf(page, 'nvBooksWalkAllowed');

test('الأوامر ماتروحش للكتب: «فكرني بكرة الصبح» و«نزّل المكتبة» و«افتح التطبيق الفلاني»', () => {
  assert.ok(booksWord && booksAskedSrc && allowedSrc, 'دوال الشرط مش موجودة');
  const asked = new Function(booksWord[0] + '\n' + booksAskedSrc + '\nreturn booksAsked;')();
  for (const q of ['فكرني بكرة الصبح', 'نزّل المكتبة', 'افتح التطبيق الفلاني']) {
    assert.equal(asked(q), false, 'السؤال اتقرا سؤال كتب: ' + q);
  }
  assert.equal(asked('الكتاب بيقول ايه في الصبر'), true, 'سؤال الكتب نفسه مااتقراش');
});

test('الشرط بيقفل على الأمر حتى لو فيه كلمة كتاب', () => {
  assert.ok(allowedSrc, 'nvBooksWalkAllowed مش موجودة');
  const allowed = new Function(
    'booksAsked', 'nvMemIntent', 'nvDlCmd', 'nvAppsIntent', 'nvInitCommand', 'nvOtaDecision', 'nvRepairIntent',
    allowedSrc + '\nreturn nvBooksWalkAllowed;'
  )(
    () => true,            // الرسالة سؤال كتب
    () => false, () => true, // بس فيها «نزّل» → أمر
    () => false, () => false, () => null, () => false
  );
  assert.equal(allowed('نزّل كتاب الصبر'), false, 'أمر تنزيل عدّى على الكتب');
  const clean = new Function(
    'booksAsked', 'nvMemIntent', 'nvDlCmd', 'nvAppsIntent', 'nvInitCommand', 'nvOtaDecision', 'nvRepairIntent',
    allowedSrc + '\nreturn nvBooksWalkAllowed;'
  )(() => true, () => false, () => false, () => false, () => null, () => null, () => false);
  assert.equal(clean('الكتاب بيقول ايه في الصبر'), true, 'سؤال الكتب اتقفل');
});

test('الصفحة: مسار المشحونة مش بيتنفّذ على كل رسالة', () => {
  assert.match(page, /var _bookRoute=typeof nvBooksWalkAllowed==='function'&&nvBooksWalkAllowed\(_t\);/, 'الشرط مش على المسار');
  assert.match(page, /NovaKnowledgePage\.answerAsync&&_bookRoute/, 'المشي لسه بيتنادى من غير شرط');
  assert.match(page, /if\(typeof nvMemIntent==='function'&&nvMemIntent\(s\)\)\{return false;\}/, 'شرط التذكير مش في القايمة');
  assert.match(page, /nvDlCmd\(s\)\)\{return false;\}/, 'شرط التنزيل مش في القايمة');
  assert.match(page, /nvAppsIntent\(s\)\)\{return false;\}/, 'شرط فتح التطبيق مش في القايمة');
});

/* ---- v122: فعل الأمر بيقفل الباب، والكتب آخر مسار مش أوله ---- */
test('أفعال الأمر بتقفل مسار الكتب: نزّل/حمّل/افتح/شغّل', () => {
  const word = /var BOOKS_WORD=[^;]*;/.exec(page)[0];
  const asked = fnOf(page, 'booksAsked');
  const guard = fnOf(page, 'nvBooksWalkAllowed');
  const norm = 'function nvProjNorm(s){return String(s||"").replace(/[\\u064B-\\u0652\\u0670]/g,"").replace(/[أإآ]/g,"ا").replace(/ى/g,"ي");}';
  /* booksAsked لازم يكون الحقيقي، وnvProjNorm الحقيقي كمان */
  const real = new Function(
    'booksAsked', 'nvProjNorm', 'nvMemIntent', 'nvDlCmd', 'nvAppsIntent', 'nvInitCommand', 'nvOtaDecision', 'nvRepairIntent',
    guard + '\nreturn nvBooksWalkAllowed;'
  );
  const normFn = new Function(norm + '\nreturn nvProjNorm;')();
  const askedFn = new Function(word + '\n' + asked + '\nreturn booksAsked;')();
  const g = real(askedFn, normFn, () => false, () => false, () => false, () => false, () => null, () => false);
  for (const q of ['نزّل كتاب الصبر', 'نزّل لي كتاب عن الصبر', 'حمّل كتاب الصبر', 'افتح كتاب الصبر', 'شغّل كتاب']) {
    assert.equal(g(q), false, 'أمر عدّى على الكتب: ' + q);
  }
  assert.equal(g('الكتاب بيقول ايه في الصبر'), true, 'سؤال الكتب نفسه اتقفل');
  /* قرار حزمة مستنية: بيتنادى فعلًا مش كود ميت */
  const g2 = real(askedFn, normFn, () => false, () => false, () => false, () => false, () => 'apply', () => false);
  assert.equal(g2('الكتاب بيقول ايه'), false, 'قرار الحزمة مش بيمنع المشي');
});

test('nvOtaDecision في الـglobal scope، مش جوه دالة الإرسال', () => {
  assert.match(page, /^function nvOtaDecision\(txt\)\{/m, 'nvOtaDecision لسه جوه دالة الإرسال');
  assert.doesNotMatch(page, /^    function nvOtaDecision\(/m, 'نسخة متداخلة لسه موجودة');
});

test('ترتيب المسارات: بعد الأوامر، وقبل ما الواجهة تبدأ الدور', () => {
  const iDl = page.indexOf('nvDlConfirm(_t)||nvModelCmd(_t)');
  const iBusy = page.indexOf('if(busy||!ready){');
  const iKb = page.indexOf('reply==null&&_t&&!pendingAttach&&window.NovaKnowledgePage');
  const iMe = page.indexOf("addMsg('me',shown);");
  const iThink = page.indexOf("addMsg('bot','بيفكر')");
  /* أول novaSetBusy(true) **بعد** بلوك المكتبة: ده اللي بيقفل الشات في الدور. (كان بياخد أول
     واحدة في الملف كله، وأمر فحص الموديل بقى فيه novaSetBusy(true) جوّه دالته — v1360.) */
  const iBusySet = page.indexOf('novaSetBusy(true)', iKb);
  const iModel = page.indexOf("offlineJob('ask',_lsys,text,localBudget())");
  assert.ok(iDl > 0 && iBusy > 0 && iKb > 0 && iMe > 0 && iThink > 0 && iBusySet > 0 && iModel > 0, 'مسار مش موجود');
  assert.ok(iDl < iKb, 'مسار الأوامر بعد المكتبة');
  assert.ok(iBusy < iKb, 'المكتبة قبل بوابة الانشغال');
  assert.ok(iKb < iMe, 'المكتبة بعد ما رسالة فتحي اتضافت — هتتضاف مرتين');
  assert.ok(iKb < iThink, 'المكتبة بعد فقاعة «بيفكر» — هتفضل واقفة لو رجعت');
  assert.ok(iKb < iBusySet, 'المكتبة بعد novaSetBusy — الشات هيفضل مقفول');
  assert.ok(iKb < iModel, 'مسار المكتبة بعد الموديل');
  assert.match(page, /if\(reply==null&&_t&&!pendingAttach/, 'المكتبة مش محكومة بـreply');
  /* البلوك بيرجع من الدور: ممنوع يعمل busy أو فقاعة انتظار جوه نفسه. */
  const blk = page.slice(iKb, page.indexOf('addMsg(\'me\',shown);', iKb));
  assert.doesNotMatch(blk, /novaSetBusy/, 'البلوك بيلمس busy');
  assert.doesNotMatch(blk, /addMsg\('bot','بيفكر'\)/, 'البلوك بيعمل فقاعة انتظار');
});

test('شرط المكتبة بيمسك undefined كمان (reply بيتصرّح بعد البلوك)', () => {
  const iDecl = page.indexOf('var reply=null,lastErr=');
  const iKb = page.indexOf('reply==null&&_t&&!pendingAttach&&window.NovaKnowledgePage');
  assert.ok(iDecl > 0 && iKb > 0, 'سطر مش موجود');
  assert.ok(iKb < iDecl, 'البلوك بقى بعد تصريح reply — الشرط مش محتاج المسامحة');
  assert.match(page, /if\(reply==null&&_t/, 'الشرط لازم يكون == مش ===');
  assert.doesNotMatch(page.slice(iKb - 200, iKb + 120), /reply===null/, 'لسه فيه ===null');
});

test('تشغيل حقيقي: الشرط بيفتح و reply لسه undefined (زي وقت النداء)', () => {
  const i = page.indexOf('if(reply==null&&_t&&!pendingAttach');
  assert.ok(i > 0, 'سطر الشرط مش موجود');
  const lineEnd = page.indexOf('\n', i);
  const line = page.slice(i, lineEnd);
  const expr = line.slice(line.indexOf('if(') + 3, line.lastIndexOf('){'));
  const kb = { answerAsync: () => {} };
  const run = (src, replyVal) => new Function('reply', '_t', 'pendingAttach', 'window', 'NovaKnowledgePage', 'return !!(' + src + ');')(
    replyVal, 'الكتاب بيقول ايه في الصبر', false, { NovaKnowledgePage: kb }, kb
  );
  assert.equal(run(expr, undefined), true, 'البلوك لسه مش بيتنفّذ وreply undefined');
  assert.equal(run(expr, null), true, 'الشرط ما بيفتحش مع null');
  assert.equal(run(expr, 'رد جاهز'), false, 'الشرط بيفتح بعد ما الدور اتحسم');
  assert.equal(run('reply===null&&_t&&!pendingAttach&&window.NovaKnowledgePage', undefined), false,
    'الصيغة القديمة بقت شغالة؟ يبقى الشرط اتغيّر تاني');
});
