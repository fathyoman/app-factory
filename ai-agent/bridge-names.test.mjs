/* Test: كل نداء جسر في الصفحة لازم يكون على الجسر اللي فيه الدالة فعلًا.
 *
 * ٢٦ ديسمبر (بوابة الأب): ١٢ نداء مش لاقي دوالهم في 1360. الدوال موجودة، بس على جسر تاني:
 * Android = MainActivity، NovaBridge = AccessApi، NovaBrain = NovaBrain.
 * القاعدة: أي `Android.NAME(` لازم NAME تكون متصرّحة في MainActivity.java، وأي دالة
 * من اللي على AccessApi/NovaBrain تتندى من nvB() مش من Android مباشرة.
 *
 * Run: node --test ai-agent/bridge-names.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');
const main = readFileSync(join(here, '..', 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');
const access = readFileSync(join(here, '..', 'app/src/main/java/com/builder/htmlapp/access/AccessApi.kt'), 'utf8');
const brain = readFileSync(join(here, '..', 'app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt'), 'utf8');

function names(code, re) {
  const out = new Set();
  let m;
  while ((m = re.exec(code))) out.add(m[1]);
  return out;
}
const mainMethods = names(main, /(?:public|protected)\s+(?:static\s+)?[\w<>\[\].]+\s+(\w+)\s*\(/g);
const accessMethods = names(access, /fun\s+(\w+)\s*\(/g);
const brainMethods = names(brain, /fun\s+(\w+)\s*\(/g);

test('كل Android.NAME( في الصفحة ليه دالة متصرّحة في MainActivity', () => {
  const calls = names(html, /\bAndroid\.(\w+)\s*\(/g);
  const bad = [...calls].filter((n) => !mainMethods.has(n));
  assert.deepEqual(bad, [], 'نداءات على Android مش موجودة في MainActivity: ' + bad.join(', '));
});

test('كل دالة جسر بتتندى من nvB/الجسر الصح مش من Android', () => {
  for (const [name, where] of [
    ['appsJson', accessMethods], ['capabilitiesJson', accessMethods], ['labsRun', accessMethods],
    ['labsUndo', accessMethods], ['memoryCommand', accessMethods], ['openDevSettings', accessMethods],
    ['openNotifAccess', accessMethods], ['statusJson', brainMethods]
  ]) {
    assert.ok(where.has(name), name + ' مش متصرّحة في الجسر اللي المفروض تكون فيه');
    assert.equal((html.match(new RegExp('Android\\.' + name + '\\s*\\(', 'g')) || []).length, 0,
      name + ' لسه بتتندى من Android');
  }
});

test('nvB بيدوّر في التلات جسور قبل ما يقول مش موجود', () => {
  assert.match(html, /function nvB\(fn\)/, 'nvB مش موجودة');
  for (const b of ['window.Android', 'window.NovaBridge', 'window.NovaBrain']) {
    assert.ok(html.includes(b), b + ' مش بيتفحص');
  }
  assert.ok(!/function has\(fn\)\{try\{return !!\(window\.Android/.test(html), 'has() لسه بتفحص Android بس');
});
