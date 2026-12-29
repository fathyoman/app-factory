/* Test: شاشة المساحة — الأرقام من الجسر، والتنضيف مابيلمسش الشغل.
 * ٢٦ ديسمبر: فتحي سأل «الستة جيجا بتوع إيه»، والأب طلب صف بيوري كل مجلد وحجمه وزرار نضّف
 * بيقول كام هيتحرر قبل ما يدوس.
 * Run: node --test ai-agent/storage-ui.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');
const brain = readFileSync(join(here, '..', 'app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt'), 'utf8');
const plan = readFileSync(join(here, '..', 'app/src/main/java/com/builder/htmlapp/localbrain/StoragePlan.kt'), 'utf8');

function fnBody(name) {
  const i = html.indexOf('function ' + name + '(');
  assert.ok(i > 0, 'مش موجود: ' + name);
  let j = html.indexOf('{', i);
  let depth = 0;
  for (; j < html.length; j++) {
    if (html[j] === '{') { depth++; } else if (html[j] === '}') { depth--; if (depth === 0) { j++; break; } }
  }
  return html.slice(i, j);
}

test('الجسر بيطلّع المساحة وينضّف بالاسم الصح', () => {
  for (const m of ['storageJson', 'storageClean']) {
    assert.match(brain, new RegExp('@JavascriptInterface\\s*\\n\\s*fun ' + m + '\\(\\)[\\s\\S]{0,120}trusted\\.ok\\(\\)'), m + ' مش على الجسر أو من غير حماية trusted');
  }
  for (const m of ['storageJson', 'storageClean']) {
    assert.ok(html.includes("nvB('" + m + "')"), 'الصفحة مش بتاخد ' + m + ' من nvB');
  }
});
/* ٢٩ ديسمبر (فتحي): «قائمة بالحاجات اللي فوق، حجم كل واحدة جنبها، وزر مسح لكل واحدة،
   وزر امسح كل المؤقت». الشاشة كانت بتعرض أحجام الفئات بس، والمسح كان تجميعي. */
test('كل جزء مؤقت ليه سطر بحجمه وزرار مسحه، والمسح التجميعي واضح باسمه', () => {
  const body = fnBody('nvStorageRefresh');
  assert.match(html, /var NV_ST_PARTS=\{/, 'مفيش قايمة أجزاء مؤقتة في الصفحة');
  assert.match(body, /j\.parts/, 'الشاشة مش بتقرا أحجام الأجزاء من الجسر');
  assert.match(body, /nvStorageDeletePart\(/, 'مفيش زرار مسح لكل جزء');
  assert.match(body, /امسح كل المؤقت/, 'زرار المسح التجميعي مش واضح إنه بيمسح الكل');

  const del = fnBody('nvStorageDeletePart');
  assert.match(del, /nvB\('storageDeletePart'\)/, 'الصفحة مش بتنادي الجسر');
  assert.match(del, /window\.confirm/, 'مفيش تأكيد قبل مسح جزء');
  assert.match(del, /nvStMb\(bytes\)/, 'التأكيد مش بيقول الحجم اللي هيتحرر');
  assert.match(del, /nvStorageRefresh\(\)/, 'الشاشة مش بتتحدّث بعد المسح');
});

test('الجسر عنده storageDeletePart وبيحرسه trusted وبيرفض أي مفتاح مش معروف', () => {
  assert.match(brain, /@JavascriptInterface\s*\n\s*fun storageDeletePart\(key: String\)[\s\S]{0,200}trusted\.ok\(\)/,
    'storageDeletePart مش على الجسر أو من غير trusted');
  assert.match(brain, /StoragePlan\.PART_KEYS\.contains\(k\)/, 'الجسر مش بيتحقق من اسم الجزء');
  assert.match(plan, /val PART_KEYS = listOf\("models", "cache", "logs", "apk", "sufi"\)/, 'قايمة الأجزاء مش في StoragePlan');
  assert.match(plan, /fun groupParts\(/, 'مفيش تجميع للمؤقتات بالجزء');
});


test('الصف والزرار موجودين والزرار بيقول كام هيتحرر قبل الدوس', () => {
  assert.ok(html.includes('onclick="nvStorageOpen()"'), 'مفيش صف للمساحة في الإعدادات');
  const body = fnBody('nvStorageRefresh');
  assert.match(body, /tempBytes/, 'الزرار مش بيحسب اللي هيتحرر');
  assert.match(body, /disabled/, 'الزرار مش بيتقفل لما مفيش حاجة تتمسح');
  assert.match(fnBody('nvStorageClean'), /freed/, 'مفيش عرض لللي اتحرر بعد التنضيف');
});

test('كل مجلد مطلوب بيتعرض، مش مجلد واحد', () => {
  for (const k of ['models', 'knowledge', 'embed', 'avatar', 'cache', 'apkGate', 'logs', 'files']) {
    assert.ok(html.includes(k + ":'"), 'المجلد مش في الشاشة: ' + k);
  }
});

test('التنضيف مايلمسش الشغل: لا قاعدة، ولا موديل شغال، ولا ملفات مستخدم', () => {
  const temps = plan.slice(plan.indexOf('fun temps('), plan.indexOf('fun tempBytes('));
  for (const forbidden of ['salma.db")', 'embed', 'avatar', 'promises', 'nova-notes']) {
    assert.ok(!temps.includes(forbidden), 'التنضيف بيمسح ' + forbidden);
  }
  assert.match(temps, /downloading/, 'مش بيتأكد إن مفيش تنزيل شغال');
  assert.match(temps, /dbAssembled/, 'مش بيتأكد إن القاعدة اتجمّعت قبل مسح الأجزاء');
});
