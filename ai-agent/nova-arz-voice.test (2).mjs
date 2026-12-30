/* Wiring for the Egyptian voice that ships in the app (tiny-voca): it is spoken only when the bridge
 * says it is ready, and a bridge that is missing, throws or says "not ready" must leave the reply to
 * the engines after it.
 *
 * The rule this file exists for: a branch here that swallows a reply stops Nova talking, which is
 * worse than talking in the wrong accent. So the checks are: the branch asks first, it is ahead of
 * the older engines, and its end-of-speech hook exists and releases the voice.
 *
 *   node ai-agent/nova-arz-voice.test.mjs
 */
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

function fn(src, name) {
  const start = src.indexOf('function ' + name + '(');
  if (start < 0) { return null; }
  let depth = 0;
  const i = src.indexOf('{', start);
  for (let k = i; k < src.length; k++) {
    if (src[k] === '{') depth++;
    else if (src[k] === '}') { depth--; if (depth === 0) { return src.slice(start, k + 1); } }
  }
  return null;
}

const speak = fn(page, 'speakReply');
check(speak !== null, 'speakReply is in the page');

const arzAt = speak ? speak.indexOf('NativeArz') : -1;
const ktAt = speak ? speak.indexOf('NativeKemetone') : -1;
check(arzAt > 0, 'speakReply reaches the tiny-voca bridge');
/* KemeTone خرج من التطبيق (٢٠٢٦-١٢-٣٠)، فالمطلوب بقى العكس: مسار tiny-voca موجود ومفيش مسار KemeTone بيسبقه. */
check(arzAt > 0 && ktAt < 0, 'and nothing shadows it: KemeTone is gone from speakReply');

/* The state is read inside the branch, before the call: ask first, then speak. */
const speakAt = speak ? speak.indexOf('NativeArz.speak(') : -1;
/* الشرط بقى في دالة واحدة (nvArzActive) عشان سطر الإعدادات «اللي هيتكلم دلوقتي» والمحرك
   ما يقدروش يختلفوا — كان ده عيب 1309 اللي فتحي شافه. الفحص هنا بيتأكد إن الفرع بيسأل نفس
   الدالة، وإن الدالة بتحتاج arzSt().ready — مش إنه بيلمس الجسر من غير سؤال. */
const predAt = speak ? speak.indexOf('nvArzActive()') : -1;
check(predAt > 0 && speakAt > predAt, 'the branch asks the shared predicate before speaking');
const pred = fn(page, 'nvArzActive');
check(pred !== null && /arzSt\(\)\.ready/.test(pred || ''), 'and speaks only when that state says ready');
check(/catch\(e\)/.test(speak || ''), 'a throwing bridge is caught instead of ending the reply');

const st = fn(page, 'arzSt');
check(st !== null, 'arzSt exists');
check(/NativeArz\.status\(\)/.test(st || ''), 'and reads the state from the bridge, not from a guess');
check(/ready:false/.test(st || ''), 'and a missing bridge answers "not ready", not "ready"');
check(/catch\(e\)/.test(st || ''), 'and a broken status is a "not ready", not a crash');

check(/window\.__onArzDone=function\(\)/.test(page), 'the end of speech has a hook');
const done = page.slice(page.indexOf('window.__onArzDone=function()'), page.indexOf('window.__onArzDone=function()') + 600);
check(/Voice\.release\('engine'\)/.test(done), 'and it releases the voice, or the next reply waits forever');
check(/clearTimeout\(speakWatch\)/.test(done), 'and it clears the watchdog');

check(!/NativeArz\.download\(\)/.test(speak || ''), 'speaking never starts a download');

if (failures) { console.log('FAILED: ' + failures); process.exit(1); }
console.log('OK');
