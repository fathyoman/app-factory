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
check(/finally\{NV_TURN_GUARD\.leave\(\);try\{nvFlushPend\(\)/.test(page), 'وبتتنادى بعد ما الدور يخلص');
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

console.log(failed === 0 ? 'PASS: كل التستات عدّت' : 'FAIL: ' + failed + ' تست فشل');
process.exit(failed === 0 ? 0 : 1);
