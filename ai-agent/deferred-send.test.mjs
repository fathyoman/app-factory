/* الرسالة اللي بتوصل والدور مشغول: بتتبعت لوحدها بعد ما يخلص.
 *   node ai-agent/deferred-send.test.mjs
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

/* الوعد والتنفيذ */
check(/__nvPend=\{text:_ptxt/.test(page), 'النص بيتخزن في __nvPend');
check(/nvFlushPend\(\)/.test(page), 'فيه دالة بتبعت المؤجل');
check(/finally\{[\s\S]{0,120}NV_TURN_GUARD\.leave\(\);try\{nvFlushPend\(\)/.test(page), 'وبتتنادى بعد ما الدور يخلص');
check(/هبعت رسالتك أول ما أخلص/.test(page), 'والرسالة الأولى بتقول إنها هتبعت لوحدها');
check(!/محفوظ، وهكمّل عليه/.test(page), 'والوعد القديم اللي مش متنفّذ اتشال');

/* السلوك */
const sent = [];
const ci = { value: '' };
const win = {};
const sb = { console, String, Number, Object, setTimeout: (f) => f(), window: win,
  document: { getElementById: () => ci }, send: (src) => sent.push(src) };
vm.createContext(sb);
vm.runInContext(fnSource('nvFlushPend'), sb);

win.__nvPend={text:'كده كم في المية',at:1};
const ok = vm.runInContext('nvFlushPend()', sb);
check(ok === true, 'المؤجل اتبعت');
check(ci.value === 'كده كم في المية', 'والنص اتحط في الخانة قبل الإرسال');
check(sent.length === 1 && sent[0] === 'typed', 'والإرسال اتنفّذ فعلًا');
check(win.__nvPend === null, 'والطابور اتفضّى (مفيش إرسال مكرر)');
check(vm.runInContext('nvFlushPend()', sb) === false, 'نداء تاني مابيبعتش حاجة');

/* ٢) الفرع التاني (التطبيق لسه بيجهّز) بيخزّن كمان، والفلاش بيحصل لما ready */
check(/\(busy\|\|!ready\)&&_ptxt/.test(page), 'التخزين بيحصل كمان والتطبيق لسه بيجهّز');
check(/ready=true;[\s\S]{0,200}nvFlushPend\(\)/.test(page), 'والفلاش بيحصل بعد ما ready يبقى true');

/* ٣) مسودة المستخدم ماتتمسحش */
const ci2 = { value: 'كلام جديد بكتبه' };
const win2 = {};
const sb2 = { console, String, Number, Object, setTimeout: (f) => f(), window: win2,
  document: { getElementById: () => ci2 }, send: () => {} };
vm.createContext(sb2);
vm.runInContext(fnSource('nvFlushPend'), sb2);
win2.__nvPend = { text: 'الرسالة المؤجلة', at: 1 };
vm.runInContext('nvFlushPend()', sb2);
check(ci2.value === 'كلام جديد بكتبه', 'مسودة المستخدم ماتتمسحش');
check(win2.__nvSendText === 'الرسالة المؤجلة', 'والمؤجل بيتبعت بالاوفّر رايد من غير ما يلمس الخانة');

/* ٤) send() نفسها بتحمي المسودة: التفريغ مش بيحصل لو النص جه من الطابور والخانة فيها كلام تاني */
check(/if\(!window\.__nvSentFromPend\|\|String\(inp\.value\|\|''\)\.trim\(\)===String\(shown\|\|''\)\.trim\(\)\)\{inp\.value='';\}/.test(page),
  'تفريغ الخانة في send() بقى مشروط بالمصدر والمسودة');
check(/window\.__nvSentFromPend=0;/.test(page), 'والعلم بيتشال بعد الاستخدام');
check(/window\.__nvSentFromPend=1;/.test(page), 'وبيتعلّم في nvFlushPend');

console.log(failed === 0 ? 'PASS: كل التستات عدّت' : 'FAIL: ' + failed + ' تست فشل');
process.exit(failed === 0 ? 0 : 1);
