// فهرس الأدوات وسجل استخدامها، والاسترجاع قبل البناء. ٣١ تست.
//
// التشغيل: node --test ai-agent/nova-toolbook.test.mjs
//
// اللي التست بيقفله:
//   ١) الفهرس بيتقرا من السجلات الحقيقية (TOOLS وGATEKIND وNovaForge وNovaCompose) — مفيش
//      نسخة تانية من التعريفات جوه الملف.
//   ٢) السجل ما بيحفظش نص خطأ خام ولا باراميترات ولا كلام مستخدم، والمعرّفات المسجّلة بس؛
//      معرّف مش موجود (ومصدر ناقص) = صفر كتابة.
//   ٣) الرفض وانتظار الإذن والإلغاء والانقطاع حالات محايدة: ما بتزوّدش وما بتصفّرش، و٣
//      إخفاقات متتالية بتنبه، ومفيش تعطيل تلقائي، والسقف ما بيشيلش تنبيه قايم.
//   ٤) البحث قراءة بس: ما بينفّذش أداة، وما بيغيّرش مخزن ولا سجل أدوات ولا حالة؛ والمكرر
//      بيتعلّم على بصمة متطابقة بس، والتشابه بيتعرض للمستخدم يختار.
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import test from 'node:test';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '..');
const read = (p) => fs.readFileSync(path.join(ROOT, p), 'utf8');

const SRC = read('ai-agent/nova-toolbook.js');
const FORGE = read('ai-agent/nova-forge.js');
const COMPOSE = read('ai-agent/nova-compose.js');

const CLOUD = [{ function_declarations: [
  { name: 'send_telegram', description: 'x', parameters: { type: 'OBJECT', properties: {} } },
  { name: 'search_web', description: 'x', parameters: { type: 'OBJECT', properties: {} } }
] }];

function load(opts = {}) {
  const store = new Map();
  const writes = [];
  const ctx = vm.createContext({
    console,
    TOOLS: opts.tools === undefined ? JSON.parse(JSON.stringify(CLOUD)) : opts.tools,
    GATEKIND: opts.gatekind === undefined ? { send_telegram: 'irreversible', search_web: 'read' } : opts.gatekind
  });
  ctx.localStorage = {
    getItem: (k) => (store.has(k) ? store.get(k) : null),
    setItem: (k, v) => { writes.push(k); store.set(k, String(v)); },
    removeItem: (k) => store.delete(k)
  };
  vm.runInContext(FORGE, ctx);
  vm.runInContext(COMPOSE, ctx);
  vm.runInContext(SRC, ctx);
  return { T: ctx.NovaToolbook, F: ctx.NovaForge, C: ctx.NovaCompose, store, writes, ctx };
}

const GOOD_DEF = {
  v: 1, name: 'wird_chain', title_ar: 'سلسلة الورد', desc_ar: 'تحسب عدد الورد اليومي',
  keywords_ar: ['ورد'],
  params: [{ name: 'count', type: 'number' }],
  steps: [{ op: 'return', value: { op: '+', a: { var: 'count' }, b: { lit: 1 } } }]
};

/* ------------------------------------------------------------------ التحميل والشكل */

test('الموديول بيتحمّل، وبيعرّض الفهرس والسجل والاسترجاع', () => {
  const { T } = load();
  assert.equal(T.SCHEMA, 1);
  assert.equal(typeof T.index, 'function');
  assert.equal(typeof T.record, 'function');
  assert.equal(typeof T.recall, 'function');
  assert.equal(typeof T.beforeBuild, 'function');
  assert.equal(typeof T.create, 'function');
  assert.equal(T.ALERT_AT, 3);
  assert.deepEqual(Array.from(T.OUTCOMES), ['ok', 'fail', 'denied', 'pending', 'cancelled', 'aborted']);
});

test('مفيش كود حر ولا شبكة ولا تنفيذ في الملف', () => {
  for (const bad of ['eval(', 'new Function', 'fetch(', 'XMLHttpRequest', 'runTool', 'WebSocket']) {
    assert.ok(!SRC.includes(bad), 'الملف فيه ' + bad);
  }
});

test('مفيش نسخة تانية من تعريفات الأدوات: ولا اسم أداة سحابية مكتوب هنا', () => {
  for (const name of ['send_telegram', 'take_photo', 'search_web', 'build_app', 'send_whatsapp', 'open_app']) {
    assert.ok(!SRC.includes(name), 'الملف فيه اسم أداة مكتوب بإيد: ' + name);
  }
});

/* ------------------------------------------------------------------ الفهرس */

test('الفهرس بيقرا من TOOLS وGATEKIND وقت السؤال، مش من قايمة محفوظة', () => {
  const { T, ctx } = load();
  let ids = Array.from(T.index()).map((e) => e.id);
  assert.deepEqual(ids.sort(), ['search_web', 'send_telegram']);
  assert.equal(T.index().find((e) => e.id === 'send_telegram').kind, 'irreversible');
  assert.equal(T.index().find((e) => e.id === 'search_web').kind, 'read');

  // أداة جديدة اتضافت للسجل بعد التحميل — بتبان في الفهرس فورًا، من غير أي تسجيل.
  ctx.TOOLS[0].function_declarations.push({ name: 'take_photo', description: 'x', parameters: {} });
  ids = Array.from(T.index()).map((e) => e.id);
  assert.ok(ids.includes('take_photo'), 'الفهرس ما شافش الأداة الجديدة');
});

test('أداة نوعها مش في جدول الأنواع بتظهر بـ unknown، مش بتختفي', () => {
  const { T } = load({ tools: [{ function_declarations: [{ name: 'ghost_tool', parameters: {} }] }], gatekind: {} });
  const e = T.index().find((x) => x.id === 'ghost_tool');
  assert.ok(e);
  assert.equal(e.kind, 'unknown');
});

test('أدوات نوفا المصنوعة وأدوات المنطق بتدخل الفهرس من سجلاتها هي', () => {
  const { T, F, C } = load();
  const made = F.create({ template: 'counter', description: 'عداد القهوة', slots: { name: 'عداد القهوة' } });
  assert.ok(made.ok, 'الأداة ما اتصنعتش: ' + made.reason);
  const comp = C.define(GOOD_DEF);
  assert.ok(comp.ok, 'أداة المنطق ما اتعرفتش: ' + comp.why);

  const idx = T.index();
  const forge = idx.find((e) => e.source === 'forge');
  const compose = idx.find((e) => e.source === 'compose');
  assert.ok(forge && forge.id === F.declName(made.tool), 'أداة نوفا مش في الفهرس');
  assert.equal(forge.label, 'عداد القهوة');
  assert.equal(forge.template, 'counter');
  // وقت البناء الأصلي ظاهر في الفهرس، ومش وقت آخر استخدام.
  assert.ok(forge.madeAt > 0, 'madeAt مش في الفهرس');
  assert.equal(forge.madeAt, Number(made.tool.madeAt));
  assert.ok(compose.madeAt === 0 || compose.madeAt > 0);
  assert.ok(compose && compose.id === 'comp_wird_chain', 'أداة المنطق مش في الفهرس');
  assert.equal(compose.label, 'سلسلة الورد');
  // نوعها بيتستنتج من خطواتها عن طريق NovaCompose، مش من جدول الصفحة.
  assert.equal(compose.kind, 'read');
});

/* ------------------------------------------------------------------ السجل */

test('لكل أداة: آخر استخدام، النتيجة، وكود فشل محدود', () => {
  const { T } = load();
  const r = T.record('search_web', 'ok');
  assert.equal(r.ok, true);
  assert.equal(r.entry.out, 'ok');
  assert.equal(r.entry.code, '');
  assert.equal(r.entry.uses, 1);
  assert.ok(r.entry.at > 0);

  const f = T.record('search_web', 'fail', 'timeout');
  assert.equal(f.entry.out, 'fail');
  assert.equal(f.entry.code, 'timeout');
  assert.equal(f.entry.uses, 2);
  assert.equal(f.entry.fails, 1);

  assert.equal(T.entry('search_web').code, 'timeout');
  assert.equal(T.entry('مفيش_أداة_بالاسم_ده'), null);
});

test('كود الفشل محدود: أي نص تاني بيتحول لـ unknown وما بيتخزنش', () => {
  const { T, store } = load();
  T.record('search_web', 'fail', 'ECONNREFUSED at 10.0.0.4:8080 for Ahmed');
  assert.equal(T.entry('search_web').code, 'unknown');
  const raw = store.get(T.LOG_KEY);
  assert.ok(!raw.includes('ECONNREFUSED') && !raw.includes('Ahmed') && !raw.includes('10.0.0.4'));
  // نفس الحكاية لو الكود اتكتب بحروف كبيرة.
  T.record('search_web', 'fail', 'TIMEOUT');
  assert.equal(T.entry('search_web').code, 'timeout');
});

test('مفيش محتوى حساس بيتحفظ: لا نص خطأ، لا باراميترات، لا كلام مستخدم', () => {
  const { T, store } = load();
  T.record('send_telegram', 'fail', 'chat id 123456789 لـ ماما: "ابعت الفلوس"');
  T.record('send_telegram', 'ok');
  T.record('send_telegram', 'fail', { args: { text: 'كلام خاص جدًا' }, code: 'tool_error' });
  const raw = store.get(T.LOG_KEY);
  for (const secret of ['123456789', 'ماما', 'الفلوس', 'كلام خاص', 'args', 'text']) {
    assert.ok(!raw.includes(secret), 'السجل فيه محتوى ممنوع: ' + secret);
  }
  const keys = Object.keys(JSON.parse(raw)['send_telegram']).sort();
  assert.deepEqual(keys, ['alert', 'at', 'bad', 'code', 'fails', 'ok', 'okAt', 'out', 'uses']);
});

test('معرّف مش معرّف (نص حر) بيترفض بدل ما يتخزن', () => {
  const { T, store } = load();
  for (const bad of ['', 'عداد القهوة بتاعي', 'a b', '<script>', 'x'.repeat(200)]) {
    assert.equal(T.record(bad, 'ok').ok, false, 'اتقبل: ' + bad);
  }
  assert.equal(store.has(T.LOG_KEY), false, 'اتكتب سجل لمعرّف مرفوض');
});

test('معرّف شكله سليم بس مش مسجّل في الفهرس بيترفض وما بيتخزنش', () => {
  const { T, store } = load();
  const r = T.record('tool_that_never_existed', 'ok');
  assert.equal(r.ok, false);
  assert.equal(r.why, 'not_indexed');
  assert.equal(store.has(T.LOG_KEY), false, 'اتكتب سجل لمعرّف مش مسجّل');

  // والمسجّل بيمشي عادي.
  assert.equal(T.record('search_web', 'ok').ok, true);
  assert.equal(T.entry('search_web').uses, 1);
});

test('نتيجة مش من القايمة بتترفض، والسجل ما بيتغيّرش', () => {
  const { T } = load();
  assert.equal(T.record('search_web', 'نجحت').ok, false);
  assert.equal(T.entry('search_web'), null);
});

/* ------------------------------------------------------------------ التنبيه */

test('الرفض وانتظار الإذن والإلغاء والانقطاع محايدين: مابيزودوش ومابيصفّروش', () => {
  const { T } = load();
  T.record('send_telegram', 'fail', 'timeout');
  assert.equal(T.entry('send_telegram').fails, 1);

  // الحالة المحايدة بتسيب السلسلة زي ما هي: مش بتزيدها ومش بتصفّرها.
  for (const neutral of ['denied', 'pending', 'cancelled', 'aborted']) {
    const r = T.record('send_telegram', neutral);
    assert.equal(r.entry.out, neutral);
    assert.equal(r.entry.fails, 1, neutral + ' غيّرت عدّاد الإخفاقات');
    assert.equal(r.entry.bad, 1, neutral + ' اتضافت على إجمالي الفشل');
    assert.equal(r.alert, false);
  }

  // ١٠ رفض ورا بعض ما بيعملوش تنبيه من نفسهم.
  for (let i = 0; i < 10; i += 1) { T.record('send_telegram', 'denied'); }
  assert.deepEqual(Array.from(T.alerts()), []);
  assert.equal(T.entry('send_telegram').fails, 1);
});

test('الرفض في نص السلسلة ما بيمسحش التنبيه: فشل، فشل، رفض، فشل = تنبيه', () => {
  const { T } = load();
  T.record('send_telegram', 'fail', 'timeout');
  T.record('send_telegram', 'fail', 'timeout');
  const denied = T.record('send_telegram', 'denied');
  assert.equal(denied.entry.fails, 2, 'الرفض صفّر السلسلة');
  assert.equal(denied.alert, false);

  const third = T.record('send_telegram', 'fail', 'tool_error');
  assert.equal(third.entry.fails, 3);
  assert.equal(third.alert, true, 'التنبيه ما ظهرش بعد ٣ إخفاقات متتالية');
  assert.equal(third.firstAlert, true);
  assert.deepEqual(Array.from(T.alerts()), ['send_telegram']);

  // وتنبيه قايم قبل كده بيفضل قايم بعد رفض أو انتظار إذن.
  const keep = T.record('send_telegram', 'denied');
  assert.equal(keep.alert, true, 'الرفض شال التنبيه');
  assert.equal(T.entry('send_telegram').fails, 3);

  // النجاح الحقيقي بس هو اللي بيصفّر.
  const ok = T.record('send_telegram', 'ok');
  assert.equal(ok.entry.fails, 0);
  assert.equal(ok.alert, false);
});

test('٣ إخفاقات متتالية = تنبيه واحد، والنجاح بيصفّره', () => {
  const { T } = load();
  assert.equal(T.record('search_web', 'fail', 'timeout').firstAlert, false);
  assert.equal(T.record('search_web', 'fail', 'timeout').firstAlert, false);
  const third = T.record('search_web', 'fail', 'network');
  assert.equal(third.alert, true);
  assert.equal(third.firstAlert, true);
  assert.deepEqual(Array.from(T.alerts()), ['search_web']);

  // رابع وخامس: التنبيه شغال بس مش بيتكرر كحدث جديد.
  assert.equal(T.record('search_web', 'fail', 'timeout').firstAlert, false);
  assert.equal(T.record('search_web', 'fail', 'timeout').alert, true);

  T.record('search_web', 'ok');
  assert.deepEqual(Array.from(T.alerts()), []);
  assert.equal(T.entry('search_web').fails, 0);
});

test('مفيش تعطيل تلقائي: الأداة فاضلة في الفهرس بعد أي عدد إخفاقات', () => {
  const { T } = load();
  for (let i = 0; i < 10; i += 1) { T.record('search_web', 'fail', 'tool_error'); }
  const e = T.entry('search_web');
  assert.equal(e.fails, 10);
  assert.equal(e.bad, 10);
  assert.equal(e.alert, true);
  assert.ok(!('disabled' in e) && !('off' in e) && !('blocked' in e), 'في حقل تعطيل في السجل');
  assert.ok(T.index().some((x) => x.id === 'search_web'), 'الأداة اختفت من الفهرس');
});

/* ------------------------------------------------------------------ الحدود والحذف */

test('حد الحجم: العدد والبايتات، والأقدم استخدامًا بيتشال', () => {
  const many = [{ function_declarations: Array.from({ length: 500 }, (_, i) => ({ name: 'tool_' + i, parameters: {} })) }];
  const { T, store } = load({ tools: many, gatekind: {} });
  for (let i = 0; i < 500; i += 1) { T.record('tool_' + i, 'ok'); }
  const log = JSON.parse(store.get(T.LOG_KEY));
  assert.ok(Object.keys(log).length <= T.MAX_ENTRIES, 'العدد زاد: ' + Object.keys(log).length);
  assert.ok(store.get(T.LOG_KEY).length <= T.MAX_BYTES, 'الحجم زاد: ' + store.get(T.LOG_KEY).length);
  assert.ok(log['tool_499'], 'أحدث أداة اتشالت');
  assert.ok(!log['tool_0'], 'أقدم أداة فضلت');
});

test('حذف الأداة بيحذف سجلها، والتنضيف بيشيل اللي الأداة بتاعته اختفت', () => {
  const { T, store } = load();
  T.record('search_web', 'ok');
  T.record('send_telegram', 'ok');
  assert.equal(T.forget('search_web').removed, true);
  assert.equal(T.entry('search_web'), null);
  assert.ok(T.entry('send_telegram'));

  // أداة اتشالت من السجل بعد ما كان ليها سجل استخدام → prune بيشيلها.
  const log = JSON.parse(store.get(T.LOG_KEY));
  log['tool_that_died'] = { at: 1, out: 'ok', code: '', uses: 1, ok: 1, fails: 0, bad: 0, alert: false };
  store.set(T.LOG_KEY, JSON.stringify(log));

  const p = T.prune();
  assert.equal(p.held, false);
  assert.deepEqual(Array.from(p.removed), ['tool_that_died']);
  assert.ok(T.entry('send_telegram'));
  assert.deepEqual(Array.from(T.prune().removed), []);
});

test('مصدر ما اتقريش = مفيش حذف: prune بيمسك بدل ما يضيّع سجلات', () => {
  const { T, store, ctx } = load();
  T.record('search_web', 'ok');
  const log = JSON.parse(store.get(T.LOG_KEY));
  log['tool_from_a_source_that_failed'] = { at: 1, out: 'ok', code: '', uses: 1, ok: 1, fails: 0, bad: 0, alert: false };
  store.set(T.LOG_KEY, JSON.stringify(log));

  // سجل الأدوات السحابية نفسه بقى مش موجود → قراءة ناقصة.
  delete ctx.TOOLS;
  const p = T.prune();
  assert.equal(p.held, true, 'prune حذف على أساس قراءة ناقصة');
  assert.deepEqual(Array.from(p.removed), []);
  assert.ok(T.entry('tool_from_a_source_that_failed'), 'السجل اتشال مع إن المصدر ما اتقريش');
  assert.ok(T.entry('search_web'));

  // ولما المصدر يرجع، الحذف يحصل.
  ctx.TOOLS = JSON.parse(JSON.stringify(CLOUD));
  const again = T.prune();
  assert.equal(again.held, false);
  assert.deepEqual(Array.from(again.removed), ['tool_from_a_source_that_failed']);
});

/* ------------------------------------------------------------------ الاسترجاع */

test('الاسترجاع: نتيجة واحدة أو قايمة قصيرة أو مفيش', () => {
  const { T, F } = load();
  F.create({ template: 'counter', description: 'عداد القهوة', slots: { name: 'عداد القهوة' } });
  F.create({ template: 'checklist', description: 'قايمة السوق', slots: { name: 'قايمة السوق' } });

  const hit = T.recall('عداد القهوة');
  assert.ok(hit.match, 'ما لقيش الأداة');
  assert.equal(hit.match.label, 'عداد القهوة');
  assert.ok(hit.similar.length <= 3);

  const short = T.recall('عداد');
  assert.ok(short.similar.length <= 3, 'القايمة طويلة: ' + short.similar.length);

  const none = T.recall('طقس اسكندرية بكرة');
  assert.equal(none.match, null);
  assert.deepEqual(Array.from(none.similar), []);

  const empty = T.recall('');
  assert.equal(empty.match, null);
  assert.deepEqual(Array.from(empty.similar), []);
});

test('قبل البناء: تطابق مؤكد = duplicate، تشابه = similar، مفيش = none', () => {
  const { T, F, C } = load();
  const made = F.create({ template: 'counter', description: 'عداد القهوة', slots: { name: 'عداد القهوة' } });
  C.define(GOOD_DEF);

  // نفس القالب ونفس الاسم ونفس الخانات = نسخة مطابقة.
  const sameForge = T.beforeBuild({ kind: 'forge', template: 'counter', name: 'عداد القهوة',
    slots: made.tool.slots });
  assert.equal(sameForge.verdict, 'duplicate');
  assert.equal(sameForge.exact.id, F.declName(made.tool));

  // نفس القالب والاسم من غير خانات: ما نقدرش نجزم، فقريب مش مكرر.
  const noSlots = T.beforeBuild({ kind: 'forge', template: 'counter', name: 'عداد القهوة' });
  assert.equal(noSlots.verdict, 'similar');

  // نفس القالب ونفس الاسم بخانات مختلفة = قريب، مش نسخة مطابقة.
  const otherSlots = T.beforeBuild({ kind: 'forge', template: 'counter', name: 'عداد القهوة',
    slots: { name: 'عداد القهوة', unit: 'كوباية', initial: 5 } });
  assert.notEqual(otherSlots.verdict, 'duplicate', 'خانات مختلفة اتعلّمت مكرر');

  // نفس القالب باسم مختلف = قريب، مش نسخة مطابقة.
  const otherName = T.beforeBuild({ kind: 'forge', template: 'counter', name: 'عداد القهوة التانية' });
  assert.equal(otherName.verdict, 'similar');
  assert.equal(otherName.exact, null);

  // نفس التعريف بالظبط (بصمة متطابقة) = نسخة مطابقة.
  const identical = T.beforeBuild({ kind: 'compose', def: GOOD_DEF });
  assert.equal(identical.verdict, 'duplicate');
  assert.equal(identical.exact.id, 'comp_wird_chain');

  // نفس الاسم ببصمة مختلفة = قريب، مش مكرر.
  const sameName = JSON.parse(JSON.stringify(GOOD_DEF));
  sameName.steps = [{ op: 'return', value: { lit: 'حاجة تانية' } }];
  const byName = T.beforeBuild({ kind: 'compose', def: sameName });
  assert.equal(byName.verdict, 'similar', 'نفس الاسم ببصمة مختلفة اتعلّم مكرر');
  assert.equal(byName.exact, null);

  // نفس المنطق باسم ووصف جديدين = قريب بيتعرض للمستخدم، مش «مكرر».
  const clone = JSON.parse(JSON.stringify(GOOD_DEF));
  clone.name = 'wird_chain_2';
  clone.title_ar = 'سلسلة ورد تانية';
  const sameLogic = T.beforeBuild({ kind: 'compose', def: clone });
  assert.equal(sameLogic.verdict, 'similar', 'التشابه اتعلّم كمكرر');
  assert.equal(sameLogic.exact, null);
  assert.ok(Array.from(sameLogic.similar).some((e) => e.id === 'comp_wird_chain'),
    'نفس المنطق ما اتعرضش في القايمة القصيرة');

  // منطق مختلف = مش نسخة.
  const different = JSON.parse(JSON.stringify(GOOD_DEF));
  different.name = 'other_tool';
  different.title_ar = 'حاجة تانية خالص';
  different.steps = [{ op: 'return', value: { lit: 'تمام' } }];
  const fresh = T.beforeBuild({ kind: 'compose', def: different });
  assert.notEqual(fresh.verdict, 'duplicate');

  // أداة سحابية بنفس الاسم.
  assert.equal(T.beforeBuild({ kind: 'cloud', name: 'search_web' }).verdict, 'duplicate');
  assert.equal(T.beforeBuild({ kind: 'cloud', name: 'never_heard_of_it' }).verdict, 'none');

  // نص حر: عرض بس، ما يقدرش يجزم إن دي نفس الأداة.
  const byText = T.beforeBuild({ text: 'عداد القهوة' });
  assert.equal(byText.verdict, 'similar');
  assert.equal(byText.exact, null);
  assert.ok(Array.from(byText.similar).some((e) => e.label === 'عداد القهوة'));
});

test('البحث ما بينفّذش أداة، وما بيغيّرش سجل أدوات ولا حالة ولا يكتب أي حاجة', () => {
  const { T, F, C, store, writes } = load();
  F.create({ template: 'counter', description: 'عداد القهوة', slots: { name: 'عداد القهوة' } });
  C.define(GOOD_DEF);

  const registryBefore = JSON.stringify([...store.entries()]);
  const forgeToolsBefore = JSON.stringify(F.list());
  const composeToolsBefore = JSON.stringify(C.list());
  writes.length = 0;

  T.recall('عداد القهوة');
  T.beforeBuild({ kind: 'forge', template: 'counter', name: 'عداد القهوة' });
  T.beforeBuild({ kind: 'compose', def: GOOD_DEF });
  T.beforeBuild({ kind: 'cloud', name: 'search_web' });
  T.beforeBuild({ text: 'سلسلة الورد' });
  T.index();

  assert.deepEqual(writes, [], 'البحث كتب في المخزن: ' + writes.join(','));
  assert.equal(JSON.stringify([...store.entries()]), registryBefore, 'المخزن اتغيّر');
  assert.equal(JSON.stringify(F.list()), forgeToolsBefore, 'سجل أدوات نوفا اتغيّر');
  assert.equal(JSON.stringify(C.list()), composeToolsBefore, 'سجل أدوات المنطق اتغيّر');

  // ومفيش أي طريقة تنفيذ على السطح المصدَّر.
  for (const fn of ['run', 'execute', 'exec', 'runTool', 'call']) {
    assert.equal(typeof T[fn], 'undefined', 'السطح فيه ' + fn);
  }
});

test('الاسترجاع مابيديش إذن ومابيلمسش حالة الأداة', () => {
  const { T, F } = load();
  const made = F.create({ template: 'counter', description: 'عداد القهوة', slots: { name: 'عداد القهوة' } });
  const stateBefore = JSON.stringify(F.stateOf(made.tool.id));
  const decl = F.declName(made.tool);

  T.recall('عداد القهوة');
  T.beforeBuild({ kind: 'forge', template: 'counter', name: 'عداد القهوة' });

  assert.equal(JSON.stringify(F.stateOf(made.tool.id)), stateBefore, 'حالة الأداة اتغيّرت');
  assert.ok(!decl.includes(' '));
});

test('مصدر ناقص ومعرّف مش موجود = صفر كتابة، وverified معلومة قراءة بس', () => {
  const { T, F, ctx, store } = load();
  const made = F.create({ template: 'counter', description: 'عداد القهوة', slots: { name: 'عداد القهوة' } });
  const id = F.declName(made.tool);

  // قراءة كاملة: معرّف موجود → بيتسجل، والفهرس بيقول إنه متحقق.
  assert.equal(T.record(id, 'ok').ok, true);
  assert.equal(T.index().find((e) => e.id === id).verified, true);

  // سجل الأدوات السحابية مش موجود → قراءة ناقصة.
  delete ctx.TOOLS;
  assert.equal(T.index().find((e) => e.id === id).verified, false);

  // معرّف مجهول مع قراءة ناقصة: مفيش كتابة خالص.
  const before = store.get(T.LOG_KEY);
  const r = T.record('unknown_tool_x', 'ok');
  assert.equal(r.ok, false);
  assert.equal(r.why, 'index_incomplete');
  assert.equal(store.get(T.LOG_KEY), before, 'اتكتب سجل مع قراءة ناقصة');

  // وverified مش حقل في سجل الاستخدام.
  assert.ok(!('verified' in T.entry(id)), 'verified اتخزن في السجل');
});

test('آخر محاولة وآخر تشغيل ناجح حقلين منفصلين', () => {
  const { T } = load();
  T.record('search_web', 'ok');
  const okAt = T.entry('search_web').okAt;
  assert.ok(okAt > 0);

  T.record('search_web', 'denied');
  const e = T.entry('search_web');
  assert.equal(e.okAt, okAt, 'محاولة محايدة حرّكت وقت آخر نجاح');
  assert.ok(e.at >= okAt);
  assert.equal(e.out, 'denied');
});

test('الحجم بالسايتات مش بالحروف', () => {
  const { T } = load();
  assert.equal(T.byteLength('abc'), 3);
  assert.equal(T.byteLength('عربي'), 8, 'العربي لازم يتحسب بايتين للحرف');
  assert.equal(T.byteLength('aعb'), 4);
});

test('سقف التخزين ما بيشيلش تنبيه قايم قبل ما يشيل سجلات من غير تنبيه', () => {
  const many = [{ function_declarations: Array.from({ length: 200 }, (_, i) => ({ name: 'tool_' + i, parameters: {} })) }];
  const { T, store } = load({ tools: many, gatekind: {} });
  for (let i = 0; i < 3; i += 1) { T.record('tool_0', 'fail', 'timeout'); }
  assert.deepEqual(Array.from(T.alerts()), ['tool_0']);

  for (let i = 1; i < 200; i += 1) { T.record('tool_' + i, 'ok'); }
  const log = JSON.parse(store.get(T.LOG_KEY));
  assert.ok(log['tool_0'], 'التنبيه اتشال بالسقف');
  assert.equal(log['tool_0'].alert, true);
  assert.ok(Object.keys(log).length <= T.MAX_ENTRIES);
});

test('لما كل السجلات عندها تنبيه، السقف بيشيل الأقدم منهم ومابيكسرش', () => {
  const many = [{ function_declarations: Array.from({ length: 200 }, (_, i) => ({ name: 'tool_' + i, parameters: {} })) }];
  const { T, store } = load({ tools: many, gatekind: {} });
  const n = T.MAX_ENTRIES + 20;
  for (let i = 0; i < n; i += 1) {
    for (let k = 0; k < 3; k += 1) { T.record('tool_' + i, 'fail', 'timeout'); }
  }
  const log = JSON.parse(store.get(T.LOG_KEY));
  const ids = Object.keys(log);
  assert.ok(ids.length <= T.MAX_ENTRIES, 'العدد زاد: ' + ids.length);
  assert.ok(!log['tool_0'], 'أقدم تنبيه فضل');
  assert.ok(log['tool_' + (n - 1)], 'أحدث سجل اتشال');
  assert.ok(ids.every((id) => log[id].alert), 'فيه سجل مالوش تنبيه اتحفظ');
  assert.ok(T.byteLength(store.get(T.LOG_KEY)) <= T.MAX_BYTES, 'الحجم بالبايتات زاد');
});

test('سقف البايتات لوحده: العدد تحت الحد والحجم عدّى، فبيشيل الأقدم اللي مالوش تنبيه', () => {
  const many = [{ function_declarations: Array.from({ length: 6 }, (_, i) => ({ name: 'tool_' + i, parameters: {} })) }];
  const { T, store } = load({ tools: many, gatekind: {} });

  // سجل قديم كبير: عدد قليل بس حجمه عدّى السقف (زي سجل من نسخة قديمة بتخزّن نص).
  const big = 'ط'.repeat(3000);
  store.set(T.LOG_KEY, JSON.stringify({
    tool_0: { at: 1, okAt: 0, out: 'fail', code: big, uses: 1, ok: 0, fails: 1, bad: 1, alert: false },
    tool_1: { at: 2, okAt: 0, out: 'fail', code: big, uses: 1, ok: 0, fails: 3, bad: 3, alert: true },
    tool_2: { at: 3, okAt: 0, out: 'fail', code: big, uses: 1, ok: 0, fails: 1, bad: 1, alert: false }
  }));
  assert.ok(T.byteLength(store.get(T.LOG_KEY)) > T.MAX_BYTES, 'التمهيد مش أكبر من السقف');
  assert.ok(Object.keys(JSON.parse(store.get(T.LOG_KEY))).length < T.MAX_ENTRIES, 'العدد لازم يبقى تحت الحد');

  T.record('tool_3', 'ok');

  const raw = store.get(T.LOG_KEY);
  const log = JSON.parse(raw);
  assert.ok(T.byteLength(raw) <= T.MAX_BYTES, 'الحجم لسه أكبر من السقف: ' + T.byteLength(raw));
  assert.ok(!log['tool_0'], 'الأقدم اللي مالوش تنبيه فضل');
  assert.ok(log['tool_1'], 'التنبيه القايم اتشال بالسقف');
  assert.ok(log['tool_3'], 'السجل الجديد اتشال في نفس الكتابة');
  assert.ok(Object.keys(log).length >= 1);
});

/* ------------------------------------------------------------------ خزن بديل */

test('الخزن قابل للحقن: كل نسخة ليها سجلها', () => {
  const { T } = load();
  const a = new Map(), b = new Map();
  const mk = (m) => ({
    getItem: (k) => (m.has(k) ? m.get(k) : null),
    setItem: (k, v) => m.set(k, String(v)),
    removeItem: (k) => m.delete(k)
  });
  const one = T.create({ store: mk(a) });
  const two = T.create({ store: mk(b) });
  one.record('search_web', 'ok');
  assert.equal(one.entry('search_web').uses, 1);
  assert.equal(two.entry('search_web'), null);
  assert.equal(b.size, 0);
});

/* ------------------------------------------------------------------ تعليق الملف */

test('تعليق الملف بيقول صراحة إن البيانات مش مضمونة بعد مسح بيانات التطبيق', () => {
  const head = SRC.slice(0, SRC.indexOf('(function (root)'));
  assert.ok(head.includes('مسح بيانات التطبيق'), 'التعليق مش فيه تحذير مسح البيانات');
  assert.ok(head.includes('مش مصدر حقيقة'));
});
