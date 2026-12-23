// حجم الـAPK اللي بيوصل لفتحي. الرقم اللي اتبعت في nova-1317 كان 133.79 ميجا، ومنهم
// 23.58 ميجا مكتبات x86/x86_64 مالهاش لازمة على موبايل (المحاكي بس). التست ده بيثبت
// إن نسخة الإصدار مابتحملش x86، وإن الـdebug لسه بيقدر يشغّل المحاكي.
//
// Run: node --test ai-agent/apk-size.test.mjs
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '..');
const read = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8');

const gradle = read('app/build.gradle');

function defaultConfigAbis() {
  const m = gradle.match(/defaultConfig\s*\{[\s\S]*?ndk\s*\{([^}]*)\}/);
  assert.ok(m, 'defaultConfig مابقاش فيه ndk { abiFilters } — يعني الـAPK رجع يحمل كل المعماريات');
  return m[1];
}

function debugAbis() {
  const m = gradle.match(/debug\s*\{[\s\S]*?ndk\s*\{([^}]*)\}/);
  assert.ok(m, 'الـdebug مابقاش فيه abiFilters');
  return m[1];
}

test('نسخة الإصدار مابتحملش مكتبات x86', () => {
  const abis = defaultConfigAbis();
  assert.doesNotMatch(abis, /x86/, 'x86/x86_64 رجعوا للنسخة اللي بتوصل فتحي — ٢٣.٥٨ ميجا زيادة');
  assert.match(abis, /arm64-v8a/, 'arm64-v8a اتشال من نسخة الإصدار');
  assert.doesNotMatch(abis, /armeabi-v7a/, 'armeabi-v7a رجعت للنسخة اللي بتوصل فتحي — ٩.٥١ ميجا زيادة');
});

test('المحاكي لسه بيشتغل من نسخة الـdebug', () => {
  assert.match(debugAbis(), /x86_64/, 'الـdebug مابقاش فيه x86_64، فالمحاكي مش هيقدر يشغّل التطبيق');
});

test('الكتب والجراف مش محزومين في الـAPK', () => {
  assert.ok(!fs.existsSync(path.join(ROOT, 'app/src/main/assets/sufi/sufi_corpus.db.gz')),
    'فهرس الكتب رجع جوّه الـAPK (٣٠.٢٤ ميجا)');
  assert.ok(!fs.existsSync(path.join(ROOT, 'app/src/main/assets/brain/brain_graph.db.gz')),
    'جراف الدماغ رجع جوّه الـAPK (٦.٤٩ ميجا)');
  assert.ok(fs.existsSync(path.join(ROOT, 'packs/sufi_corpus.db.gz')),
    'فهرس الكتب اتشال من الريبو كله — المفروض يكون في packs/ مش يتمسح');
  assert.ok(fs.existsSync(path.join(ROOT, 'packs/brain_graph.db.gz')),
    'جراف الدماغ اتشال من الريبو كله — المفروض يكون في packs/ مش يتمسح');
});
