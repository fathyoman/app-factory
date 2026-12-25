/* «تحديث Nova» أول عنصر في صندوق الإعدادات — بعد التيدى وبعد كروت الجافاسكريبت.
 *   node ai-agent/upd-section-top.test.mjs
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

/* الشكل: القسم والكارت ليهم ids */
check(/<div class="sech" id="updSecHead">تحديث Nova<\/div>/.test(page), 'قسم التحديث معرّف بـid');
check(/<div class="card" id="updSecCard">/.test(page), 'وكارته معرّفة بـid');
check(page.indexOf("'تحديث Nova'") < 0 || !/NV_ADV_TITLES=\[[^\]]*'تحديث Nova'/.test(page), 'مش في قايمة الأقسام المتقدمة');
check(/nvSettingsTidy\([^)]*\)[^]*?nvUpdTop\(/.test(page.slice(page.indexOf('try{nvSettingsTidy'), page.indexOf('try{nvSettingsTidy') + 400)),
  'النقل بيحصل بعد التيدى');

/* النداء المتأخر بعد ما كروت الجافاسكريبت تدخل */
const openAt = page.indexOf('function openSettings(');
const openSrc = page.slice(openAt, openAt + 3000);
check(/setTimeout\(function\(\)\{try\{nvUpdTop\(_sb\);\}/.test(openSrc), 'فيه نداء متأخر لـnvUpdTop جوه openSettings');
check(/\},120\);/.test(openSrc) && (openSrc.match(/nvUpdTop\(_sb\)/g) || []).length >= 2, 'ونداء تاني بعد ١٢٠ مللي للأغلفة المتأخرة');

/* السلوك: النقل بيحط الاتنين في الأول بالترتيب */
const kids = [];
const sbody = {
  firstChild: 'OLD',
  insertBefore(node, ref) { const i = kids.indexOf(ref); if (i < 0) { kids.unshift(node); } else { kids.splice(i, 0, node); } },
};
const head = { id: 'updSecHead' }, card = { id: 'updSecCard' };
const sb = { console, String, Number, Object, document: { getElementById: (id) => (id === 'updSecHead' ? head : (id === 'updSecCard' ? card : null)) } };
vm.createContext(sb);
vm.runInContext(fnSource('nvUpdTop'), sb);
const ok = vm.runInContext('nvUpdTop(__s)', Object.assign(sb, { __s: sbody }));
check(ok === true, 'nvUpdTop رجّعت نجاح');
check(kids[0] === head && kids[1] === card, 'العنوان الأول وبعده الكارت (الترتيب صح)');
check(kids.length === 2, 'مفيش عناصر زيادة اتنقلت');

/* من غير العناصر: بيرجع false بدل ما يرمي */
vm.runInContext('document.getElementById=function(){return null;}', sb);
check(vm.runInContext('nvUpdTop(__s)', Object.assign(sb, { __s: sbody })) === false, 'لو العناصر مش موجودة بيرجع false');

console.log(failed === 0 ? 'PASS: كل التستات عدّت' : 'FAIL: ' + failed + ' تست فشل');
process.exit(failed === 0 ? 0 : 1);
