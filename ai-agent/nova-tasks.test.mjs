/* طبقة المهام: الحالة بتتحفظ، الخطوات بأنواع، التحقق قبل التنفيذ، إعادة محاولة بعدد محدود، كشف
 * إنها واقفة، والكمال بعد ما التطبيق يتقفل.
 * اللي بيتأكد منه: السلوك ده كله على الوحدة نفسها في Node.
 * اللي مش بيتأكد منه: إن الشات بيعرضها صح على الموبايل — ده بيتشاف في رندر الصفحة. */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import test from 'node:test';

const require = createRequire(import.meta.url);
const PAGE = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const SRC = readFileSync(new URL('./nova-tasks.js', import.meta.url), 'utf8');

function freshStore() {
  const data = new Map();
  globalThis.localStorage = {
    getItem: (k) => (data.has(k) ? data.get(k) : null),
    setItem: (k, v) => data.set(k, String(v)),
    removeItem: (k) => data.delete(k),
  };
  return data;
}

function fresh() {
  const p = require.resolve('./nova-tasks.js');
  delete require.cache[p];
  return require('./nova-tasks.js');
}

test('الطلب اللي محتاج خطوتين بيتخطّط بخطوات بأنواع محددة', () => {
  freshStore();
  const T = fresh();
  const p = T.plan('احسب ١٧×٣ وبعدين اطرح ١١', 1);
  assert.equal(p.needed, true);
  assert.deepEqual(p.task.steps.map((s) => s.kind), ['calc', 'calc', 'compose']);
  assert.equal(p.task.steps[1].input.expr, 'PREV-(١١)', 'الخطوة التانية مبنية على نتيجة الأولى');
});

test('الطلب اللي خطوة واحدة مابيتخطفش من المسار العادي', () => {
  freshStore();
  const T = fresh();
  assert.equal(T.plan('احسب ٥+٥', 1).needed, false);
  assert.equal(T.plan('ازيك يا نوفا', 1).needed, false);
  assert.equal(T.turn('ازيك يا نوفا').handled, false);
});

test('التحقق بيحصل قبل التنفيذ مش بعده', () => {
  freshStore();
  const T = fresh();
  const order = [];
  const origVerify = T.kinds.calc.verify;
  const origRun = T.kinds.calc.run;
  T.kinds.calc.verify = function (i, c) { order.push('verify'); return origVerify(i, c); };
  T.kinds.calc.run = function (i, c) { order.push('run'); return origRun(i, c); };
  const task = T.plan('احسب ١٧×٣ وبعدين اطرح ١١', 1).task;
  T.run(task, {});
  const firstRun = order.indexOf('run');
  assert.ok(firstRun > 0, 'مفيش تنفيذ أصلًا');
  assert.equal(order.slice(0, firstRun).every((x) => x === 'verify'), true, 'تنفيذ قبل تحقق: ' + order.join(','));
});

test('خطوة اعتمادها مش موجود بترفض تتنفذ، والتحقق هو اللي بيوقفها', () => {
  freshStore();
  const T = fresh();
  let ran = 0;
  const origRun = T.kinds.calc.run;
  T.kinds.calc.run = function (i, c) { ran++; return origRun(i, c); };
  const task = T.plan('احسب ١٧×٣ وبعدين اطرح ١١', 1).task;
  task.cursor = 1; /* زي لو التطبيق اتقفل بعد الخطوة الأولى */
  T.run(task, {}); /* من غير ctx.prevCalc */
  assert.equal(ran, 0, 'الخطوة اتنفذت من غير اعتماد');
  assert.equal(task.state, 'stalled');
  assert.match(task.why, /مفيش نتيجة/);
});

test('إعادة المحاولة بعدد محدود، وبعدها واقفة مش بتلف', () => {
  freshStore();
  const T = fresh();
  let verifies = 0;
  const orig = T.kinds.calc.verify;
  T.kinds.calc.verify = function () { verifies++; return { ok: false, why: 'الفهرس مش موجود' }; };
  const task = T.plan('احسب ١٧×٣ وبعدين اطرح ١١', 1).task;
  T.run(task, {});
  assert.equal(verifies, T.MAX_ATTEMPTS, 'عدد المحاولات: ' + verifies);
  assert.equal(task.state, 'stalled');
  assert.equal(task.steps[0].attempts, T.MAX_ATTEMPTS);
  T.kinds.calc.verify = orig;
});

test('نفس الفشل مرتين = واقفة، ومش بتفضل تحاول', () => {
  freshStore();
  const T = fresh();
  const orig = T.kinds.calc.run;
  T.kinds.calc.run = function () { return { ok: false, why: 'نفس الغلط' }; };
  const task = T.plan('احسب ١٧×٣ وبعدين اطرح ١١', 1).task;
  T.run(task, {});
  assert.equal(task.state, 'stalled');
  assert.equal(task.why, 'نفس الغلط');
  assert.ok(task.steps[0].attempts <= T.MAX_ATTEMPTS);
  T.kinds.calc.run = orig;
});

test('الحالة بتتحفظ بعد كل خطوة، مش في الذاكرة بس', () => {
  freshStore();
  const T = fresh();
  const r = T.turn('احسب ١٧×٣ وبعدين اطرح ١١');
  assert.equal(r.task.state, 'done');
  const raw = globalThis.localStorage.getItem(T.KEY);
  assert.ok(raw, 'مفيش حاجة اتحفظت');
  const saved = JSON.parse(raw).task;
  assert.equal(saved.cursor, saved.steps.length);
  assert.equal(saved.reply, r.reply);
  assert.match(saved.reply, /النتيجة: 40/);
});

test('بعد ما التطبيق يتقفل، بتكمل من الخطوة اللي وقفت عندها', () => {
  freshStore();
  const T1 = fresh();
  const task = T1.plan('احسب ١٧×٣ وبعدين اطرح ١١', 1).task;
  /* نفّذ الخطوة الأولى بس، وبعدها «التطبيق اتقفل» */
  const ctx1 = { values: [] };
  task.steps[0].state = 'done';
  task.steps[0].value = T1.calc('١٧×٣').value;
  task.steps[0].verified = true;
  task.cursor = 1;
  task.state = 'running';
  T1.save(task);
  /* إعادة تحميل: نسخة جديدة من الوحدة بتقرا نفس التخزين */
  const T2 = fresh();
  const r = T2.resume();
  assert.ok(r && r.done, 'مفيش كمال بعد القفل');
  assert.equal(r.task.state, 'done');
  assert.match(r.reply, /النتيجة: 40/, 'النتيجة اتحسبت من القيمة المحفوظة: ' + r.reply);
  assert.equal(r.task.steps[0].ranAt === undefined, true, 'الخطوة الأولى اتنفذت تاني');
});

test('الخطوة اللي أثرها خارجي بتقف وتطلب موافقة قبل ما تشتغل', () => {
  freshStore();
  const T = fresh();
  let ran = 0;
  T.kinds.calc.effect = 'external';
  const task = T.plan('احسب ٢+٢ وبعدين اطرح ١', 1).task;
  task.steps[0].effect = 'external';
  const orig = T.kinds.calc.run;
  T.kinds.calc.run = function (i, c) { ran++; return orig(i, c); };
  T.run(task, {});
  assert.equal(ran, 0, 'خطوة خارجية اتنفذت من غير موافقة');
  assert.equal(task.state, 'awaiting-approval');
  task.steps[0].approved = true;
  T.run(task, {});
  assert.ok(ran > 0, 'حتى بعد الموافقة مفيش تنفيذ');
  T.kinds.calc.run = orig;
  T.kinds.calc.effect = 'none';
});

test('كل خطوة ليها تراجع بيرجّع المؤشر', () => {
  freshStore();
  const T = fresh();
  const r = T.turn('احسب ١٧×٣ وبعدين اطرح ١١');
  const lastCalc = r.task.steps[1];
  const u = T.undoStep(r.task, lastCalc.id);
  assert.equal(u.ok, true, u.why);
  assert.equal(lastCalc.state, 'undone');
  assert.equal(r.task.cursor, 1);
});

test('مفيش تنفيذ كود حر ولا شبكة جوّه الطبقة', () => {
  assert.ok(!/\beval\s*\(/.test(SRC), 'فيه eval');
  assert.ok(!/new\s+Function\s*\(/.test(SRC), 'فيه new Function');
  assert.ok(!/\bfetch\s*\(/.test(SRC), 'فيه fetch');
  assert.ok(!/XMLHttpRequest/.test(SRC), 'فيه XMLHttpRequest');
  assert.ok(!/import\s*\(/.test(SRC), 'فيه تحميل كود');
});

test('الطبقة موصولة بمسار الرد فعلًا، ومكمّلة بعد الفتح', () => {
  assert.match(PAGE, /<script src="nova-tasks\.js"><\/script>/, 'الملف مش محمّل في الصفحة');
  const sendAt = PAGE.indexOf('async function send(source){');
  assert.ok(sendAt > 0);
  const seg = PAGE.slice(sendAt, sendAt + 4000);
  assert.match(seg, /NovaTasks\.turn\(/, 'مسار الرد مش بينادي الطبقة');
  assert.ok(PAGE.indexOf('NovaTasks.turn(') < PAGE.indexOf('nvAskProvider(', sendAt), 'الطبقة بتتنادى بعد السحابة');
  assert.match(PAGE, /NovaTasks\.paint\(/, 'مفيش رسم لخطوات المهمة في الشات');
  assert.match(PAGE, /NovaTasks\.resume\(/, 'مفيش كمال بعد ما التطبيق يتقفل');
});

test('«قارن بين X وY» = بحثين محليين + مقارنة + تجميع', () => {
  freshStore();
  const T = fresh();
  globalThis.NovaKnowledgePage = { search: (q) => ({ hits: [{ text: 'نص عن ' + q, source: 'كتاب ' + q }] }) };
  const r = T.turn('قارن بين الصبر والشكر');
  assert.equal(r.handled, true);
  assert.deepEqual(r.task.steps.map((s) => s.kind), ['lookup', 'lookup', 'compare', 'compose']);
  assert.equal(r.task.state, 'done');
  assert.match(r.reply, /كتاب الصبر/);
  assert.match(r.reply, /كتاب الشكر/);
  assert.match(r.reply, /2 نتيجة بحث محلي/);
  delete globalThis.NovaKnowledgePage;
});

test('المقارنة من نتيجة بحث واحدة بترفض تتنفذ وتقول السبب', () => {
  freshStore();
  const T = fresh();
  const task = T.plan('قارن بين الصبر والشكر', 1).task;
  const cmp = task.steps[2];
  const v = T.kinds.compare.verify({}, { values: [{ kind: 'lookup', value: { text: 'واحد', source: 'كتاب' } }] });
  assert.equal(v.ok, false);
  assert.match(v.why, /الموجود 1/);
  assert.equal(T.kinds.compare.run({}, { values: [{ kind: 'lookup', value: { text: 'واحد' } }] }).ok, false);
  assert.equal(cmp.kind, 'compare');
});

test('سلسلة حسابية تلات خطوات بتتراكم على نتيجة اللي قبلها', () => {
  freshStore();
  const T = fresh();
  const r = T.turn('احسب ٢+٣ وبعدين اضرب في ٤ وبعدين اطرح ١');
  assert.equal(r.task.steps.map((s) => s.kind).join(','), 'calc,calc,calc,compose');
  assert.match(r.reply, /النتيجة: 19/, r.reply);
});

test('خطوات مخلوطة: بحث محلي بعدين حساب', () => {
  freshStore();
  const T = fresh();
  globalThis.NovaKnowledgePage = { search: (q) => ({ hits: [{ text: 'نص', source: 'كتاب' }] }) };
  const p = T.plan('دوّر في الكتب عن الصبر وبعدين احسب ٣×٤', 1);
  assert.equal(p.needed, true);
  assert.deepEqual(p.task.steps.map((s) => s.kind), ['lookup', 'calc', 'compose']);
  delete globalThis.NovaKnowledgePage;
});
