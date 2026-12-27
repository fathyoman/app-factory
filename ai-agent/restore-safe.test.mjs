/* مسار الاسترجاع الآمن (حزمة B) — والمسار القديم ميرجعش.
 *
 * العيب اللي الحارس ده بيقفله: لينك «استرجاع نسخة» كان بينادي `importFile`، وهاندلره كان
 * بينفّذ `DB.clearAll()` **قبل** أي كتابة وبلا تأكيد — ملف مش صالح = «الملف مش صالح» بعد ما
 * البيانات راحت.
 *
 *   node ai-agent/restore-safe.test.mjs [page.html]
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const pagePath = process.argv[2] || join(here, 'index.html');
const page = readFileSync(pagePath, 'utf8');
console.log('الصفحة اللي بتتفحص: ' + pagePath);

let failures = 0;
const check = (c, m) => { if (c) console.log('PASS: ' + m); else { failures++; console.log('FAIL: ' + m); } };

function fn(name) {
  const at0 = page.indexOf('function ' + name + '(');
  if (at0 < 0) return null;
  const at = at0 >= 6 && page.slice(at0 - 6, at0) === 'async ' ? at0 - 6 : at0;
  const i = page.indexOf('{', at);
  let depth = 0;
  for (let k = i; k < page.length; k++) {
    if (page[k] === '{') depth++;
    else if (page[k] === '}') { depth--; if (depth === 0) return page.slice(at, k + 1); }
  }
  return null;
}

/* ١. المسار الخطير مش موجود خلاص. */
check(!page.includes('importFile'), 'مفيش `importFile` في الصفحة (المسح-قبل-الكتابة اتشال)');
check(!/DB\.clearAll\(\)[\s\S]{0,200}?addEventListener\('change'/.test(page), 'مفيش هاندلر تغيير ملف بيمسح قبل ما يقرا');

/* ٢. اللينك موجود وبيتنادى على المسار الآمن. */
const link = /<a href="#" onclick="([^"]+)">استرجاع نسخة<\/a>/.exec(page);
check(link !== null, 'لينك «استرجاع نسخة» موجود');
check(link !== null && link[1].includes('nvRestoreTap'), 'اللينك بينادي nvRestoreTap (مش importFile)');

/* ٣. الاسترجاع بيأكد وياخد نسخة أمان ويتحقق. */
const data = fn('nvRestoreData');
check(data !== null, 'nvRestoreData موجودة');
if (data) {
  check(data.includes('confirmCard'), 'بتسأل قبل ما تمسح');
  check(data.includes('nvBackupData'), 'بتاخد نسخة أمان قبل المسح');
  check(data.includes('clearAll'), 'بتستخدم clearAll بعد النسخة');
  check(/back\.length/.test(data), 'بتتحقق من عدد الرسايل بعد الكتابة');
}

/* ٤. سلوك nvRestoreTap: بينادي المسار الآمن وبيبلّغ بالنتيجة، وبيفشل بهدوء لو رمى. */
const tap = fn('nvRestoreTap');
check(tap !== null, 'nvRestoreTap موجودة');
if (tap) {
  const calls = { msgs: [], restored: 0 };
  const sandbox = {
    console,
    addMsg: (who, text) => calls.msgs.push({ who, text }),
    nvRestoreData: async () => { calls.restored++; return 'اترجعت ١٢ رسالة.'; },
  };
  sandbox.globalThis = sandbox;
  const run = vm.runInContext('(' + tap + ')', vm.createContext(sandbox));
  await run();
  check(calls.restored === 1, 'nvRestoreTap بينادي nvRestoreData مرة واحدة');
  check(calls.msgs.length === 1 && calls.msgs[0].who === 'bot', 'نتيجة الاسترجاع بتوصل في الشات');

  const sandbox2 = {
    console,
    addMsg: (who, text) => calls.msgs.push({ who, text }),
    nvRestoreData: async () => { throw new Error('المخزن رفض'); },
  };
  sandbox2.globalThis = sandbox2;
  const before = calls.msgs.length;
  const run2 = vm.runInContext('(' + tap + ')', vm.createContext(sandbox2));
  await run2();
  check(calls.msgs.length === before + 1, 'فشل الاسترجاع بيتبلّغ، مش بيسكت');
}

/* ٥. المسح وسط رد شغال بيسأل. */
const clearChat = fn('clearChat');
check(clearChat !== null, 'clearChat موجودة');
check(clearChat !== null && /busy/.test(clearChat) && /confirm\(/.test(clearChat), 'clearChat بيسأل لو فيه رد شغال');

console.log(failures ? ('FAILURES: ' + failures) : 'ALL PASS');
process.exit(failures ? 1 : 0);
