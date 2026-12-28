/* بند أمان 8: محرك GGUF واحد للعملية كلها.
 * الوكيل والشات لازم يستخدموا نفس LocalBrainManager ونفس JNI context؛ فتح نسخة ثانية من نفس
 * الملف يكرر الذاكرة ويصطدم بحجز HeavyModelSlot. الاختبار يتأكد من الربط الفعلي لا من وجود
 * forModel وحدها. الاختبار ثابت؛ قياس RAM الفعلي يحتاج هاتفًا.
 * التشغيل: node ai-agent/nova-heavy-model.test.mjs */
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const read = (p) => readFileSync(join(repo, p), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (cond, m) => (cond ? ok(m) : bad(m));

const slot = read('app/src/main/java/com/builder/htmlapp/localbrain/HeavyModelSlot.kt');
const mgr = read('app/src/main/java/com/builder/htmlapp/localbrain/LocalBrainManager.kt');
const jni = read('app/src/main/java/com/builder/htmlapp/engine/JniLlamaEngine.kt');
const gguf = read('app/src/main/java/com/builder/htmlapp/localbrain/GgufBrain.kt');
const probes = read('app/src/main/java/com/builder/htmlapp/localbrain/AndroidProbes.kt');

/* ---- البوابة نفسها ---- */
check(/class HeavyModelSlot/.test(slot), 'HeavyModelSlot موجودة');
check(/fun tryReserve\(/.test(slot), 'tryReserve موجودة');
check(/fun release\(/.test(slot), 'release موجودة');
check(/val process = HeavyModelSlot\(\)/.test(slot), 'في نسخة واحدة للعملية كلها (process)');
check(/fun busyMessage\(/.test(slot), 'busyMessage موجودة');
check(slot.includes('موديل تقيل شغال'), 'رسالة الرفض بتقول إن فيه موديل شغال');
check(slot.includes('اقفل اللي شغال الأول'), 'رسالة الرفض بتقول له يعمل إيه');

/* ---- مدير الدماغ: الحجز قبل أي تحميل، والفك عند الفشل وعند الإغلاق ---- */
const loadIdx = mgr.indexOf('fun load(): LoadResult');
const loadBody = loadIdx < 0 ? '' : mgr.slice(loadIdx, mgr.indexOf('fun generate(', loadIdx));
check(loadBody.length > 0, 'load() موجودة');
check(/slot\.tryReserve\(slotKey, slotName\)/.test(loadBody), 'load() بتحجز المكان');
check(/FailureKind\.BUSY/.test(loadBody), 'الرفض بيرجع FailureKind.BUSY');
check(loadBody.indexOf('tryReserve') < loadBody.indexOf('engineFactory'),
  'الحجز بيحصل قبل ما المحرك يتحمل (مش بعده)');
check(/private fun fail\([\s\S]{0,400}?slot\.release\(slotKey\)/.test(mgr), 'التحميل الفاشل بيفك المكان');
check(/fun unload\(\)/.test(mgr) && /unloadPending/.test(mgr) && /unloaded after generation finished/.test(mgr) && /slot\.release\(slotKey\)/.test(mgr), 'الإغلاق بيأجل تحرير المكان لحد ما التوليد يخلص');
check(/private val slot: HeavyModelSlot = HeavyModelSlot\.process/.test(mgr),
  'الافتراضي هو مكان العملية كله، مش مكان خاص بكل مدير');

/* ---- موديل الأوامر (llama.cpp): نفس البوابة ---- */
check(/import com\.builder\.htmlapp\.localbrain\.HeavyModelSlot/.test(jni), 'محرك llama بيستورد البوابة');
/* المحرك بيحجز بمفتاحه، والافتراضي لسه SLOT_OWNER؛ والمدير بيبلّغه مفتاحه قبل التحميل عشان
   ما يبقوش حجزين لنفس الموديل (23 ديسمبر: «فيه موديل تقيل شغال (دماغ نوفا)» على أول سؤال). */
check(/HeavyModelSlot\.process\.tryReserve\(slotOwner, SLOT_LABEL\)/.test(jni), 'محرك llama بيحجز المكان');
check(/private var slotOwner: String = SLOT_OWNER/.test(jni), 'مفتاح المحرك الافتراضي هو SLOT_OWNER');
check(/override fun bindSlot\(owner: String\)/.test(jni), 'المحرك بيقبل مفتاح المدير (SlotBound)');
check(/\(e as\? SlotBound\)\?\.bindSlot\(slotKey\)/.test(mgr), 'المدير بيبلّغ المحرك بمفتاحه قبل التحميل');
check(loadBody.indexOf('bindSlot') > 0 && loadBody.indexOf('bindSlot') < loadBody.indexOf('e.load('),
  'التبليغ بيحصل قبل تحميل المحرك');
check(/check\(HeavyModelSlot\.process\.tryReserve/.test(jni),
  'الرفض بيرمي رسالة الشاشة، مش OOM');
check(/private fun openIfNeeded\(\)/.test(jni), 'الفتح في مكان واحد للاتنين (greedy و sampling)');
const opens = (jni.match(/native\.init\(/g) || []).length;
check(opens === 1, 'مفيش فتح تاني للموديل بره openIfNeeded: ' + opens);
check(/fun close\(\)[\s\S]{0,200}?HeavyModelSlot\.process\.release\(slotOwner\)/.test(jni),
  'close() بيفك المكان');
check(/catch \(t: Throwable\)[\s\S]{0,220}?release\(slotOwner\)[\s\S]{0,100}?throw t/.test(jni),
  'استثناء تهيئة JNI بيفك الحجز قبل ما يرجع الخطأ');
check(/if \(opened == 0L\)[\s\S]{0,180}?release\(slotOwner\)[\s\S]{0,80}?llama model load failed/.test(jni),
  'مقبض JNI الفاضي بيفك الحجز قبل رسالة الفشل');

/* ---- محرك واحد لكل ملف موديل: المهمة التانية بتستخدم اللي في الذاكرة، مش بتحمل نسخة تانية ---- */
check(/fun forModel\(/.test(jni), 'في محرك مشترك لكل ملف موديل (forModel)');
check(/computeIfAbsent/.test(jni), 'المحرك المشترك بيتخزن ويتعاد استخدامه');
const mainJava = read('app/src/main/java/com/builder/htmlapp/MainActivity.java');
const cmdsJava = read('app/src/main/java/com/builder/htmlapp/NovaCommands.java');
const seeJava = read('app/src/main/java/com/builder/htmlapp/see/SeeWithMeService.kt');
const agentAdapter = read('app/src/main/java/com/builder/htmlapp/engine/GgufBrainModelClient.kt');
check(/GgufBrainModelClient\.forContext\(MainActivity\.this\)/.test(mainJava),
  'مسار المهمة في MainActivity بيستخدم مدير الدماغ المشترك');
check((cmdsJava.match(/GgufBrainModelClient\.forContext\(ctx\)/g) || []).length === 3,
  'مسارات NovaCommands الثلاثة (الرئيسي والفرعي وحلقة الأدوات) بتستخدم مدير الدماغ المشترك');
check(/GgufBrainModelClient\.forContext\(this\)/.test(seeJava),
  'مسار شوف معايا بيستخدم مدير الدماغ المشترك');
check(/GgufBrain\.manager\(app\)\.generate\(system, user\)/.test(agentAdapter),
  'المحول بيوجه التوليد لنفس GgufBrain.manager');
check(!/JniLlamaEngine\.forModel\(/.test(mainJava + cmdsJava + seeJava),
  'مفيش مسار وكيل بيفتح JNI engine مستقل لكل مهمة');
check(!/new com\.builder\.htmlapp\.engine\.JniLlamaEngine\(/.test(mainJava + cmdsJava + seeJava),
  'مفيش محرك JNI جديد بيتعمل من مسار الوكيل');

/* ---- الاتنين في الإنتاج بيمروا على البوابة (مش بيستخدموا مكان خاص) ---- */
const ggufNew = gguf.slice(gguf.indexOf('LocalBrainManager('), gguf.indexOf('manager = fresh'));
check(ggufNew.length > 0 && !/slot\s*=/.test(ggufNew), 'دماغ GGUF بياخد مكان العملية الافتراضي');
const litertNew = probes.slice(probes.indexOf('LocalBrainManager('));
check(litertNew.length > 0 && !/slot\s*=/.test(litertNew), 'دماغ LiteRT بياخد مكان العملية الافتراضي');

console.log(failures ? `FAILURES: ${failures}` : 'ALL OK');
process.exit(failures ? 1 : 0);
