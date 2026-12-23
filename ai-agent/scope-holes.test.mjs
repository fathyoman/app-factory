/* الفحص الذاتي مايصرخش على الفاضي: الباراميتر والمتغيّر المحلي مش ثقب نطاق.
 * فتحي (v48): 5 أسماء، 3 منهم إنذار كاذب (textOf باراميتر، schedule وstates محليين).
 * والثقب الحقيقي لازم يفضل يتبلّغ.
 *
 *   node ai-agent/scope-holes.test.mjs
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

function scopeHolesOf(html){
  const start = html.indexOf('var NovaCode=(function(){');
  const tail = html.indexOf('index:build};', start);
  const end = html.indexOf('})();', tail) + 5;
  const sb = {
    console, Date, Math, JSON, String, Number, Array, Object, RegExp, Error, parseInt, parseFloat, isNaN,
    document: { documentElement: { outerHTML: html }, getElementById: () => null },
    localStorage: { getItem: () => null, setItem(){}, removeItem(){} },
    navigator: {}, setTimeout, clearTimeout, setInterval, clearInterval,
  };
  sb.window = sb; sb.globalThis = sb;
  vm.createContext(sb);
  vm.runInContext(html.slice(start, end), sb, { timeout: 20000 });
  return sb.NovaCode.scopeHoles();
}

/* ١) الصفحة الحقيقية: مفيش ثقوب، وبالأخص التلاتة الكذابين */
const real = scopeHolesOf(page);
check(real.length === 0, 'الصفحة الحقيقية: صفر ثقوب (كانت ٥)' +
  (real.length ? ' — ' + real.map(h => h.name).join(', ') : ''));
for (const n of ['textOf', 'schedule', 'states']) {
  check(!real.some(h => h.name === n), 'الإنذار الكاذب «' + n + '» مابقاش يظهر');
}

/* ٢) ثقب حقيقي مزروع: دالة جوه بلوك ملفوف بتتنادى من بلوك تاني */
const probe = page + '\n<script>\n(function(){\n  function nvHoleProbe(){ return 1; }\n})();\n</script>\n<script>\nnvHoleProbe();\n</script>\n';
const holes = scopeHolesOf(probe);
check(holes.some(h => h.name === 'nvHoleProbe'), 'الثقب الحقيقي لسه بيتبلّغ');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
