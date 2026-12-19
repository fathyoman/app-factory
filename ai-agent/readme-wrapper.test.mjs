/* بند أمان 7: الـREADME ميقولش حاجة مش حقيقية عن الريبو.
 * السطر اللي كان بيقول «مفيش Gradle wrapper في الريبو» بقى غلط من أول ما الـwrapper اتكومّت،
 * وأي حد بيقرا الـREADME بيدوّر على Gradle في الجهاز على الفاضي.
 * اللي مابيتأكدش منه: إن ./gradlew بيشتغل فعلاً على جهاز نضيف — ده بيتأكد من CI.
 * التشغيل: node ai-agent/readme-wrapper.test.mjs */
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync, existsSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (cond, m) => (cond ? ok(m) : bad(m));

const readme = readFileSync(join(repo, 'README.md'), 'utf8');
const wrapperJar = join(repo, 'gradle/wrapper/gradle-wrapper.jar');
const props = existsSync(join(repo, 'gradle/wrapper/gradle-wrapper.properties'))
  ? readFileSync(join(repo, 'gradle/wrapper/gradle-wrapper.properties'), 'utf8') : '';

check(existsSync(join(repo, 'gradlew')), 'gradlew موجود في الريبو');
check(existsSync(wrapperJar), 'gradle-wrapper.jar موجود');
check(/gradle-8\.7-bin\.zip/.test(props), 'الـwrapper بيجيب Gradle 8.7');

check(!/مفيش Gradle wrapper/.test(readme), 'الـREADME مش بينفي وجود الـwrapper');
check(!/no Gradle wrapper/i.test(readme), 'English line does not deny the wrapper either');
check(readme.includes('./gradlew :app:testDebugUnitTest'), 'الـREADME بيقول الأمر بـ./gradlew');
check(/wrapper في الريبو/.test(readme), 'الـREADME بيقول إن الـwrapper موجود');

/* الـREADME بيوصف الخطوات اللي CI بيعملها فعلاً: نفس اسم الحزمة ونفس الاسم. */
const build = readFileSync(join(repo, '.github/workflows/build-native.yml'), 'utf8');
check(/com\.fathyoman\.aiagent/.test(readme), 'الـREADME بيقول اسم الحزمة الصح');
check(/com\.fathyoman\.aiagent/.test(build), 'CI بيبني نفس اسم الحزمة');

console.log(failures ? `FAILURES: ${failures}` : 'ALL OK');
process.exit(failures ? 1 : 0);
