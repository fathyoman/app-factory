// ربط مكتبة الأدوات بالشاشة: التحميل، سطر «آخر تشغيل ناجح»، تسجيل النتيجة عند
// خروج runToolCore، والاقتراح قبل البناء.
//
// التشغيل: node --test ai-agent/toolbook-wiring.test.mjs
//
// اللي بيتأكد منه:
//  - المكتبة محمّلة في الصفحة بعد نوفا-كومبوز (اللي بتقرا سجلها).
//  - «آخر تشغيل ناجح» بيظهر من okAt بس، و«غير متاح» لما مفيش نجاح — محاولة مش نجاح.
//  - السجل عند خروج runToolCore فيه معرّف + حالة + كود محدود، ومفيش args ولا نص خطأ
//    ولا كلام مستخدم ولا أي مفتاح زيادة.
//  - الرفض مش فشل: ما بيزوّدش عدّاد الإخفاقات وما بيصفّرش السلسلة.
//  - كل تشغيل بيكتب مرة واحدة، والتكرار الملغي ما بيكتبش خالص.
//  - الاقتراح قبل البناء قراءة بس: ما بيبنيش، ما بينفّذش، ما بيغيّرش حالة ولا إذن.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const HERE = dirname(fileURLToPath(import.meta.url));
const PAGE = fs.readFileSync(join(HERE, 'index.html'), 'utf8');
const LIB = fs.readFileSync(join(HERE, 'nova-toolbook.js'), 'utf8');

const H0 = '/* ===== مكتبة الأدوات: سطر «آخر تشغيل ناجح» والاقتراح قبل البناء =====';
const H1 = '/* الأداة اللي الموديل بيناديها: make_tool.';
const C0 = 'async function runToolCore(name,args,opts){';
const C1 = '/* عقد نتيجة الأداة: كل دقيقة';
const F0 = 'async function nvForgeMake(a){';
const F1 = 'function nvForgeMyTools(a){';
const D0 = 'async function nvDefineToolLocal(a){';
const D1 = 'function nvEffectDescribe(toolTitle,effect){';

function between(a, b) {
  const i = PAGE.indexOf(a);
  const j = PAGE.indexOf(b, i + a.length);
  assert.ok(i > 0, 'missing anchor: ' + a.slice(0, 40));
  assert.ok(j > i, 'missing end anchor: ' + b.slice(0, 40));
  return PAGE.slice(i, j);
}
const HELPERS = between(H0, H1);
const CORE = between(C0, C1);
/* ٢٧ ديسمبر: الأداة بترجّع غلاف، فالصندوق محتاج الغلاف الحقيقي من الصفحة. */
/* النص اللي المستخدم بيشوفه: من الغلاف لو رجّع غلاف، وإلا النص نفسه. */
const tx = (v) => (v && typeof v === 'object' && typeof v.text === 'string') ? v.text : String(v);
const ENVSRC = PAGE.slice(PAGE.indexOf('var NV_TOOL_CODES='), PAGE.indexOf('function nvToolOutcomeOf('));
const FORGE_MAKE = between(F0, F1);
const DEFINE_LOCAL = between(D0, D1);

function store() {
  const m = new Map();
  return {
    getItem: (k) => (m.has(k) ? m.get(k) : null),
    setItem: (k, v) => m.set(k, String(v)),
    removeItem: (k) => m.delete(k),
    dump: () => { const o = {}; m.forEach((v, k) => { o[k] = v; }); return o; }
  };
}

/* الصفحة بتشغّل المكتبة والدوال الجديدة في نفس النطاق؛ التست بيعمل نفس الحاجة. */
function page(opts) {
  const o = opts || {};
  const c = vm.createContext({ console, setTimeout, clearTimeout, Date, JSON, Math });
  c.window = c;
  const st = o.store || store();
  c.localStorage = st;
  c.__novaToolbookStore = st;
  c.TOOLS = o.TOOLS || [{ function_declarations: [{ name: 'nv_demo' }, { name: 'nv_other' }] }];
  c.GATEKIND = o.GATEKIND || { nv_demo: 'read', nv_other: 'write' };
  c.NovaForge = o.NovaForge || { list: () => [], declName: (r) => 'forge_' + r.template + '_' + String(r.id || 'x'), norm: (s) => String(s == null ? '' : s).toLowerCase().trim() };
  c.NovaCompose = o.NovaCompose || { list: () => [], declName: (r) => 'comp_' + ((r.def || {}).name || '') };
  vm.runInContext(LIB + '\n;globalThis.NovaToolbook=NovaToolbook;', c);
  vm.runInContext(HELPERS, c);
  return c;
}

/* ===== التحميل ===== */

test('nova-toolbook.js محمّلة في الصفحة بعد نوفا-كومبوز', () => {
  const tag = '<script src="nova-toolbook.js"></script>';
  assert.equal(PAGE.split(tag).length - 1, 1, 'لازم تحميل واحد بالظبط');
  assert.ok(fs.existsSync(join(HERE, 'nova-toolbook.js')), 'الملف نفسه لازم يكون موجود');
  const iCompose = PAGE.indexOf('<script src="nova-compose.js"></script>');
  const iTool = PAGE.indexOf(tag);
  const iForge = PAGE.indexOf('<script src="nova-forge.js"></script>');
  assert.ok(iCompose > 0 && iTool > iCompose, 'بعد نوفا-كومبوز');
  assert.ok(iForge < iTool, 'وبعد نوفا-فورج كمان، لأن السجل بيقرا من الاتنين');
});

/* ===== آخر تشغيل ناجح ===== */

test('«آخر تشغيل ناجح» من okAt بس، ومحاولة مش نجاح', () => {
  const c = page();
  assert.equal(c.nvToolbookLastOk('nv_demo'), 'غير متاح', 'مفيش سجل لسه');

  c.NovaToolbook.record('nv_demo', 'fail', 'tool_error');
  assert.equal(c.nvToolbookLastOk('nv_demo'), 'غير متاح', 'فشل مش نجاح');

  c.NovaToolbook.record('nv_demo', 'denied');
  assert.equal(c.nvToolbookLastOk('nv_demo'), 'غير متاح', 'الرفض مش نجاح');

  const r = c.NovaToolbook.record('nv_demo', 'ok');
  const e = c.NovaToolbook.entry('nv_demo');
  const want = c.nvToolbookWhen(e.okAt);
  assert.ok(r.ok && e.okAt > 0);
  assert.equal(c.nvToolbookLastOk('nv_demo'), want);
  assert.match(want, /^\d{2}\/\d{2}\/\d{4} \d{2}:\d{2}$/);

  assert.equal(c.nvToolbookLastOk('nv_not_there'), 'غير متاح');
  assert.equal(c.nvToolbookLastOk(''), 'غير متاح');
});

test('السطر مركّب في صفوف القوالب والمحلية وفي ملخّص الشاشة', () => {
  assert.ok(FORGE_MAKE.length > 0);
  const rows = between('function forgeRow(r)', 'function renderForge(');
  assert.ok(rows.includes("'آخر تشغيل ناجح: '+nvToolbookLastOk(NovaForge.declName(r))"),
    'صف القالب لازم يعرض السطر');
  assert.ok(rows.includes("NovaForge.madeLabel(r)+' · '+t.name"), 'السطر القديم ما اتشالش');

  const render = between('function renderForge(', 'function openForge(');
  assert.ok(render.includes("'آخر تشغيل ناجح: '+nvToolbookLastOk(t.decl)"),
    'صف الأداة المحلية لازم يعرض السطر');
  assert.ok(render.includes("ds.textContent=String((t.def&&t.def.desc_ar)||'')"), 'الوصف ما اتشالش');
  assert.ok(render.includes("'آخر تشغيل ناجح: «'"), 'الشاشة نفسها فيها السطر');
  assert.ok(render.includes('list.length?('), 'ملخّص «عندك N أداة» ما اتشالش');
});

/* ===== تسجيل النتيجة عند الخروج ===== */

function corePage(opts) {
  const o = opts || {};
  const c = page(o);
  /* ٢٧ ديسمبر: العقد بقى إن الأداة بترجّع غلاف. التستات دي بتقيس السلوك (سجل/رفض/فشل/نجاح)،
     فبتغذّي غلاف — والافتراضي نجاح صريح مش نص خام. */
  const inner = o.runToolInner || (async () => ({ ok: true, code: 'ok', text: 'تم' }));
  c.runToolInner = async (n, a) => {
    const r = await inner(n, a);
    /* undefined/الدوال بتفضل زي ما هي: undefined معناها «مفيش أداة»، مش نص «undefined». */
    if (r === undefined || r === null) return r;
    if (typeof r === 'object') return r;
    return c.nvToolOk(String(r));
  };
  c.gateKind = o.gateKind || ((n) => (n === 'nv_demo' ? 'read' : 'write'));
  c.ledgerKey = (n, a) => n + ':' + JSON.stringify(a || {});
  c.TASKLEDGER = o.TASKLEDGER || {};
  c.gateNote = () => {};
  c.nvLog = () => {};
  c.nvRecord = () => {};
  c.dryOn = () => false;
  c.DRYSIDE = {};
  c.DRYREAD = {};
  c.GATECHECK = o.GATECHECK || {};
  c.gateSnap = () => null;
  c.gateRestore = () => true;
  c.gateBroken = () => '';
  vm.runInContext(ENVSRC + '\n' + CORE + '\n;globalThis.runToolCore=runToolCore;', c);
  return c;
}

test('خروج runToolCore بيسجّل: نجاح، رفض، وفشل بكود محدود', async () => {
  const c = corePage({ GATECHECK: { nv_other: () => 'مش مسموح دلوقتي' } });
  const out = await c.runToolCore('nv_demo', { q: 'حاجة' });
  assert.equal(String(out), 'تم');
  let e = c.NovaToolbook.entry('nv_demo');
  assert.equal(e.out, 'ok');
  assert.ok(e.okAt > 0 && e.fails === 0 && e.uses === 1);

  const refused = await c.runToolCore('nv_other', { q: 'حاجة' });
  assert.equal(String(refused), 'مش مسموح دلوقتي');
  e = c.NovaToolbook.entry('nv_other');
  assert.equal(e.out, 'denied');
  assert.equal(e.code, '');
  assert.equal(e.okAt, 0);
  assert.equal(e.fails, 0, 'الرفض مش فشل');

  const c2 = corePage({ runToolInner: async () => { throw new Error('اتكسر'); } });
  await assert.rejects(() => c2.runToolCore('nv_demo', {}));
  const f = c2.NovaToolbook.entry('nv_demo');
  assert.equal(f.out, 'fail');
  assert.equal(f.code, 'tool_error');
  assert.equal(f.fails, 1);
  assert.equal(f.okAt, 0, 'الفشل مش نجاح');
});

test('أداة رجّعت غلاف فشل ما بتعدّيش نجاح ولا بتسجّل «آخر تشغيل ناجح»', async () => {
  /* ٢٧ ديسمبر (بوابة): ده اللي التست القديم كان بيحميه بالعكس — أداة فشلها صريح لازم تتسجل فشل. */
  const c = corePage({});
  c.runToolInner = async () => c.nvToolFail('missing_bridge', 'الجسر مش في النسخة دي من التطبيق.');
  await c.runToolCore('nv_demo', {});
  const e = c.NovaToolbook.entry('nv_demo');
  assert.equal(e.out, 'fail', 'فشل الغلاف اتسجل نجاح');
  /* مكتبة السجل ليها مجموعة أكوادها؛ اللي بيتقاس هنا إن الفشل ما بقاش نجاح ولا «آخر تشغيل ناجح». */
  assert.ok(['missing_bridge', 'unknown'].includes(e.code), 'الكود ضاع: ' + e.code);
  assert.equal(e.okAt, 0, 'اتسجل «آخر تشغيل ناجح» على فشل');
  assert.equal(e.fails, 1);
});

test('السجل ما بيحملش أي بيانات: لا args ولا نص خطأ ولا كلام مستخدم', async () => {
  const secretArgs = { q: 'كلمة سر المستخدم', note: 'حاجة خاصة' };
  const secretErr = 'فشل فيه كلام المستخدم بالحرف';
  const c = corePage({ runToolInner: async () => { throw new Error(secretErr); } });
  await assert.rejects(() => c.runToolCore('nv_demo', secretArgs));
  await c.runToolCore('nv_demo', secretArgs).catch(() => {});
  const dump = JSON.stringify(c.localStorage.dump());
  assert.ok(dump.length > 2, 'فيه سجل مكتوب');
  for (const bad of ['كلمة سر المستخدم', 'حاجة خاصة', secretErr, '"q"', '"note"', '"args"']) {
    assert.equal(dump.includes(bad), false, 'اتخزن: ' + bad);
  }
  const log = JSON.parse(c.localStorage.dump()['nova.toolbook.log.v1']);
  const allowed = ['at', 'okAt', 'out', 'code', 'uses', 'ok', 'fails', 'bad', 'alert'];
  Object.keys(log).forEach((id) => {
    Object.keys(log[id]).forEach((k) => assert.ok(allowed.includes(k), 'مفتاح غريب: ' + k));
  });
});

test('كل تشغيل بيكتب مرة واحدة، والتكرار الملغي ما بيكتبش', async () => {
  const c = corePage();
  await c.runToolCore('nv_demo', { q: 'x' });
  const log = JSON.parse(c.localStorage.dump()['nova.toolbook.log.v1']);
  assert.deepEqual(Object.keys(log), ['nv_demo']);
  assert.equal(log.nv_demo.uses, 1);

  /* أداة كتابة اتعملت في المهمة دي: المرة التانية بترجع جملة ومفيش تسجيل جديد. */
  await c.runToolCore('nv_other', { q: 'y' });
  const before = c.localStorage.dump()['nova.toolbook.log.v1'];
  const again = await c.runToolCore('nv_other', { q: 'y' });
  assert.match(again, /اتعمل خلاص/);
  assert.equal(c.localStorage.dump()['nova.toolbook.log.v1'], before, 'مفيش تكرار سجل');
  assert.equal(JSON.parse(before).nv_other.uses, 1);
});

test('٣ إخفاقات ورا بعض = تنبيه، والرفض ما بيصفّرش السلسلة', async () => {
  const c = corePage({ runToolInner: async () => { throw new Error('boom'); } });
  for (let i = 0; i < 3; i += 1) {
    await assert.rejects(() => c.runToolCore('nv_demo', {}));
  }
  let e = c.NovaToolbook.entry('nv_demo');
  assert.equal(e.fails, 3);
  assert.equal(e.alert, true);
  assert.equal(Array.from(c.NovaToolbook.alerts()).join(','), 'nv_demo');

  let refuse = false, boom = true;
  const c2 = corePage({
    gateKind: () => 'write',
    GATECHECK: { nv_demo: () => (refuse ? 'لأ، محتاج إذن' : '') },
    runToolInner: async () => { if (boom) { throw new Error('boom'); } return 'تم'; }
  });
  for (let i = 0; i < 3; i += 1) { await assert.rejects(() => c2.runToolCore('nv_demo', {})); }
  refuse = true;
  const refused = await c2.runToolCore('nv_demo', {});
  assert.equal(String(refused), 'لأ، محتاج إذن');
  e = c2.NovaToolbook.entry('nv_demo');
  assert.equal(e.fails, 3, 'الرفض ما بيزوّدش وما بيصفّرش');
  assert.equal(e.alert, true, 'التنبيه بيفضل شغال');

  refuse = false; boom = false;
  await c2.runToolCore('nv_demo', { q: 1, w: 2 });
  e = c2.NovaToolbook.entry('nv_demo');
  assert.equal(e.fails, 0, 'النجاح الحقيقي بس بيصفّر');
  assert.equal(e.alert, false);
});

/* ===== الاقتراح قبل البناء ===== */

function forgePage(opts) {
  const o = opts || {};
  const created = [];
  /* نفس اللي فورج بيعمله: القالب بيتحل من النص لو مش مبعوت، والخانات بتتكمّل
     بالقيم الافتراضية قبل الحفظ. الربط لازم يسأل بنفس الشكل ده. */
  const slotsFor = (tpl, text, g) => {
    const given = g && typeof g === 'object' ? g : {};
    return { name: String(given.name || 'أداة'), icon: String(given.icon || '🔢'),
      color: String(given.color || '#123456'), unit: String(given.unit || 'مرة'),
      initial: given.initial != null ? Number(given.initial) : 0, step: 1 };
  };
  const NovaForge = o.NovaForge || {
    list: () => o.tools || [],
    declName: (r) => 'forge_' + r.template + '_' + String(r.id || 'x'),
    norm: (s) => String(s == null ? '' : s).toLowerCase().trim(),
    pick: (text) => ({ id: /عداد|عدّاد/.test(String(text || '')) ? 'counter' : '', options: [] }),
    slotsFor,
    create: (spec) => { created.push(spec); return { ok: true, tool: { id: 'abc123', template: spec.template, slots: spec.slots } }; },
    template: () => ({ name: 'عدّاد' }),
    MAX_TOOLS: 12
  };
  const c = page({ NovaForge });
  c.created = created;
  c.__confirm = o.confirm === undefined ? false : o.confirm;
  c.__asked = 0;
  c.confirmCard = async () => { c.__asked += 1; return c.__confirm; };
  vm.runInContext(ENVSRC + '\n' + FORGE_MAKE + '\n;globalThis.nvForgeMake=nvForgeMake;', c);
  return c;
}

test('قبل البناء: تطابق مؤكد يعرض «عندك أداة تعمل كده» وما بيبنيش', async () => {
  const slots = { name: 'عداد', icon: '🔢', color: '#123456', unit: 'مرة', initial: 0, step: 1 };
  const tool = { id: 'r1abc123', template: 'counter', slots, madeAt: 1766500000000 };
  const c = forgePage({ tools: [tool] });
  const before = JSON.stringify(c.localStorage.dump());
  const out = tx(await c.nvForgeMake({ template: 'counter', name: 'عداد', unit: 'مرة', description: 'عداد' })); /* نص الغلاف: التست بيقيس النص، وعدم البناء بيتقاس بـcreated/localStorage */
  assert.match(out, /عندك أداة تعمل كده/);
  assert.match(out, /عداد/, 'الاسم في العرض');
  assert.equal(c.created.length, 0, 'ما بناش حاجة');
  assert.equal(JSON.stringify(c.localStorage.dump()), before, 'ما غيّرش سجل ولا حالة');
});

test('قبل البناء: تشابه يعرض لحد ٣ اقتراحات بالاسم والمصدر وتاريخ البناء', async () => {
  const mk = (id, name, madeAt) => ({ id, template: 'counter', madeAt,
    slots: { name, icon: '🔢', color: '#123456', unit: 'مرة', initial: 0, step: 1 } });
  const tools = [mk('r1abc111', 'عداد مية', 1766500000000), mk('r1abc222', 'عداد تسبيح', 1766400000000),
    mk('r1abc333', 'عداد ورد', 1766300000000), mk('r1abc444', 'عداد صيام', 1766200000000)];
  const c = forgePage({ tools });
  const out = tx(await c.nvForgeMake({ template: 'counter', name: 'عداد جديد', description: 'عداد' })); /* نص الغلاف: التست بيقيس النص، وعدم البناء بيتقاس بـcreated/localStorage */
  assert.match(out, /قبل ما أبني/);
  assert.equal(c.created.length, 0, 'من غير تأكيد ما بناش حاجة');
  assert.equal(c.__asked, 1, 'التشابه بيسأل مرة واحدة');
  const shown = (out.match(/«/g) || []).length;
  assert.ok(shown >= 2 && shown <= 6, 'الاقتراحات محدودة بـ٣ (' + shown + ' علامة)');
  assert.match(out, /صنعتها نوفا/, 'المصدر');
  assert.match(out, /بُنيت \d{2}\/\d{2}\/\d{4}/, 'تاريخ البناء');
});

test('قبل البناء: مفيش اقتراح = البناء بيكمل عادي', async () => {
  const c = forgePage({ tools: [] });
  const out = tx(await c.nvForgeMake({ template: 'counter', name: 'عداد', description: 'عداد' })); /* نص الغلاف: التست بيقيس النص، وعدم البناء بيتقاس بـcreated/localStorage */
  assert.equal(c.created.length, 1, 'بنى لما مفيش اقتراح');
  assert.match(out, /اتصنعت أداة/);
});

test('قبل البناء في الأداة المحلية: نفس التعريف ما بيتبنيش تاني', async () => {
  const def = { v: 1, name: 'water_log', title_ar: 'سجل ماء', desc_ar: 'بيسجل', keywords_ar: ['ماء'], params: [], steps: [] };
  let defined = 0;
  const c = page({
    NovaCompose: {
      list: () => [{ decl: 'comp_water_log', def, fp: 'fp_water_log', madeAt: 1766500000000 }],
      declName: (r) => 'comp_' + ((r.def || {}).name || ''),
      fingerprint: (d) => 'fp_' + String((d || {}).name || ''),
      validate: (d) => ({ ok: true, def: d, caps: { calls: [], stateWrite: false } }),
      trial: async () => { throw new Error('ما المفروضش نوصل للتجربة'); },
      define: () => { defined += 1; return { ok: true, tool: { def } }; }
    }
  });
  c.confirmCard = async () => { throw new Error('ما المفروضش نسأل على إنشاء'); };
  vm.runInContext(ENVSRC + '\n' + DEFINE_LOCAL + '\n;globalThis.nvDefineToolLocal=nvDefineToolLocal;', c);
  const out = tx(await c.nvDefineToolLocal({ definition: JSON.stringify(def) })); /* نص الغلاف: التست بيقيس النص، وعدم البناء بيتقاس بـcreated/localStorage */
  assert.match(out, /عندك أداة تعمل كده/);
  assert.equal(defined, 0, 'ما عرّفش حاجة');
});

test('قبل البناء في الأداة المحلية: تشابه بيعرض الاقتراح وما بينفّذش', async () => {
  const existing = { v: 1, name: 'water_log', title_ar: 'سجل ماء', desc_ar: 'بيسجل', keywords_ar: ['ماء'], params: [], steps: [] };
  const wanted = { v: 1, name: 'water_log2', title_ar: 'سجل ماء تاني', desc_ar: 'بيسجل', keywords_ar: ['ماء'], params: [], steps: [] };
  let defined = 0, executed = 0;
  const c = page({
    NovaCompose: {
      list: () => [{ decl: 'comp_water_log', def: existing, fp: 'fp_water_log', madeAt: 1766500000000 }],
      declName: (r) => 'comp_' + ((r.def || {}).name || ''),
      fingerprint: (d) => 'fp_' + String((d || {}).name || ''),
      validate: (d) => ({ ok: true, def: d, caps: { calls: [], stateWrite: false } }),
      trial: async () => { executed += 1; return { ok: true, text: '' }; },
      define: () => { defined += 1; return { ok: true, tool: { def: wanted } }; },
      run: () => { executed += 1; }
    }
  });
  c.confirmCard = async () => false;
  vm.runInContext(ENVSRC + '\n' + DEFINE_LOCAL + '\n;globalThis.nvDefineToolLocal=nvDefineToolLocal;', c);
  const out = tx(await c.nvDefineToolLocal({ definition: JSON.stringify(wanted) })); /* نص الغلاف: التست بيقيس النص، وعدم البناء بيتقاس بـcreated/localStorage */
  assert.match(out, /قبل ما أبني/);
  assert.match(out, /سجل ماء/);
  assert.equal(defined, 0);
  assert.equal(executed, 0, 'الاقتراح ما بينفّذش حاجة');
});

test('التشابه ما بيقفلش الطريق: بالتأكيد الصريح البناء بيكمّل', async () => {
  const mk = (id, name, madeAt) => ({ id, template: 'counter', madeAt,
    slots: { name, icon: '🔢', color: '#123456', unit: 'مرة', initial: 0, step: 1 } });
  const c = forgePage({ tools: [mk('r1abc111', 'عداد مية', 1766500000000)], confirm: true });
  const out = tx(await c.nvForgeMake({ template: 'counter', name: 'عداد ماء', description: 'عداد' })); /* نص الغلاف: التست بيقيس النص، وعدم البناء بيتقاس بـcreated/localStorage */
  assert.equal(c.__asked, 1, 'سأل مرة واحدة');
  assert.equal(c.created.length, 1, 'بالتأكيد بنى');
  assert.match(out, /اتصنعت أداة/);
});

test('الرفض ما بيبنيش، وتكرار الطلب من غير تأكيد ما بيبنيش', async () => {
  const mk = (id, name, madeAt) => ({ id, template: 'counter', madeAt,
    slots: { name, icon: '🔢', color: '#123456', unit: 'مرة', initial: 0, step: 1 } });
  const c = forgePage({ tools: [mk('r1abc111', 'عداد مية', 1766500000000)], confirm: false });
  const a = tx(await c.nvForgeMake({ template: 'counter', name: 'عداد ماء', description: 'عداد' })); /* نص الغلاف: التست بيقيس النص، وعدم البناء بيتقاس بـcreated/localStorage */
  const b = tx(await c.nvForgeMake({ template: 'counter', name: 'عداد ماء', description: 'عداد' })); /* نص الغلاف: التست بيقيس النص، وعدم البناء بيتقاس بـcreated/localStorage */
  assert.equal(c.created.length, 0, 'ولا مرة بنى من غير تأكيد');
  assert.equal(c.__asked, 2, 'كل طلب بيسأل من جديد');
  assert.match(a, /مفيش حاجة اتبنت/);
  assert.match(b, /مفيش حاجة اتبنت/);
});

test('النتيجة صريحة: {ok:false} فشل بكوده، undefined مش موجودة، والنص الخام محايد (raw_text)', async () => {
  const c = corePage({ runToolInner: async () => ({ ok: false, code: 'timeout', why: 'مقدرتش' }) });
  await c.runToolCore('nv_demo', {});
  let e = c.NovaToolbook.entry('nv_demo');
  assert.equal(e.out, 'fail', 'الفشل الصريح مش نجاح');
  assert.equal(e.code, 'timeout', 'كود الفشل المحدود');

  /* كود برّه المجموعة المحدودة بيتحوّل unknown — الأكواد محدودة بالتصميم. */
  const c0 = corePage({ runToolInner: async () => ({ ok: false, code: 'alarm_not_armed' }) });
  await c0.runToolCore('nv_demo', {});
  /* ٢٧ ديسمبر: الأكواد بقت محدودة بالغلاف — كود بره المجموعة بقى tool_error. */
  assert.equal(c0.NovaToolbook.entry('nv_demo').code, 'tool_error');
  assert.equal(e.okAt, 0, 'ما اتسجلش «آخر تشغيل ناجح»');

  const c2 = corePage({ runToolInner: async () => undefined });
  await c2.runToolCore('nv_demo', {});
  const e2 = c2.NovaToolbook.entry('nv_demo');
  assert.equal(e2.out, 'fail');
  assert.equal(e2.code, 'not_found');

  const c3 = corePage({ runToolInner: async () => ({ ok: true }) });
  await c3.runToolCore('nv_demo', {});
  assert.equal(c3.NovaToolbook.entry('nv_demo').out, 'ok');

  /* ٢٧ ديسمبر (بوابة): النص الخام مش نجاح — محايد بكود raw_text. الحكم على الكود مش على الاسم. */
  const raw = c3.nvToolNorm('مفيش قراءة ملف: الجسر مش موجود في النسخة دي.');
  assert.equal(raw.ok, false, 'النص الخام اتحوّل نجاح');
  assert.equal(raw.code, 'raw_text', 'النص الخام مش بكود raw_text');
  const rawOut = c3.nvToolOutcomeOf(raw);
  assert.equal(rawOut.outcome, 'aborted');
  assert.equal(rawOut.code, 'raw_text');

  const c4 = corePage({ runToolInner: async () => ({ something: 1 }) });
  await c4.runToolCore('nv_demo', {});
  const e4 = c4.NovaToolbook.entry('nv_demo');
  assert.equal(e4.out, 'aborted', 'شكل مش معروف = محايد مش نجاح');
  assert.equal(e4.okAt, 0);
});

test('لون السطر بيعدّي 4.5:1 على #1e1f20', () => {
  const lin = (v) => { v /= 255; return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4); };
  const lum = (hex) => {
    const n = parseInt(hex.slice(1), 16);
    return 0.2126 * lin((n >> 16) & 255) + 0.7152 * lin((n >> 8) & 255) + 0.0722 * lin(n & 255);
  };
  const ratio = (a, b) => { const x = lum(a), y = lum(b); const hi = Math.max(x, y), lo = Math.min(x, y); return (hi + 0.05) / (lo + 0.05); };
  const r = ratio('#9aa0a6', '#1e1f20');
  assert.ok(r >= 4.5, 'التباين ' + r.toFixed(2) + ' أقل من 4.5');
  assert.ok(PAGE.includes("lo.style.color='#9aa0a6'"), 'لون سطر صفوف القوالب');
  assert.ok(PAGE.includes('color:#9aa0a6;font-size:12px'), 'لون سطر صفوف الأدوات المحلية');
  assert.equal(PAGE.includes("color='#6b7280'"), false, 'اللون القديم القليل التباين اتشال');
});

test('دوال الربط نفسها ما بتنفّذش أداة ولا بتلمس الشبكة', () => {
  assert.equal(HELPERS.includes('runTool('), false);
  assert.equal(HELPERS.includes('fetch('), false);
  assert.equal(HELPERS.includes('setItem'), false, 'الكتابة بس من جوه المكتبة');
  assert.equal(HELPERS.includes('NovaForge.create'), false);
  assert.equal(HELPERS.includes('NovaCompose.define'), false);
  assert.equal(HELPERS.includes('localStorage'), false);
});
