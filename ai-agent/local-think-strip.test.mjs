/* الرد المحلي: وسوم التفكير + البرومبت اللي بيفتح المحادثة بدل ما يجاوب — الحاجتين اللي فا شافهم
 * في سكرين شوت 324492543 على نسخة 1455.
 * التشغيل: node --test ai-agent/local-think-strip.test.mjs
 *
 * اللي بيتأكد منه فعلًا: ناتج الدوال من نفس مصدر الصفحة، وإن الصفحة بتنضّف الرد في مسار المهمة
 * المحلية. اللي مابيتأكدش منه: شكل الرد على شاشة جهاز حقيقي.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function fnSrc(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, 'الدالة مش موجودة: ' + name);
  let depth = 0;
  for (let j = page.indexOf('{', at); j < page.length; j++) {
    if (page[j] === '{') depth++;
    else if (page[j] === '}') { depth--; if (depth === 0) return page.slice(at, j + 1); }
  }
  assert.fail('مش مقفولة: ' + name);
}

function run(name, ...args) {
  const box = { HIST: [], nvIsUiText: () => false };
  vm.createContext(box);
  vm.runInContext(fnSrc(name), box);
  return box[name](...args);
}

test('وسوم التفكير بتتشال بكل الأشكال اللي الموديل بيطلّعها', () => {
  const strip = (t) => run('nvStripThink', t);
  assert.equal(strip('<think>أفكر شوية</think>أهلاً يا فتحي'), 'أهلاً يا فتحي');
  /* الشكل اللي في السكرين شوت: <think> مفتوح، سطر فاضي، وبعده <think/> وبعده الرد. */
  assert.equal(strip('<think>\n\n<think/>عامل إيه يا فتحي؟'), 'عامل إيه يا فتحي؟');
  assert.equal(strip('</think>الرد على طول'), 'الرد على طول');
  assert.equal(strip('<think/>الرد'), 'الرد');
  assert.equal(strip('نص عادي'), 'نص عادي');
  /* <think> من غير قفل: اللي بعده كله تفكير، فمايتعرضش. */
  assert.equal(strip('<think>لسه بفكر ومقفلش'), '');
  /* وسم لسه بيوصل في آخر الفقاعة: «<thi» مايظهرش للمستخدم. */
  assert.equal(strip('الرد جاي <thi'), 'الرد جاي');
  /* «<» لوحدها مش بداية وسم — ممنوع تختفي من الإجابة. */
  assert.equal(strip('الرد جاي <'), 'الرد جاي <');
  assert.equal(strip('الرد جاي </thi'), 'الرد جاي');
  /* نص عادي فيه أصغر من مش في آخر النص مايتلمسش. */
  assert.equal(strip('٣ < ٤ وده صح'), '٣ < ٤ وده صح');
});

test('مسار المهمة المحلية بينضّف الرد قبل ما يتعرض', () => {
  /* التنظيف لازم يكون جوه finish في offlineJob، مش في مكان بعيد ما بيعديش عليه الرد. */
  const at = page.indexOf('function offlineJob(');
  const end = page.indexOf('function abandonJob(', at);
  const src = page.slice(at, end);
  assert.ok(src.includes('nvStripThink(v.text)'), 'offlineJob مابينضّفش الرد من وسوم التفكير');
  assert.ok(src.includes('THINKONLY'), 'رد كله تفكير لازم يبقى فشل معلن مش رد فاضي');
});

test('البرومبت المحلي بيطلب إجابة مش ترحيب، ومابيعرضش أدوات في مسار الكلام', () => {
  const lead = run('nvLocalShortLead');
  assert.ok(lead.includes('رد على السؤال نفسه'), 'مفيش تعليمة إنه يجاوب على السؤال: ' + lead);
  assert.ok(lead.includes('ماتبدأش بترحيب'), 'مفيش منع للترحيب في أول الرد: ' + lead);
  /* مسار الكلام العادي بينادي بـ null — ممنوع تطلع أمثلة أدوات. */
  assert.equal(run('nvLocalShortTools', null), '', 'مسار الكلام بيحط أمثلة أدوات');
  assert.equal(run('nvLocalShortTools', []), '', 'مسار الكلام بيحط أمثلة أدوات');
  const tools = run('nvLocalShortTools', ['open_app', 'read_screen']);
  assert.ok(tools.includes('open_app') && tools.includes('read_screen'), 'أدوات المسار الحقيقي مش ظاهرة: ' + tools);
  assert.ok(!tools.includes('search_web'), 'أدوات مش مسموحة اتضافت: ' + tools);
});
