/* الأدوات البسيطة بتقول اللي حصل فعلًا، ورسالة البحث بقت بكلام مفهوم.
 * التشغيل:  node ai-agent/simple-tools-honesty.test.mjs
 *
 * اللي بيتأكد منه فعليًا: نصوص الفروع في الصفحة وردّ الجسر في MainActivity (قراءة مصدر). اللي
 * مابيتأكدش منه: ظهور الإشعار أو التوست على شاشة الموبايل.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');
const JAVA = readFileSync(join(repo, 'app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');

let failed = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failed++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

const branch = (name) => {
  const i = PAGE.indexOf("if(name==='" + name + "'");
  return i < 0 ? '' : PAGE.slice(i, i + 700);
};

/* 1) notify: the bridge says whether it was shown or held for permission */
const notifyJava = JAVA.slice(JAVA.indexOf('public String notify('), JAVA.indexOf('public String notify(') + 900);
check(notifyJava.indexOf('return "shown"') > 0, 'the notify bridge reports a shown notification');
check(notifyJava.indexOf('return "permission"') > 0, 'and reports a notification held for the permission');
check(branch('notify').indexOf("return 'تم'") < 0, 'the notify tool no longer answers "done" by itself');
check(branch('notify').indexOf('صلاحية الإشعارات مقفولة') > 0, 'it tells the model when the permission is off');

/* 2) copy: only "copied" when the clipboard took it */
const copyJava = JAVA.slice(JAVA.indexOf('public String copyText('), JAVA.indexOf('public String copyText(') + 700);
check(copyJava.indexOf('return "copied"') > 0, 'the clipboard bridge reports a real copy');
check(copyJava.indexOf('return "no"') > 0, 'and a missing clipboard is not a copy');
check(branch('copy_text').indexOf('مقدرتش أنسخ') > 0, 'the copy tool has a failure answer');

/* 3) toast and share say what they are: a request and a chooser */
check(branch('toast').indexOf('مش تأكيد إنه ظهر') > 0, 'the toast tool says it is not confirmation');
/* ٢٧ ديسمبر: «اتفتح شيت المشاركة» ادّعاء مش مثبت — الجسر مابيردش. النص بقى «طلبت فتح شيت المشاركة». */
check(branch('share_text').indexOf('طلبت فتح شيت المشاركة') > 0, 'the share tool says the sheet opened, not that it sent');

/* 4) recall speaks Arabic, not a database name */
const recall = branch('recall');
check(recall.indexOf('IndexedDB') < 0, 'the recall fallback no longer names IndexedDB');
check(recall.indexOf('بدوّر في المحادثة والملاحظات') > 0, 'and says what it does instead');

/* 5) the duplicate morning_summary is gone */
const count = (PAGE.match(/if\(name==='morning_summary'\)/g) || []).length;
check(count === 1, 'morning_summary is dispatched once, not twice (found ' + count + ')');

process.exit(failed ? 1 : 0);
