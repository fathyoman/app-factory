import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const root = new URL('../', import.meta.url);
const page = readFileSync(new URL('ai-agent/index.html', root), 'utf8');
const brain = readFileSync(new URL('app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt', root), 'utf8');
const bridge = readFileSync(new URL('app/src/main/java/com/builder/htmlapp/storage/NovaStorageBridge.kt', root), 'utf8');

test('أداة فحص التخزين معلنة وبتستخدم الجسر الأصلي الموجود', () => {
  assert.match(page, /name:'nova_storage_scan'/);
  assert.match(page, /NovaBrain\.storageScan\(\)/);
  assert.match(brain, /fun storageScan\(\): String =\s*if \(!trusted\.ok\(\)\) "" else storageBridge\.scan\(\)/);
});

test('زر المسح يحتاج تأكيدًا صريحًا ويستدعي مرشح المسح الآمن فقط', () => {
  assert.match(page, /window\.confirm\('تمسح الملف المؤقت ده؟/);
  assert.match(page, /NovaBrain\.storageDeleteCandidate\(candidatePath,true\)/);
  assert.match(bridge, /if \(!confirmed\) return/);
  assert.match(bridge, /if \(!entry\.deletable/);
});

test('لا يمكن اعتبار النماذج أو قواعد البيانات أو بيانات التطبيق مرشحة للمسح', () => {
  assert.match(bridge, /p\.contains\("\/models\/"\).*"models"/);
  assert.match(bridge, /n\.endsWith\("\.db"\).*"database"/);
  assert.match(bridge, /val safe = k == "cache" \|\| \(\(k == "temporary" \|\| k == "old"\) && now - modified >= oldMs\)/, "الكاش لازم يبقى آمن على طول، والمؤقت بعد ٧ أيام");
  assert.match(bridge, /TimeUnit\.DAYS\.toMillis\(7\)/);
});

test('الفحص محصور في مجلدات التطبيق الخاصة ولا يطلب صلاحية إدارة كل الملفات', () => {
  assert.match(bridge, /c\.filesDir/);
  assert.match(bridge, /c\.getExternalFilesDirs\(null\)/);
  assert.doesNotMatch(bridge, /Environment\.getExternalStorageDirectory|MANAGE_EXTERNAL_STORAGE/);
});
