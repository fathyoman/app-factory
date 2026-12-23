/* «نوفا تبدأ بالكلام»: سبب حقيقي → سؤال بسطر. مفيش سبب → سكوت.
 * فتحي: «إنها تسأل»، مش تقرير ولا إعلان.
 *
 *   node ai-agent/init-talk.test.mjs
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

function fnSource(name){
  const at = page.indexOf('function ' + name + '(');
  if (at < 0) { return ''; }
  let i = page.indexOf('{', at), d = 0;
  for (; i < page.length; i++) { if (page[i] === '{') { d++; } else if (page[i] === '}') { d--; if (d === 0) { i++; break; } } }
  return page.slice(at, i);
}

function box(store, hist) {
  const sb = {
    console, Date, Math, JSON, String, Number, Object, Array, RegExp, Error,
    localStorage: {
      getItem: (k) => (k in store ? store[k] : null),
      setItem: (k, v) => { store[k] = String(v); },
      removeItem: (k) => { delete store[k]; },
    },
    HIST: hist || [],
    NV_INIT_QUIET_FROM: 22, NV_INIT_QUIET_TO: 8, NV_INIT_MAX_PER_DAY: 2,
    NV_INIT_SNOOZE_DAYS: 3, NV_INIT_STALL_DAYS: 3,
    nvLog: () => {}, nvProjNorm: (x) => String(x || ''),
    openTasks: () => (store.__tasks || []).filter(t => !t.done),
  };
  sb.window = sb; sb.globalThis = sb;
  vm.createContext(sb);
  for (const f of ['nvInitState','nvInitSave','nvInitDayKey','nvInitQuiet','nvLessons','nvLessonFor','nvInitReasons','nvInitDecide']) {
    const src = fnSource(f); if (src) { vm.runInContext(src, sb); }
  }
  return sb;
}

/* ١) مفيش أي سبب → سكوت */
const empty = box({});
check(vm.runInContext('nvInitDecide(Date.now(),{quietOverride:true}).fire', empty) === false, 'مفيش سبب → مفيش كلام');

/* ٢) مهمة مفتوحة → كلام، وسؤال بسطر */
const store2 = { __tasks: [{ title: 'راجع التقرير', done: false }] };
const b2 = box(store2);
const d2 = vm.runInContext('nvInitDecide(Date.now(),{quietOverride:true})', b2);
check(d2.fire === true, 'مهمة مفتوحة → بتتكلم');
check(/تحب نبدأ/.test(d2.reason.text), 'والكلام سؤال مش تقرير: ' + d2.reason.text.slice(0, 50));
check(d2.reason.text.split('\n').length === 1, 'وسطر واحد');

/* ٣) خيط كلام من امبارح → كلام بسؤال */
const yest = Date.now() - 30 * 3600 * 1000;
const b3 = box({}, [{ role: 'user', text: 'كنت عايز أرتب موضوع الشغل الجديد ده', ts: yest }]);
const d3 = vm.runInContext('nvInitDecide(Date.now(),{quietOverride:true})', b3);
check(d3.fire === true && d3.reason.kind === 'thread', 'كلام امبارح من غير متابعة → بتسأل عنه');
check(/تحب نكمّل/.test(d3.reason.text), 'وبسؤال: ' + d3.reason.text.slice(0, 50));

/* ٤) ساعات الهدوء → سكوت */
const b4 = box({ __tasks: [{ title: 'حاجة', done: false }] });
const quietHour = new Date(); quietHour.setHours(23, 0, 0, 0);
check(vm.runInContext('nvInitDecide(' + quietHour.getTime() + ').fire', b4) === false, 'ساعات الهدوء → سكوت');

/* ٥) السقف → سكوت */
/* ساعة مثبتة: التست ما بيقاش معتمد على ساعة الحائط خالص. المفتاح بيتحسب من نفس اللحظة
   المثبتة اللي بتتبعت للكود، فالفرق بين UTC والمحلي مش ممكن يخلي التست يقع (حصل قبل كده
   ساعتين كل ليلة، بعد نص الليل المحلي). */
const T5 = Date.parse('2026-12-23T15:00:00+02:00');
const b5day = vm.runInContext('nvInitDayKey(' + T5 + ')', box({}));
const b5 = box({ __tasks: [{ title: 'حاجة', done: false }], aiInit: JSON.stringify({ day: b5day, count: 2 }) });
check(vm.runInContext('nvInitDecide(' + T5 + ',{quietOverride:true}).fire', b5) === false, 'السقف (٢) → سكوت');
/* ونفس اللحظة + ٢٤ ساعة: اليوم اتغيّر، فالسقف ما بقاش ينطبق → بتتكلم. ده اللي بيثبت إن
   المفتاح جاي من الساعة المثبتة نفسها مش من ساعة الحائط. */
const T5b = T5 + 24 * 3600 * 1000;
check(vm.runInContext('nvInitDecide(' + T5b + ',{quietOverride:true}).fire', b5) === true, 'اليوم اللي بعده → السقف ما بقاش ينطبق');

/* ٦) اللوج إلزامي */
check(/nvLog\('init','silent: '/.test(page) && /nvLog\('init','fired: '/.test(page), 'اللوج بيسجل الكلام والسكوت وليه');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
