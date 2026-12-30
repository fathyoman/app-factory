/* الأدوات السبعة اللي الموديل بيناديها (v125).
 *
 * اللي بيتأكد منه: كل أداة ليها تعريف في TOOLS، وليها منفّذ في runToolInner بينادي نفس الكود
 * الموجود (مش نسخة تانية)، والأدوات الخطيرة بتسأل الأول ومش بتنفّذ من جوه الأداة، والتعريفات
 * بتتحقن في السياق بالتوجيه مش كلها في كل دور.
 *
 * اللي مابيتأكدش منه: إن الموديل بيناديها فعلًا على الجهاز — ده بيتقاس على التليفون.
 * التشغيل: node --test ai-agent/nova-tools-v125.test.mjs */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');
const NEW = ['apply_update', 'download_model', 'download_library', 'list_apps', 'see_toggle', 'self_repair', 'check_engine'];

function bodyOf(name) {
  const i = page.indexOf("if(name==='" + name + "'){");
  assert.ok(i > 0, 'منفّذ الأداة مش موجود: ' + name);
  return page.slice(i, page.indexOf("\n  if(name==='", i + 10) > 0 ? page.indexOf("\n  if(name==='", i + 10) : i + 3000);
}

test('كل أداة ليها تعريف في TOOLS', () => {
  for (const n of NEW) {
    assert.match(page, new RegExp("\\{name:'" + n + "',description:"), 'التعريف مش موجود: ' + n);
  }
});

test('كل أداة ليها منفّذ في runToolInner', () => {
  for (const n of NEW) { bodyOf(n); }
});

test('الخطيرة بتسأل ومش بتنفّذ من جوه الأداة', () => {
  assert.doesNotMatch(bodyOf('apply_update'), /nvOtaApply\(/, 'apply_update بيطبّق بنفسه');
  assert.match(bodyOf('apply_update'), /nvOtaPendingGet\(/, 'apply_update مش بيقرا الحزمة المستنية');
  assert.doesNotMatch(bodyOf('self_repair'), /nvSelfRepair\(/, 'self_repair بيصلّح من غير تأكيد');
  assert.doesNotMatch(bodyOf('download_library'), /nvDlRun\(|downloadParts\(/, 'download_library بينزّل من غير تأكيد');
  /* التنزيل: الأداة بتحضّر وتسأل بس. nvDlCmd هي اللي بتنفّذ (tg.run)، فنداءها = تنزيل قبل السؤال. */
  const dm = bodyOf('download_model');
  assert.doesNotMatch(dm, /nvDlCmd\(/, 'download_model بينادي nvDlCmd اللي بتنزّل فعلًا');
  assert.doesNotMatch(dm, /\.run\(/, 'download_model بينادي run بنفسه');
  assert.match(dm, /aiDlPending/, 'download_model مابيسجّلش طلب مستني');
  assert.match(dm, /أبدأ/, 'download_model مابيسألش قبل التنزيل');
});

test('قراءة بس: list_apps وcheck_engine وsee_toggle', () => {
  assert.match(bodyOf('list_apps'), /nvAppsList\(/, 'list_apps مش بيقرا من الجسر');
  assert.match(bodyOf('check_engine'), /nvBrainSt\(\)/, 'check_engine مش بيقرا حالة المحرك');
  assert.match(bodyOf('see_toggle'), /seeTog\(/, 'see_toggle مش بيبدّل الحالة');
});

test('التعريفات بتتحقن بالتوجيه، مش كلها في كل دور', () => {
  const groups = /var NV_ROUTE_GROUPS=\[[\s\S]*?\n\];/.exec(page)[0];
  const general = /var NV_ROUTE_GENERAL=\[[^\]]*\];/.exec(page)[0];
  for (const n of ['download_model', 'check_engine', 'apply_update', 'list_apps', 'see_toggle', 'self_repair', 'download_library']) {
    assert.ok(groups.includes("'" + n + "'"), 'الأداة مش في أي مجموعة توجيه: ' + n);
    assert.ok(!general.includes("'" + n + "'"), 'الأداة بقت في القايمة العامة (بتتحقن دايمًا): ' + n);
  }
  assert.match(page, /NV_ROUTE_CAP=19/, 'سقف الأدوات اتغير (المتوقع ١٩ = ١٥ + الأساسيات الأربعة)');
});

test('«شوف معايا» بتوجّه لمجموعة control، فالأداة بتظهر في الجملة دي', () => {
  const control = /\{id:'control',tools:\[[^\]]*\][\s\S]*?w:\{([^}]*)\}/.exec(page);
  assert.ok(control, 'مجموعة control مش موجودة');
  assert.ok(control[1].includes("'شوف':"), 'مفيش وزن لكلمة «شوف» في control');
  assert.ok(control[0].includes("'see_toggle'"), 'see_toggle مش في control');
});

test('حجم كتالوج الأدوات — معلومة مطبوعة، مش شرط فشل', () => {
  const a = page.indexOf('var TOOLS=[{function_declarations:[') + 'var TOOLS=[{function_declarations:['.length;
  const d = page.indexOf(']}];', a);
  const arr = eval('[' + page.slice(a, d) + ']');
  const size = JSON.stringify(arr).length;
  console.log('  الكتالوج: ' + arr.length + ' أداة · ' + size + ' حرف JSON');
  /* ٣٠ ديسمبر (فتحي): «متخليش ليه حد». السقف اللي كان هنا (٣١٥٠٠) اتشال بالكامل: الرقم بيتطبع
     كل مرة كي نعرف بنكبر قد إيه، ومش بيفشل حد. لو الحجم بقى مشكلة حقيقية على الموديل، الدليل
     هيجي من رد الموديل نفسه، مش من رقم ثابت في تست. */
});

test('«نزّل» لوحدها بتنفّذ الطلب المستني — الكلمة اللي الأداة بتمليها لازم تشتغل', () => {
  const i = page.indexOf('function nvDlConfirm(txt){');
  assert.ok(i > 0, 'nvDlConfirm مش موجودة');
  const src = page.slice(i, page.indexOf('\n}', i) + 2);
  const store = { aiDlPending: JSON.stringify({ target: 'brain:small' }) };
  let ran = 0;
  const norm = (s) => String(s || '').replace(/[\u064B-\u0652\u0670]/g, '').replace(/[أإآ]/g, 'ا').trim();
  const mb = (n) => (Number(n) || 0) + ' ميجا';
  const confirm = new Function('nvProjNorm', 'nvDlTargets', 'localStorage', 'nvMb',
    src + '\nreturn nvDlConfirm;')(
    norm,
    () => ({ 'brain:small': { label: 'الدماغ الصغير', bytes: 1000, run: () => { ran++; return true; } } }),
    { getItem: (k) => (k in store ? store[k] : null), removeItem: (k) => { delete store[k]; }, setItem: () => {} },
    mb
  );
  const r = confirm('نزّل');
  assert.equal(ran, 1, '«نزّل» لوحدها مانفّذتش الطلب المستني');
  assert.equal(r && r.action, 'start', 'الرد مش بداية تنزيل');
  /* نفس الكلمة من غير طلب مستني: مفيش تنفيذ ومفيش التباس */
  const confirm2 = new Function('nvProjNorm', 'nvDlTargets', 'localStorage', 'nvMb',
    src + '\nreturn nvDlConfirm;')(
    norm, () => ({}), { getItem: () => null, removeItem: () => {}, setItem: () => {} }, mb
  );
  assert.equal(confirm2('نزّل'), null, '«نزّل» من غير طلب مستني اتنفذت');
  /* رسالة فيها الكلمة وسط كلام تاني مش بتاخد الطلب المستني */
  const store2 = { aiDlPending: JSON.stringify({ target: 'brain:small' }) };
  const confirm3 = new Function('nvProjNorm', 'nvDlTargets', 'localStorage', 'nvMb',
    src + '\nreturn nvDlConfirm;')(
    norm, () => ({ 'brain:small': { label: 'x', bytes: 1, run: () => true } }),
    { getItem: (k) => (k in store2 ? store2[k] : null), removeItem: () => {}, setItem: () => {} },
    mb
  );
  assert.equal(confirm3('نزّل الموديل القوي'), null, 'جملة طويلة فيها «نزّل» خدت الطلب المستني');
});

test('v128: فرع قايمة التطبيقات اتشال، والأداة هي الطريق', () => {
  assert.ok(page.indexOf("_appIntent==='list'") < 0, 'فرع عرض التطبيقات لسه في الكود');
  assert.ok(page.indexOf('nvAppsAskPending') < 0, 'حالة «أسأل وأعرض» لسه موجودة');
  assert.match(page, /name==='list_apps'/, 'أداة list_apps مش موجودة');
  /* الدالة نفسها بتفضل: بوابة المشي على الكتب بتستخدمها كشرط «دي مش نية تطبيقات» */
  assert.match(page, /function nvAppsIntent\(/, 'nvAppsIntent اتشالت وهي مستخدمة في بوابة الكتب');
});

test('أوصاف السبعة كاملة: إيه هي، وإمتى تستخدمها، وإن الخطيرة بتسأل', () => {
  const a = page.indexOf('var TOOLS=[{function_declarations:[') + 'var TOOLS=[{function_declarations:['.length;
  const d = page.indexOf(']}];', a);
  const arr = eval('[' + page.slice(a, d) + ']');
  const by = Object.fromEntries(arr.map((t) => [t.name, String(t.description || '')]));
  for (const n of NEW) {
    assert.ok((by[n] || '').length >= 100, 'وصف قصير أوي: ' + n + ' (' + (by[n] || '').length + ' حرف)');
    assert.match(by[n], /\bUse\b/, 'الوصف مابيقولش إمتى تستخدمها: ' + n);
  }
  /* الخطيرة: الوصف نفسه بيقول للموديل إنها بتسأل */
  for (const n of ['apply_update', 'download_model', 'download_library', 'self_repair']) {
    assert.match(by[n], /asks first|only when he|only on his|only started after/i, 'الوصف مابيقولش إنها بتسأل: ' + n);
  }
  /* اللي الموديل ممكن يجاوب عنها من دماغه: الوصف بيمنعه صريح */
  for (const n of ['list_apps', 'download_model', 'check_engine']) {
    assert.match(by[n], /never .*your own knowledge/i, 'الوصف مابيمنعش الجواب من الدماغ: ' + n);
  }
});
