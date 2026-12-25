/* أساس المقارنة في فحص الحزمة: مصدر الصفحة الشغالة، مش صورة DOM.
 *
 *   node ai-agent/ota-base-source.test.mjs
 *
 * السبب (٢٥ ديسمبر): الحزمة v97 اترفضت على جهاز فتحي بـ«أزرار اختفت»، والقياس قال إن
 * v96→v97 = ١٧٩→١٨٢ زرار وصفر اختفى، وإن النص اللي «اختفت» أزراره مش موجود حرفيًا في أي
 * صفحة (بيتبني في الرام). فالأساس كان صورة DOM حيّ، والحزمة الساكنة ماقدرش تحتويها.
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

function fnSource(name) {
  const at = page.indexOf('function ' + name + '(');
  if (at < 0) { return ''; }
  let i = page.indexOf('{', at), d = 0;
  for (; i < page.length; i++) { if (page[i] === '{') { d++; } else if (page[i] === '}') { d--; if (d === 0) { i++; break; } } }
  return page.slice(at, i);
}

/* ١) الأساس مابيقعش على الـDOM */
const src = fnSource('nvOtaBaseSource');
check(src.length > 0, 'nvOtaBaseSource موجودة');
check(!/documentElement\s*\.\s*outerHTML/.test(src.replace(/\/\*[\s\S]*?\*\//g, '')),
  'الأساس مابياخدش صورة DOM (الكومنت مسموح، الكود لأ)');
check(/return '';/.test(src), 'ومفيش أساس = سترينج فاضي، مش دوم');

/* ٢) رأس الحزمة بيتقرا من الملف نفسه */
const sb = { console, JSON, String, Object, RegExp, Date, Number, Array,
  window: {}, localStorage: { getItem: () => null, setItem: () => {} }, navigator: {} };
vm.createContext(sb);
vm.runInContext(fnSource('nvOtaHeadOf'), sb);
const head = vm.runInContext('nvOtaHeadOf(__h)', Object.assign(sb, {
  __h: '<html></html>\n<!--NOVA-OTA {"ver": 97, "base": 1353, "minNative": 1321}-->\n',
}));
check(head && head.ver === 97 && head.base === 1353 && head.minNative === 1321, 'ver/base/minNative بتتقرا من الرأس');
check(vm.runInContext('nvOtaHeadOf(__h)', Object.assign(sb, { __h: '<html></html>' })) === null, 'صفحة بلا ختم = null مش تخمين');

/* ٣) التقرير بيكمّل الحقول من الصفحة اللي افحصت */
vm.runInContext(fnSource('nvRejectReport'), sb);
const rep = vm.runInContext('nvRejectReport(__d)', Object.assign(sb, {
  __d: { info: {}, meta: {}, gate: { bad: ['سبب'] }, html: '<html></html><!--NOVA-OTA {"ver": 97, "base": 1353, "minNative": 1321}-->' },
}));
check(/ver: 97/.test(rep), 'التقرير بيقول ver من الملف');
check(/base: 1353/.test(rep), 'و base من الملف');
check(!/ver: \?/.test(rep), 'ومفيش «؟» في الحقول اللي اتقرت');

/* ٤) مفيش أساس = تحذير، مش رفض مخترع */
check(/مفيش صفحة شغالة متخزنة أقارن بيها/.test(page), 'الفحص بيقول إنه مش قادر يقارن');
const stat = fnSource('nvFullStatic');
check(/if\(currentHtml\)/.test(stat), 'مقارنة الانحدار مربوطة بوجود أساس');

console.log(failed === 0 ? 'PASS: كل التستات عدّت' : 'FAIL: ' + failed + ' تست فشل');
process.exit(failed === 0 ? 0 : 1);
