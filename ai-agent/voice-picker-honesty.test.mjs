/* كارت محرك الصوت وقايمة الأصوات: مايوعدوش بحاجة مش بيملكوها.
 * التشغيل:  node ai-agent/voice-picker-honesty.test.mjs
 *
 * اللي بيتأكد منه فعليًا: نصوص الكارت وحالات الصف ومسار الفشل (قراءة مصدر). اللي مابيتأكدش منه:
 * الشكل النهائي على الشاشة.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');
const ARZ = readFileSync(join(repo, 'native-tts/NativeArz.java'), 'utf8');

let failed = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failed++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

/* 1) the engine card */
const paint = PAGE.slice(PAGE.indexOf('function nvTtsEngPaint()'), PAGE.indexOf('function nvTtsEngRow()'));
check(paint.indexOf('دلوقتي اللي بيتكلم: ') > 0, 'the engine card says who is speaking right now');
check(paint.indexOf("'+vsEngine()+'") > 0, 'and it reads that from vsEngine, the same row the screen shows');
check(PAGE.indexOf('لو اخترت واحد، كل الكلام بصوت الموبايل هيخرج منه') < 0,
  'the old promise that picking an engine changes everything is gone');
check(paint.indexOf('اختياره بيأثر لما «صوت الموبايل» هو اللي بيتكلم') > 0,
  'the note says when the choice actually applies');

/* 2) a failed pick is loud and says what is still speaking */
check(PAGE.indexOf('function vlFail(') > 0, 'a failure has its own path, not the quiet line');
const failBody = PAGE.slice(PAGE.indexOf('function vlFail('), PAGE.indexOf('function vlList('));
check(failBody.indexOf('لسه بيتكلم بـ') > 0, 'a failed pick says what is still speaking');
check(failBody.indexOf('#fca5a5') > 0, 'and it is not styled like an ordinary line');
check(PAGE.indexOf("vlMsg('الصوت المصري مش في النسخة دي") < 0, 'the shim failure no longer uses the quiet line');
check(PAGE.indexOf('vlFail(') > 0 && (PAGE.match(/vlFail\(/g) || []).length >= 5,
  'every early failure in the Egyptian pick goes through it');

/* 3) a phone that cannot run the voice says so before offering a download */
check(PAGE.indexOf("if(!s.shim){return ['مش شغال على الجهاز','r'];}") > 0,
  'the row state says the voice cannot work here, instead of "not downloaded"');
check(PAGE.indexOf("'مش متاح':((x.id==='ar'&&!arzSt().have)?'نزّل':'استخدم')") > 0,
  'and the button does not invite a download it cannot finish');

/* 4) the phone's ABI reaches the page, so the message can name it */
check(ARZ.indexOf('"abi\\":') > 0, 'the status carries the phone ABI');
check(ARZ.indexOf('Build.SUPPORTED_ABIS') > 0, 'and reads it from the platform');

process.exit(failed ? 1 : 0);
