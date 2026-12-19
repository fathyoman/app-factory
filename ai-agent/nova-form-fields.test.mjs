/* خطوة قراءة حقول الشاشة (تعبئة الفورم، الجزء الكوتلن).
 * اللي بيتأكد منه: الجسر محمي بـisTrustedCaller، والخدمة بتمشي على بوابة الخصوصية، ومفيش قيمة
 * بتتقرا من خانة مليانة (بنقرا التلميح/الوصف/المعرّف بس)، وخانة السر بتتعلّم كسر، والكتابة نفسها
 * لسه بترفض خانة الباسورد في الخدمة.
 * اللي مابيتأكدش منه: إن شجرة إمكانية الوصول على تليفون حقيقي بترجّع الحقول دي — ده محتاج جهاز.
 * التشغيل: node ai-agent/nova-form-fields.test.mjs */
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const svc = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/NovaAccessibilityService.java'), 'utf8');
const main = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (cond, m) => (cond ? ok(m) : bad(m));

/* ---- الجسر ---- */
const bridgeIdx = main.indexOf('public String formFields()');
check(bridgeIdx > 0, 'جسر formFields موجود');
const bridge = main.slice(bridgeIdx, bridgeIdx + 420);
check(/isTrustedCaller\(\)/.test(bridge), 'الجسر بيرفض المتصل غير الموثوق');
check(/instance/.test(bridge) && /formFieldsJson\(40\)/.test(bridge), 'الجسر بينده على الخدمة');
check(/return "\[\]"/.test(bridge), 'من غير خدمة بيرجع قايمة فاضية، مش خطأ');

/* ---- الخدمة ---- */
const svcIdx = svc.indexOf('public String formFieldsJson(int max)');
check(svcIdx > 0, 'formFieldsJson موجودة');
const body = svc.slice(svcIdx, svc.indexOf('private void collectFormFields'));
check(/CapturePolicy/.test(body), 'بتمشي على بوابة الخصوصية زي زرار المشاركة');
check(/getRootInActiveWindow\(\)/.test(body), 'بتقرا الشاشة الحالية بس');
check(/Math\.min\(max, 80\)/.test(body), 'فيه سقف لعدد الحقول');

const walk = svc.slice(svc.indexOf('private void collectFormFields'), svc.indexOf('/** One frame of the screen as a bitmap'));
check(/isEditable\(\)/.test(walk) && /isVisibleToUser\(\)/.test(walk), 'بترجّع الحقول القابلة للكتابة والظاهرة بس');
check(/getHintText\(\)/.test(walk), 'بتقرا التلميح');
check(/getContentDescription\(\)/.test(walk), 'وبعده الوصف');
check(/getViewIdResourceName\(\)/.test(walk), 'وبعده اسم المعرّف');
check(!/getText\(\)/.test(walk), 'مفيش قراءة لنص الخانة (ده ممكن يكون القيمة)');
check(/put\("secret", node\.isPassword\(\)\)/.test(walk), 'خانة السر بتتعلّم كسر');
check(/depth > 40/.test(walk), 'فيه سقف للعمق');

/* ---- حارس الكتابة القديم لسه في مكانه ---- */
const typeIdx = svc.indexOf('public boolean type(String text)');
const typeBody = svc.slice(typeIdx, typeIdx + 1400);
check(/isPassword\(\)/.test(typeBody), 'الكتابة لسه بترفض خانة الباسورد');
check(/ACTION_SET_TEXT/.test(typeBody), 'الكتابة لسه بـACTION_SET_TEXT');
check(/allowedNow\(root\)/.test(typeBody), 'الكتابة لسه بتمشي على بوابة السياسة');

console.log(failures ? `FAILURES: ${failures}` : 'ALL OK');
process.exit(failures ? 1 : 0);
