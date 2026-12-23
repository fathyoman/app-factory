// قدرة ١ — أدوات محلية بتعريف محدود: السجل المحلي والاعتراض والتنفيذ.
// القاعدة اللي التست ده بيقفلها: الإنشاء والتنفيذ والنتيجة على الموبايل بس، وموافقة الإنشاء
// مش موافقة تنفيذ — كل أثر بيتسأل عنه لوحده كل مرة.
//
// Run: node --test ai-agent/compose-local-only.test.mjs
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '..');
const page = fs.readFileSync(path.join(ROOT, 'ai-agent/index.html'), 'utf8');
const mod = fs.readFileSync(path.join(ROOT, 'ai-agent/nova-compose.js'), 'utf8');

function grab(name) {
  const start = page.indexOf('function ' + name + '(');
  assert.ok(start > 0, name + ' مش موجودة في الصفحة');
  let depth = 0;
  for (let i = page.indexOf('{', start); i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(start, i + 1); }
  }
  throw new Error('مفيش قفل لـ' + name);
}

test('نحو التعريف موجود في الصفحة، ومكتوب فيه إن الأدوات محلية', () => {
  assert.match(page, /var NV_COMPOSE_GRAMMAR=/, 'نحو التعريف مش موجود');
  const line = page.slice(page.indexOf('var NV_COMPOSE_GRAMMAR='), page.indexOf('\n', page.indexOf('var NV_COMPOSE_GRAMMAR=')));
  assert.ok(line.includes('define_tool'), 'النحو مش بيقول للموديل اسم الأداة');
  assert.ok(/ممنوع كتب ونت وملفات/.test(line), 'النحو مش بيقول إيه الممنوع');
});

test('التعريف بيسأل فتحي قبل الحفظ، والموافقة دي للإنشاء بس', () => {
  const fn = grab('nvDefineToolLocal');
  assert.ok(fn.includes('confirmCard('), 'التعريف مابيسألش قبل الحفظ');
  assert.ok(/الموافقة دي على الإنشاء بس/.test(fn), 'الكارت مش بيقول إن الموافقة للإنشاء بس');
  assert.ok(fn.includes('NovaCompose.define(def)'), 'التعريف مش بيحفظ في السجل المحلي');
});

test('كل أثر بيتسأل عنه لوحده، كل مرة، بقيمه المحلولة', () => {
  const fn = grab('nvComposeRunLocal');
  assert.ok(fn.includes('confirmEffect'), 'مفيش تأكيد لكل أثر');
  assert.ok(/تأكيد أثر/.test(fn), 'كارت الأثر مش معنون');
  assert.ok(/المرة دي بس/.test(fn), 'الكارت مش بيقول إن الموافقة للمرة دي بس');
  assert.ok(!/remember|always allow|دائماً/i.test(fn), 'فيه موافقة محفوظة');
});

test('الرفض بيوقف التنفيذ وبيقول اللي اتنفذ قبله، والحالة ماتحفظتش', () => {
  const fn = grab('nvComposeRunLocal');
  assert.ok(fn.includes('__composeDeclined'), 'مفيش مسار رفض');
  assert.ok(/ما اتحفظتش/.test(fn), 'الرفض مش بيقول إن الحالة ماتحفظتش');
});

test('السجل المحلي مش بيدخل TOOLS ولا أي قايمة سحابية', () => {
  assert.ok(!/TOOLS\[0\]\.function_declarations\.push\([^)]*comp_/.test(page));
  assert.ok(!/NV_COMPOSE_GRAMMAR[^\n]*nvToolDecls/.test(page));
  assert.ok(mod.includes('localDeclarations'), 'الموديول مالوش قايمة محلية');
});

test('التنفيذ العام بيرفض الأسماء المركّبة صراحةً (مش بيفوّت بالغلط)', () => {
  const inner = grab('runToolInner');
  assert.match(inner, /comp_|nvNotComposeName/, 'التوجيه العام مش بيرفض الأسماء المركّبة');
});

test('اعتراض الدور: إنشاء/نداء أداة مركّبة بيروح للمحلي قبل أي مزوّد', () => {
  const at = page.indexOf('var _compCreate=');
  assert.ok(at > 0, 'مفيش اعتراض للأدوات المركّبة في send()');
  const seg = page.slice(at, at + 2600);
  assert.ok(seg.includes('localAnswer(_clsys,_t)'), 'الاعتراض مابيستخدمش الموديل المحلي');
  assert.ok(seg.includes('NV_COMPOSE_GRAMMAR'), 'الاعتراض مابيبعتش نحو التعريف');
  assert.ok(!/nvAskProvider|chatGemini|chatOAI/.test(seg), 'الاعتراض بيلمس مزوّد سحابي');
  assert.ok(seg.includes('مش هعملها على سيرفر'), 'مفيش رفض صريح لما المحلي مش جاهز');
  /* قبل اعتراض الـforge: طلب «أداة تحسب» لازم يروح للمنطق مش لقالب. */
  assert.ok(at < page.indexOf('NovaForge.turn(_t,Date.now())'), 'الاعتراض بعد الـforge');
});

test('أدوار الأدوات المركّبة مابتعديش على السحابة', () => {
  assert.match(page, /HIST\.filter\(function\(m\)\{return m\.role!=='day'&&!m\.compose;\}\)/, 'التاريخ السحابي فيه أدوار مركّبة');
  assert.match(page, /chunk\.filter\(function\(m\)\{return !m\.compose;\}\)/, 'الملخص بيشمل أدوار مركّبة');
  assert.match(page, /messages:all\.filter\(function\(m\)\{return !m\.compose;\}\)/, 'النسخة الاحتياطية فيها أدوار مركّبة');
  assert.match(page, /if\(!\(extra&&extra\.compose\)\)\{nvRecallAdd/, 'فهرس الاستدعاء بيشمل أدوار مركّبة');
});

test('رد الأداة المركّبة مالوش أزرار خروج: نسخ بس', () => {
  assert.match(page, /function msgActions\(d,text,userText,compose\)/, 'msgActions مش عارف الرد مركّب');
  assert.match(page, /if\(compose\)\{return bar;\}/, 'msgActions مش بيقف عند النسخ');
  assert.match(page, /function addActs\(el,text,canRegen,compose\)/, 'addActs مش عارف الرد مركّب');
  assert.match(page, /if\(compose\)\{el\.appendChild\(a\);return;\}/, 'addActs مش بيقف عند النسخ');
  assert.match(page, /msgActions\(d,String\(text\|\|''\),lastUserAsk,!!\(opts&&opts\.compose\)\)/, 'العلامة مابتتوصلش لصف الأزرار');
});

test('العلامة بتعيش بعد إعادة الرسم، وسطور التدقيق مابتتحطش في التقرير', () => {
  assert.match(page, /addMsg\(m\.role==='user'\?'me':'bot',m\.text,m\.compose\?\{compose:1\}:null\)/, 'إعادة الرسم بتفقد العلامة');
  assert.match(page, /addActs\(me,m\.text,true,!!m\.compose\)/, 'أزرار الرسالة القديمة بتفقد العلامة');
  assert.match(page, /if\(x\.k==='compose'\)\{return;\}/, 'سطور compose بتدخل تقرير النسخ');
});

test('«أدواتي» فيها قسم للأدوات المركّبة، والمسح بيسأل', () => {
  const fn = grab('renderForge');
  assert.ok(fn.includes('NovaCompose.list()'), 'مفيش قايمة أدوات مركّبة في أدواتي');
  assert.ok(fn.includes('confirmCard('), 'المسح مابيسألش');
  assert.ok(fn.includes('NovaCompose.remove('), 'مفيش مسح');
  assert.ok(!/composeSync|syncTo/.test(fn), 'فيه مزامنة للسحابة');
});
