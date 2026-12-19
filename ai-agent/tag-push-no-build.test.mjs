/* بناء الإصدار مابيتطلقش من tag: GitHub مابيطبقش path filters على push الـtags، فبناء
 * app-content كان بيتشغّل مع كل إصدار Nova من غير أي داعي.
 * التشغيل: node ai-agent/tag-push-no-build.test.mjs */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const repo = join(dirname(fileURLToPath(import.meta.url)), '..');
const read = (p) => readFileSync(join(repo, p), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

const build = read('.github/workflows/build.yml');
const pushBlock = (build.match(/\n  push:\n([\s\S]*?)\n  [a-z_]+:/) || [])[1] || '';

check(/branches:/.test(pushBlock) && /main/.test(pushBlock),
  'push في build.yml محدود بفرع main، فـtag الإصدار مابيبنيش');
check(/app-content\/\*\*/.test(pushBlock), 'وفلتر المسارات app-content لسه موجود');
check(!/tags:/.test(pushBlock), 'مفيش فلتر tags بيرجّع المشكلة');

const native = read('.github/workflows/build-native.yml');
check(/^on:\n  workflow_dispatch:/m.test(native), 'بناء Nova نفسه بيفضل بالطلب بس (workflow_dispatch)');
check(!/\n  push:/.test(native), 'ومابيتشغّلش على push عشان كل كوميت مايبنيش APK');

const publish = read('.github/workflows/publish-release.yml');
check(/^on:\n  workflow_dispatch:/m.test(publish), 'نشر الإصدار بالطلب بس');

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
