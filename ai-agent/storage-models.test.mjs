/* شاشة إدارة الموديلات: عرض، مسح يدوي بتأكيد، ومنع مسح الموديل النشط.
 * الكاش بيتشال على طول من الماسح (مش بعد ٧ أيام)، وبيانات الويب بتتعرض للعلم بس.
 *   node --test ai-agent/storage-models.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');
const bridge = readFileSync(join(here, '..', 'app/src/main/java/com/builder/htmlapp/storage/NovaStorageBridge.kt'), 'utf8');
const brain = readFileSync(join(here, '..', 'app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt'), 'utf8');

test('الجسر بيعرض الموديلات ويمسحها بحماية trusted', () => {
  for (const m of ['models', 'deleteModel']) {
    assert.match(bridge, new RegExp('@JavascriptInterface fun ' + m + '\\([^)]*\\)[^{]*\\{[\\s\\S]{0,200}trusted\\(\\)'),
      m + ' مش على الجسر أو من غير حماية trusted');
  }
  assert.match(brain, /@JavascriptInterface\s*\n\s*fun storageModels\(\)[\s\S]{0,120}trusted\.ok\(\)/, 'storageModels مش متعرض على الصفحة');
  assert.match(brain, /@JavascriptInterface\s*\n\s*fun storageDeleteModel\([\s\S]{0,140}trusted\.ok\(\)/, 'storageDeleteModel مش متعرض على الصفحة');
});

test('المسح بيرفض الموديل النشط وبيرفض من غير تأكيد', () => {
  const del = bridge.slice(bridge.indexOf('fun deleteModel('), bridge.indexOf('fun deleteModel(') + 1800);
  assert.match(del, /if \(!confirmed\) return "محتاج تأكيد قبل المسح"/, 'المسح مش بيشترط تأكيد');
  assert.match(del, /ده الموديل النشط/, 'الموديل النشط مش مرفوض');
  assert.match(del, /endsWith\("\.gguf", true\)/, 'المسح مش محدود على ملفات الموديل');
  assert.match(del, /modelsRoot\(\)/, 'المسح مش متحقق من مجلد الموديلات');
});

test('الجرد بيغطي موديلات الكتالوج ويعلّم النشط', () => {
  const inv = bridge.slice(bridge.indexOf('fun modelFiles('), bridge.indexOf('fun deleteModel('));
  assert.match(inv, /"cat"/, 'موديلات الكتالوج مش في الجرد');
  assert.match(inv, /put\("active", cp == active\)/, 'النشط مش متعلّم');
  assert.match(inv, /put\("bytes", bytes\)/, 'الحجم مش في الجرد');
});

test('الشاشة بتعرض الموديلات وبتمسح بتأكيد، ومفيش مسح تلقائي', () => {
  assert.match(html, /nvB\('storageModels'\)/, 'الشاشة مش بتاخد جرد الموديلات');
  assert.match(html, /nvModelDelete\(/, 'مفيش زرار مسح');
  const fn = html.slice(html.indexOf('async function nvModelDelete('), html.indexOf('async function nvStorageClean('));
  assert.match(fn, /window\.confirm/, 'المسح من غير تأكيد على الشاشة');
  assert.match(fn, /storageDeleteModel/, 'المسح مش بينادي الجسر');
  assert.ok(!/setTimeout|setInterval/.test(fn), 'المسح فيه أي حاجة تلقائية');
  assert.match(html, /\(m\.active\?'':'<button onclick="nvModelDelete/, 'الشاشة بتحط زرار مسح للموديل النشط');
});

test('بيانات الويب بتتعرض للعلم بس، والمكتبة والباك مش في المسح', () => {
  assert.match(html, /navigator\.storage\.estimate/, 'مفيش سطر لبيانات الويب');
  assert.match(html, /بيانات الويب \(الشات والحزمة المحفوظة\)/, 'سطر بيانات الويب مش واضح');
  const del = bridge.slice(bridge.indexOf('fun deleteModel('), bridge.indexOf('fun deleteModel(') + 1800);
  for (const forbidden of ['salma.db', 'sufi_corpus', 'knowledge']) {
    assert.ok(!del.includes(forbidden), 'المسح بيلمس ' + forbidden);
  }
});
