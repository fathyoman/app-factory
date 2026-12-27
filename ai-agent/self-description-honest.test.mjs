/* وصف نوفا لنفسها: حدود حقيقية مش شعارات.
 *
 * اللي حصل (فتحي، ٢٧ ديسمبر ١٠:١٦م): سألها «إيه اللي تعرفه واللي متعرفه» فردّت بغلط من عندنا:
 *   · «الفلوس والمدفوعات مرفوضة تماماً ومنعاً باتاً» — وده مش كلامه. قاعدته: أي تصرف بفلوس محتاج
 *     إذنه الأول. الحدّ «بإذني»، مش «ممنوع للأبد».
 *   · «قراءة صفحات الويب شغال 100%» — ادعاء مش مقاس. فيه صفحات محتاجة تسجيل دخول، وصفحات بتبني
 *     نفسها بالجافاسكريبت، وملفات PDF: دول مش بتتقرا، والسبب بيتقال.
 *   · «96 أداة، عدد الممنوعات = 0» كأنه حكم على القدرات — الأرقام دي حالة الإعدادات، مش تقييم.
 *
 *   node ai-agent/self-description-honest.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');
const persona = JSON.parse(readFileSync(join(here, '..', 'app', 'src', 'main', 'assets', 'persona.json'), 'utf8'));

function sliceFn(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at >= 0, 'no function ' + name);
  let i = page.indexOf('{', at);
  let depth = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return page.slice(at, i);
}
function lineFrom(a) {
  const i = page.indexOf(a);
  assert.ok(i > 0, 'line missing: ' + a);
  return page.slice(i, page.indexOf('\n', i));
}
function between(a, b) {
  const i = page.indexOf(a);
  const j = page.indexOf(b, i);
  assert.ok(i > 0 && j > i, 'region missing: ' + a);
  return page.slice(i, j);
}

const MONEY_ABSOLUTE = /مرفوضة تمامًا|ممنوعة تمامًا|مرفوضة تماماً|ممنوعة تماماً/;
const HUNDRED = /100\s*%|١٠٠\s*٪|شغال ١٠٠/;

test('persona.json: الحدّ المالي «بإذني الأول» مش «مرفوض للأبد»', () => {
  const money = persona.sensitive.find((s) => /فلوس/.test(s));
  assert.ok(money, 'مفيش حدّ مالي في persona.json');
  assert.doesNotMatch(money, MONEY_ABSOLUTE);
  assert.match(money, /إذن/, 'الحدّ لازم يقول إنه محتاج إذنه: ' + money);
  assert.match(money, /ممنوع من غير/, 'ولازم يقول إنه ممنوع من غير سؤاله: ' + money);
});

test('الصفحة: نفس الحدّ المالي في الـfallback، من غير «تمامًا»', () => {
  const fb = between('var PERSONA_FALLBACK=', 'var PERSONA=null;');
  const money = (fb.match(/sensitive:\[([^\]]*)\]/) || [])[1] || '';
  assert.match(money, /فلوس/);
  assert.doesNotMatch(money, MONEY_ABSOLUTE);
  assert.match(money, /إذن/);
});

test('قاعدة المال في البرومبت: محتاجة موافقته، مش منع مطلق', () => {
  const lead = sliceFn('personaLead');
  assert.doesNotMatch(lead, MONEY_ABSOLUTE, 'قاعدة «ممنوعة تمامًا» لسه في البرومبت');
  assert.match(lead, /من غير إذنه/, 'القاعدة لازم تقول «من غير إذنه»');
  assert.match(lead, /محتاجة موافقته/, 'ولازم تقول إنها محتاجة موافقته');
});

test('حدود قراية الصفحات: بتتقال صريحة بدل «شغال 100%»', () => {
  const net = lineFrom("{t:'الإنترنت'");
  assert.doesNotMatch(net, HUNDRED, 'فيها ادعاء 100%');
  assert.match(net, /تسجيل دخول/, 'لازم تقول إن صفحات تسجيل الدخول مش بتتقرا');
  assert.match(net, /جافاسكريبت/, 'ولازم تقول إن صفحات الجافاسكريبت مش بتتقرا');
  assert.match(net, /PDF/, 'ولازم تقول إن PDF مش بيتقرا');
  assert.match(net, /دليل الجلب/, 'وتقول إنها بترجع دليل الجلب');
});

test('الأرقام: من مصدرها وماتتحولش لحكم على القدرات', () => {
  const numbers = lineFrom("s+=' الأرقام من مصدرها");
  assert.match(numbers, /ماتقولش رقم مش من هنا/);
  assert.match(numbers, /مش متأكد/, 'الأرقام التانية لازم تترد بـ«مش متأكد»');
  /* «١٠٠٪» هنا مثال على ادعاء ممنوع، فهو مذكور بين قوسين عشان يتنهى عنه — مش ادعاء. */
  assert.match(numbers, /«شغال ١٠٠٪»/, 'لازم تسمّي الادعاء ده كمثال ممنوع');
});

test('سطر الصلاحيات: الرقمين حالة إعدادات، مش «كل حاجة مسموحة»', () => {
  const box = {
    console,
    CAP_GROUPS: [{ t: 'x', tools: ['a', 'b'] }],
    nvPermBlocked: () => [],
    NV_PERM_BLOCKED: (n) => 'الأداة «' + n + '» ممنوعة',
    Math
  };
  vm.createContext(box);
  vm.runInContext(sliceFn('capPermLine'), box);
  const line = vm.runInContext('capPermLine()', box);
  assert.doesNotMatch(line, HUNDRED);
  assert.match(line, /حالة إعداداتك/, 'لازم يقول إن الأرقام حالة إعدادات');
  assert.match(line, /مش دليل إن كل حاجة مسموحة/, 'ولازم يمنع قراءة «0 ممنوع» كأنها إذن عام');
  assert.match(line, /الفلوس لسه محتاجة موافقته/);
});

test('قاعدة الصدق: وصف القدرات من القوايم، ومش متأكد بدل التخمين', () => {
  const box = { console };
  vm.createContext(box);
  vm.runInContext(sliceFn('honestyBlock'), box);
  const rules = vm.runInContext('honestyBlock()', box);
  assert.match(rules, /أي وصف لقدراتك/, 'قاعدة القدرات مش موجودة');
  assert.match(rules, /مش متأكد/);
  assert.match(rules, /من القوايم/, 'لازم تربط الوصف بالقوايم الحقيقية');
  assert.doesNotMatch(rules, MONEY_ABSOLUTE, 'قاعدة الصدق نفسها فيها منع مطلق للفلوس');
  assert.doesNotMatch(rules, HUNDRED);
});
