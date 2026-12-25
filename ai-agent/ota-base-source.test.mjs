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
check(/Android\.readAsset\('www\/app\.html'\)/.test(src), 'الأساس التاني صفحة الـAPK من الجسر (readAsset)');
check(!/__nvSelfSrc/.test(src.replace(/\/\*[\s\S]*?\*\//g, '')), '__nvSelfSrc اتشال من السلسلة');

/* الأساس من readAsset بيشتغل فعلًا */
const sb2 = { console, JSON, String, Object, RegExp, Date, Number, Array, localStorage: { getItem: () => null }, window: {} };
sb2.Android = { readAsset: (pth) => (pth === 'www/app.html' ? ('<html>' + 'x'.repeat(50001) + '</html>') : '') };
vm.createContext(sb2);
vm.runInContext('function nvIdbGetKey(){}', sb2);
vm.runInContext('async '+fnSource('nvOtaBaseSource'), sb2);
const base = await vm.runInContext('nvOtaBaseSource()', sb2);
check(typeof base === 'string' && base.length > 50000 && base.indexOf('www') < 0, 'الأساس رجع من readAsset');

/* زرار متشال فعلًا: الرفض بيسمّي الزرار باسمه الظاهر، مش رقمه بس */
const pushLine = (page.match(/goneButtons\.push\([^;]*\)/) || [''])[0];
check(/b\.label/.test(pushLine), 'الرفض بيكتب الاسم الظاهر للزرار');
check(/#/.test(pushLine), 'وبيحط الـid كمان عشان يتلاقى');

console.log(failed === 0 ? 'PASS: كل التستات عدّت' : 'FAIL: ' + failed + ' تست فشل');
process.exit(failed === 0 ? 0 : 1);
