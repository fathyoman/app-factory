// شاشة «الكمبيوتر»: الشكل اللي فتحي بيشوفه، والحدود اللي مابتتعدّاش.
//
// السبب: الجسر الجديد (NovaDesktop) بيوصل لجهاز على الشبكة المحلية، وبيقدر ينفّذ أوامر.
// الشاشة لازم (١) تقول إنها محتاجة النسخة الجديدة لو الجسر مش موجود بدل ما تفضل ساكتة،
// (٢) تسأل على الأمر نفسه قبل أي طلب، (٣) تعرض الخرج زي ما رجع.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const activity = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', import.meta.url), 'utf8');

const at = page.indexOf('async function pcRun(');
const pcRun = at < 0 ? '' : page.slice(at, at + 2600);

test('الشاشة موجودة في الإعدادات بعنوانها', () => {
  assert.ok(page.includes('الكمبيوتر</div>'), 'no الكمبيوتر section header');
  assert.ok(page.includes('id="pcHost"'), 'no host field');
  assert.ok(page.includes('id="pcCode"'), 'no pair code field');
  assert.ok(page.includes('onclick="pcPair()"'), 'no pair button');
});

test('لو الجسر مش في النسخة، الشاشة بتقول كده بدل ما تفضل ساكتة', () => {
  assert.ok(page.includes('function pcBridge('), 'no bridge probe');
  assert.ok(page.includes('الجسر (NovaDesktop) مش في النسخة دي'), 'no missing-bridge message');
  assert.ok(pcRun.includes('الجسر مش في النسخة دي'), 'pcRun does not report the missing bridge');
});

test('الصفحة مابقتش تسأل قبل كل أمر — القرار في برنامج الكمبيوتر', () => {
  const ask = pcRun.indexOf('confirmCard(');
  const send = pcRun.indexOf("b.call('POST','/v1/op'");
  assert.ok(send > -1, 'pcRun never sends');
  assert.ok(ask === -1 || ask > send, 'the page asks before the desktop has decided');
});

test('الفلوس بتترفض وتتقال، مش تتسأل', () => {
  assert.ok(pcRun.includes('denied_policy'), 'the deny answer is not handled');
  assert.ok(pcRun.includes('مش هينفّذ'), 'a denied command has no answer');
  assert.ok(/مش بيتخطّى بموافقة/.test(pcRun), 'a deny could be read as asking for approval');
});

test('القاعدة نفسها في اللي نوفا بتقراه، مش في الكود بس', () => {
  const lead = page.indexOf('function personaLead()');
  const body = page.slice(lead, lead + 2200);
  assert.ok(body.includes('قاعدة ثابتة من فتحي'), 'personaLead does not carry the rule');
  assert.ok(body.includes('الفلوس ممنوعة'), 'the rule does not name money');
  assert.ok(body.includes('من غير ما تسأله في كل خطوة'), 'the rule does not say ordinary work runs unasked');
});

test('النتيجة بتتعرض بالخرج والخروج مش بكلمة نجاح', () => {
  assert.ok(page.includes('function pcResultText('), 'no result renderer');
  for (const f of ['stdout', 'stderr', 'exitCode']) {
    assert.ok(page.includes(f), 'result has no ' + f);
  }
  assert.ok(!/pcResultText[\s\S]{0,400}['"]تم بنجاح['"]/.test(page), 'result is reported as success in words');
});

test('التطبيق بيسجّل الجسر فعلاً', () => {
  assert.ok(/addJavascriptInterface\([\s\S]{0,300}?"NovaDesktop"\)/.test(activity), 'NovaDesktop is not registered');
});
