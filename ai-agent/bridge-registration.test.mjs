/* كل جسر الصفحة بتستخدمه لازم يكون مسجّل في البناء النهائي.
 * التشغيل:  node ai-agent/bridge-registration.test.mjs
 *
 * اللي بيتأكد منه فعليًا: إن كل جسر بتستخدمه الصفحة موجود في قايمة الحقن في build-native.yml، وإن
 * خطوة الفحص في نفس الـworkflow بتقرا نفس الأسماء من الـAPK المبني. اللي مابيتأكدش منه: إن الـAPK
 * الحالي فيه الجسر فعلًا — ده بيتأكد في البناء نفسه، ولازم يتشاف في لوج الـworkflow.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');
const WORKFLOW = readFileSync(join(repo, '.github/workflows/build-native.yml'), 'utf8');

let failed = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failed++; console.log('FAIL: ' + m); };

/* interface name -> the class that implements it (they are not always the same name) */
const required = {
  NativeTts: 'NativeTts',
  NativeArz: 'NativeArz',
  NativeWake: 'NativeWake',
  NativeKemetone: 'KemetoneTts',
  MicQuiet: 'MicQuiet',
};

for (const [name, cls] of Object.entries(required)) {
  const used = PAGE.includes('window.' + name) || PAGE.includes(name + '.');
  if (!used) { bad(name + ' is in the list but the page never uses it'); continue; }
  /* The injection is a python string with escaped quotes, so the test looks for the constructor and
     the interface name in the same injected block rather than trying to parse Java. */
  const block = WORKFLOW.slice(WORKFLOW.indexOf('addJavascriptInterface'), WORKFLOW.indexOf('open(p, "w", encoding="utf-8").write(s)'));
  const injected = block.includes('new ' + cls + '(') && block.includes('"' + name + '"');
  if (injected) ok(name + ' is registered by the build injection');
  else bad(name + ' is used by the page but the build never registers it');
}

const step = WORKFLOW.slice(WORKFLOW.indexOf('Every injected bridge is registered in the APK'));
const listed = (step.match(/names = \[([^\]]+)\]/) || [])[1] || '';
const checked = listed.split(',').map((x) => x.trim().replace(/^"|"$/g, '')).filter(Boolean);
for (const name of Object.keys(required)) {
  if (checked.includes(name)) ok(name + ' is checked in the built APK');
  else bad(name + ' is injected but not checked in the built APK');
}
/* The APK check must match the length-prefixed dex string, not the bare substring: the substring
   also matches the class descriptor, so it would still pass with the registration line removed. */
if (step.includes('bytes([len(n)])')) ok('the APK check matches the exact dex string, not the class name');
else bad('the APK check only matches a substring, which the class name alone satisfies');

process.exit(failed ? 1 : 0);
