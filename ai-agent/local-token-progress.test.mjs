// العدّاد اللي الشات بيقراه. المشكلة اللي التست ده بيقفلها: قبل كده jobPoll كان بيرجّع
// {"pending":true} وبس، فالصفحة كانت بتعد الثواني ومش عارفة الفرق بين «بيحمّل الموديل» و«بيكتب»
// — و٨٣ ثانية من غير ولا توكن كانت بتتقري «بفكر» عادي.
//
// Run: node --test ai-agent/local-token-progress.test.mjs
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '..');
const read = (rel) => fs.readFileSync(path.join(ROOT, rel), 'utf8');

const c = read('app/src/main/cpp-llama/llama_jni.c');
const engine = read('app/src/main/java/com/builder/htmlapp/engine/JniLlamaEngine.kt');
const brain = read('app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt');
const progress = read('app/src/main/java/com/builder/htmlapp/localbrain/LocalProgress.kt');
const page = read('ai-agent/index.html');

test('الـnative بيبلّغ بالتوكنز وهو جوّه حلقة التوليد', () => {
  assert.match(c, /static void nova_emit_progress\(JNIEnv \*env/, 'مفيش دالة بث في الـC');
  assert.match(c, /"onToken", "\(\[BI\)V"/, 'الـC مابيناديش onToken بالتواقيع الصح');
  // النداء لازم يكون جوّه الحلقة: بعد llama_decode وقبل ما الحلقة تخلص
  const loop = c.slice(c.indexOf('for (int i = 0; i < max_tokens; i++)'));
  const emit = loop.indexOf('nova_emit_progress(env, out, len, produced)');
  assert.ok(emit > 0, 'مفيش بث جوّه حلقة التوليد');
  assert.ok(loop.indexOf('llama_decode') < emit, 'البث بيحصل قبل الـdecode');
});

test('الـKotlin بيستقبل النداء ويسجّله', () => {
  assert.match(engine, /@JvmStatic\s+fun onToken\(soFar: ByteArray\?, tokens: Int\)/, 'LlamaNative.onToken مش موجود');
  assert.match(progress, /fun onToken\(soFar: ByteArray\?, count: Int, now: Long\)/, 'LocalProgress.onToken مش موجود');
});

test('jobPoll بيرجّع العدّاد وأول توكن مش pending لوحده', () => {
  assert.match(brain, /return "\{\\"pending\\":true," \+ LocalProgress\.json\(System\.currentTimeMillis\(\)\) \+ "}"/,
    'jobPoll رجع pending من غير الحقول');
  assert.match(progress, /\\"tokens\\":/, 'الحالة مفيهاش عدد توكنز');
  assert.match(progress, /\\"firstMs\\":/, 'الحالة مفيهاش وقت أول توكن');
  assert.match(progress, /\\"phase\\":/, 'الحالة مش بتقول تحميل ولا كتابة');
});

test('كل مهمة بتصفّر العدّاد، عشان رقم قديم مايتقريش على مهمة جديدة', () => {
  assert.match(brain, /LocalProgress\.reset\(System\.currentTimeMillis\(\)\)/, 'مفيش تصفير مع بداية المهمة');
});

test('عتبة أول توكن أقصر من عتبة المهمة كلها', () => {
  const first = brain.match(/const val FIRST_TOKEN_MS = (\d+)_(\d+)L/);
  const wedge = brain.match(/const val WEDGE_MS = (\d+)_(\d+)L/);
  assert.ok(first && wedge, 'العتبتين لازم يكونوا في الكود');
  assert.ok(Number(first[1] + first[2]) < Number(wedge[1] + wedge[2]), 'عتبة أول توكن لازم تكون أقل');
  /* ٣٠ ديسمبر: القرار اتنقل لـwedgedNow عشان يبقى قابل للاختبار، وبيوقف عند التحميل. */
  assert.match(brain, /ageMs >= NovaBrain\.FIRST_TOKEN_MS && tokens == 0/,
    'الرفض لسه بيحسب wedged من عمر المهمة بس');
  assert.match(brain, /if \(loading\) return false/,
    'التحميل لسه بيتحسب عالق');
});

test('الصفحة بتقرا العدّاد من الحالة وبتفرّق بين تحميل وكتابة', () => {
  assert.match(page, /var _tk=Number\(p\.tokens\)\|\|0;/, 'الصفحة مابتقراش p.tokens');
  assert.match(page, /بكتب… '/, 'الصفحة مابتقولش إنها بتكتب');
  assert.match(page, /p\.partial/, 'الصفحة مابتقراش النص اللي وصل');
});
