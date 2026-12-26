// عقوبة التكرار في المحرك المحلي: الأرقام الحقيقية، ومسار السحبة التانية، والنص اللي بيتعرض زي ما هو.
//
// فتحي (٢٣ ديسمبر): «بتلف وتكرر نفس الكلام». الفرضية كانت إن الـsampler من غير عقوبة تكرار.
// التست ده بيقفل الحقيقة في مكان واحد: القيم الفعلية، ومكانها في حلقة C، وإن النص المنقول
// (المصحف/الأذكار/مقاطع الكتب) مابيمرّش على التوليد أصلًا فمفيش عقوبة تلمسه.
//
// التشغيل: node --test ai-agent/repeat-penalty-wiring.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const root = new URL('../', import.meta.url);
const read = (p) => readFileSync(new URL(p, root), 'utf8');

const jni = read('app/src/main/cpp-llama/llama_jni.c');
const tuning = read('app/src/main/java/com/builder/htmlapp/localbrain/GenTuning.kt');
const params = read('app/src/main/java/com/builder/htmlapp/localbrain/GenParams.kt');
const engine = read('app/src/main/java/com/builder/htmlapp/localbrain/GgufEngine.kt');
const brain = read('app/src/main/java/com/builder/htmlapp/localbrain/NovaBrain.kt');

test('the sampler chain applies the repetition penalty, with real numbers', () => {
  /* القيم الفعلية اللي بتوصل للحلقة: repeat_penalty و repeat_last_n من GenTuning. */
  assert.match(tuning, /const val DEFAULT_PENALTY = 1\.3/, 'الافتراضي مش ١.٣');
  assert.match(tuning, /const val DEFAULT_LAST_N = 64/, 'آخر توكن مش ٦٤');
  assert.match(params, /repeatPenalty = GenTuning\.penalty/, 'العقوبة مش بتوصل لمعاملات التوليد');
  assert.match(params, /repeatLastN = GenTuning\.lastN/, 'آخر توكن مش بتوصل');
  /* وفي C: penalties بتتضاف قبل top_k وtop_p وtemperature وdist. */
  const at = jni.indexOf('llama_sampler_init_penalties');
  assert.ok(at > 0, 'مفيش penalties في حلقة الـsampler');
  assert.match(jni.slice(at, at + 160), /repeat_last_n, repeat_penalty, 0\.0f, 0\.0f/, 'الأرقام مش هي اللي بتتبعت');
  for (const later of ['llama_sampler_init_top_k', 'llama_sampler_init_top_p', 'llama_sampler_init_temp', 'llama_sampler_init_dist']) {
    assert.ok(jni.indexOf(later) > at, later + ' جاي قبل penalties (الترتيب غلط)');
  }
  /* ومش بيتضاف لو مقفولة — ده اللي بيخلي «مقفولة» تبقى مقفولة فعلًا. */
  assert.match(jni, /if \(repeat_penalty > 1\.0f && repeat_last_n > 0\)/, 'العقوبة بتتضاف حتى لو مقفولة');
});

test('the prompt tail is fed to the penalty so the model sees what it just said', () => {
  const at = jni.indexOf('llama_sampler_accept');
  assert.ok(at > 0, 'مفيش تغذية لآخر البرومبت في العقوبة');
  const block = jni.slice(Math.max(0, at - 300), at + 120);
  assert.match(block, /n - repeat_last_n/, 'آخر التوكنز مش هي اللي بتتغذى');
});

test('the looping draw raises the penalty, the normal draw does not', () => {
  assert.match(engine, /GenTuning\.retryPenalty\(p\.repeatPenalty\)/, 'سحبة اللف مش بترفع العقوبة');
  assert.match(engine, /GenTuning\.retryLastN\(p\.repeatLastN\)/, 'سحبة اللف مش بتوسّع النافذة');
  /* التوليد العادي (أول سحبة) بيفضل على القيم المختارة. */
  assert.match(engine, /generate\(system: String\?, prompt: String, timeoutMs: Long, onChunk: \(String\) -> Unit\): String =\s*\n\s*generate\(system, prompt, timeoutMs, GenParams\.tuned\(\), onChunk\)/,
    'التوليد العادي مش على tuned');
  assert.match(tuning, /const val RETRY_PENALTY = 1\.15/, 'سحبة اللف مش ١.١٥ لو العقوبة مقفولة');
  assert.match(tuning, /const val RETRY_LAST_N = 64/, 'سحبة اللف مش على ٦٤');
});

test('quoted text is shown as it is: the passages path never runs generation', () => {
  /* askBooksNow = مقاطع الكتب زي ما هي، من غير توليد. askBooksModelNow = الموديل (اختياري). */
  const plain = brain.slice(brain.indexOf('private fun askBooksNow'), brain.indexOf('private fun askBooksModelNow'));
  assert.ok(plain.length > 40, 'askBooksNow مش موجودة');
  assert.ok(!/generate\s*=/.test(plain), 'مسار المقاطع بيمرّ على الموديل — العقوبة هتلمس النص المنقول');
  const model = brain.slice(brain.indexOf('private fun askBooksModelNow'), brain.indexOf('private fun askBooksModelNow') + 900);
  assert.match(model, /generate\s*=/, 'مسار الموديل مش بيمرّ على التوليد');
});

test('the numbers the app reports are the ones it runs with', () => {
  assert.match(brain, /out\.put\("repeatPenalty", GenTuning\.penalty\)/, 'التقرير مش بيقول العقوبة');
  assert.match(brain, /out\.put\("repeatLastN", GenTuning\.lastN\)/, 'التقرير مش بيقول آخر توكن');
  assert.match(brain, /getFloat\("repeatPenalty", GenTuning\.DEFAULT_PENALTY\.toFloat\(\)\)/, 'الإعداد المحفوظ مش مقروء');
});
