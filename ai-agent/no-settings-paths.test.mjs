/* «من غير ما تدخل الإعدادات» (٢٤ ديسمبر).
 * فتحي قالها أربع مرات. المسارين اللي كانوا بيبعتوه للإعدادات:
 *   ١) إشعار «فيه نسخة أحدث» كان بيقول «افتح الإعدادات ← التحديث».
 *   ٢) الوضع بدون نت كان بيقول «من الإعدادات > الصوت دوس نزّل».
 * الاتنين بقوا ينفّذوا من الشات. اللي بيتقاس: النص والنداء في الصفحة نفسها.
 * اللي مابيتقاسش: إن التنزيل بيكمل فعلًا على شبكة سيئة — ده على الجهاز. */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

test('إشعار النسخة الجديدة مابقاش بيبعت للإعدادات', () => {
  assert.ok(!page.includes("افتح الإعدادات ← التحديث"), 'لسه بيقول افتح الإعدادات');
  assert.match(page, /confirmCard\('نسخة جديدة'[\s\S]{0,200}nvUpInstall\(\)/, 'مفيش زرار تحديث بينفّذ');
});

test('زرار التحديث بينادي نفس مسار التحديث الموجود', () => {
  assert.ok(page.includes('async function nvUpInstall('), 'مسار التحديث نفسه مش موجود');
});

test('موديل الصوت بيتنزّل من نفسه بدل الإعدادات', () => {
  assert.ok(!page.includes('من الإعدادات > الصوت دوس'), 'لسه بيقول من الإعدادات');
  assert.match(page, /if\(window\.NativeTts&&typeof NativeTts\.download==='function'\)\{NativeTts\.download\(\);/, 'مفيش تنزيل تلقائي');
});

test('لو التنزيل مابدأش، بيتقال مش بيسكت', () => {
  assert.match(page, /والتنزيل مابدأش دلوقتي\. قولّي «نزّل الصوت»/, 'مفيش رسالة بديلة');
});
