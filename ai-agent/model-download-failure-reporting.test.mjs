import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const service = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/ModelDownloadService.kt', import.meta.url), 'utf8');
const install = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/GgufBrain.kt', import.meta.url), 'utf8');
const manager = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/LocalBrainManager.kt', import.meta.url), 'utf8');

test('service start and cancel failures are persisted and shown to the user', () => {
  assert.match(service, /private fun reportBridgeFailure\(ctx: Context, reason: String\)/);
  assert.match(service, /catch \(t: Throwable\) \{\s*reportBridgeFailure\(ctx, "تعذّر بدء خدمة تنزيل الموديل/);
  assert.match(service, /catch \(t: Throwable\) \{\s*reportBridgeFailure\(ctx, "تعذّر إرسال طلب إلغاء التنزيل/);
  assert.match(service, /NovaBrain\.postGlobal/);
});

test('network resume watcher failure is no longer silently ignored', () => {
  assert.match(service, /تعذّر تفعيل متابعة رجوع الشبكة/);
  assert.match(service, /putString\("error", why\)/);
});

test('download is not marked complete before the pinned SHA-256 is verified', () => {
  assert.match(install, /verify = \{ candidate -> GgufCheck\.verify\(candidate, pin\) \}/);
  assert.match(install, /if \(!GgufCheck\.verify\(part, pin\)\)/);
  assert.match(install, /بصمة الملف مش متطابقة/);
});

test('load failures preserve a user-readable reason and release the heavy-model slot', () => {
  assert.match(manager, /private fun fail\(reason: String, kind: FailureKind\)/);
  assert.match(manager, /lastError = reason/);
  assert.match(manager, /slot\.release\(slotKey\)/);
});
