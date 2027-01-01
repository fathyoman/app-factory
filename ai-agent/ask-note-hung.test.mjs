/* ٣١ ديسمبر: عيبين في الصفحة اللي نزلت في d69e8b10.
 * ١) nvAskText كانت بتكتب window.__nvAskNote وبتتنادى كمان وهي بتبني تاريخ البرومبت — فالعلم
 *    كان بيتلوّث برسالة قديمة. الإصلاح: إعادة حسابه في offlineJob من نص الطلب بعد بناء البرومبت.
 * ٢) window.__nvHung عمره عمر الصفحة وبيتخزّن فيه عدّاد ثواني الطلب الحالي، فبعد طلب علّق
 *    التنبيه كان يظهر فورًا في الطلب اللي بعده بقيمة قديمة.
 *   node ai-agent/ask-note-hung.test.mjs
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');
let failed = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failed++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

const start = page.indexOf('var NV_ASK_CHARS=');
const endAt = page.indexOf('function nvStripThink(');
check(start > 0 && endAt > start, 'بلوك السؤال موجود');
const box = { window: {} };
vm.createContext(box);
vm.runInContext(page.slice(start, endAt) + '\nthis.nvAskText=nvAskText;this.nvAskNote=nvAskNote;', box);
const out = box.nvAskText('ا'.repeat(1300));
check(typeof out === 'string' && out.length === 1300, 'nvAskText بترجع النص كامل تحت السقف');
/* ١ يناير: nvAskText بتكتب العلم زي عقدها الأصلي — التلوّث بيتصلح في offlineJob بإعادة الحساب
   من نص الطلب بعد بناء البرومبت، مش بشيل الكتابة (شيلها كسر ٣ تستات في local-prompt-text). */
check(box.window.__nvAskNote === 'slow', 'nvAskText بتكتب العلم زي عقدها الأصلي (١٣٠٠ → slow)');
check(box.nvAskNote(1300) === 'slow', 'nvAskNote لسه بتصنّف السؤال الطويل (slow)');

const oj = page.indexOf('function offlineJob(');
const head = oj < 0 ? '' : page.slice(oj, oj + 1600);
check(head.includes('__nvHung=0'), 'offlineJob بتصفّر window.__nvHung في أول الطلب');
check(head.includes('__nvHungAt=-99'), 'offlineJob بتصفّر window.__nvHungAt في أول الطلب');
check(/__nvAskNote\s*=\s*nvAskNote\(/.test(head), 'علم السؤال الطويل بيتكتب عند الإرسال من نص الطلب نفسه');

console.log(failed === 0 ? '\nتمام: كله عدّى' : '\nفشل: ' + failed);
process.exit(failed === 0 ? 0 : 1);
