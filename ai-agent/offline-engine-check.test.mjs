/* فحص المحرك الأوفلاين: ملف + حجم + محرك + أول رد، والنتيجة بكلام.
 *   node ai-agent/offline-engine-check.test.mjs
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };
function fnSource(name) {
  const at = page.indexOf('function ' + name + '(');
  if (at < 0) { const a2 = page.indexOf('async function ' + name + '('); if (a2 < 0) { return ''; } let i = page.indexOf('{', a2), d = 0; for (; i < page.length; i++) { if (page[i] === '{') { d++; } else if (page[i] === '}') { d--; if (d === 0) { i++; break; } } } return page.slice(a2, i); }
  let i = page.indexOf('{', at), d = 0;
  for (; i < page.length; i++) { if (page[i] === '{') { d++; } else if (page[i] === '}') { d--; if (d === 0) { i++; break; } } }
  return page.slice(at, i);
}

/* الزرار والحقل موجودين، والفحص مش بيعتمد على نت */
check(/id="offChkBtn"[^>]*onclick="nvOffCheckUi\(\)"/.test(page), 'زرار الفحص موجود في الإعدادات');
check(/id="offChkNote"/.test(page), 'وفيه سطر نتيجة');
const src = fnSource('nvOffCheck');
check(src.length > 0, 'nvOffCheck موجودة');
check(!/fetch\(|XMLHttpRequest|https?:\/\//.test(src.replace(/\/\*[\s\S]*?\*\//g, '')), 'الفحص مابيستخدمش شبكة');

/* السلوك بجسر مزيّف */
function run(status, answer) {
  const sb = { console, JSON, String, Number, Object, Date, Math,
    brainB: () => ({ statusJson: () => JSON.stringify(status) }),
    personaName: () => 'نوفا', localBudget: () => ({}),
    /* البرومبت الحقيقي بييجي من personaLead (اللي بتحقن الخريطة). الهارنس ده بيقيس مسار
       الفحص نفسه، فبنديله نص ثابت — وجود الخريطة في البرومبت مقيس في nv-self.test.mjs. */
    personaLead: () => 'أنت نوفا.',
    nvLocalShortLead: () => 'أنت نوفا.',
    nvLocalShortSys: () => 'أنت نوفا.',
    offlineJob: async () => answer,
  };
  vm.createContext(sb);
  vm.runInContext('async ' + src, sb);
  return vm.runInContext('nvOffCheck()', sb);
}

let r = await run({ fileBytes: 0, expectedBytes: 1000, engine: 'NOT_LOADED' }, { ok: false });
check(r.ok === false && /مش منزّل/.test(r.verdict), 'ملف مش موجود = فشل بالسبب');

r = await run({ fileBytes: 900, expectedBytes: 1000, engine: 'NOT_LOADED' }, { ok: false });
check(r.ok === false && /حجم الملف مش مطابق/.test(r.verdict), 'حجم ناقص = فشل بالسبب');

r = await run({ fileBytes: 1000, expectedBytes: 1000, engine: 'READY' }, { ok: true, text: 'أهلاً' });
check(r.ok === true && /شغال/.test(r.verdict), 'كل حاجة سليمة ورد = شغال');
check(r.lines.join(' ').includes('أهلاً'), 'وأول رد بيتعرض');

r = await run({ fileBytes: 1000, expectedBytes: 1000, engine: 'READY' }, { ok: false, reason: 'الرام مش كفاية' });
check(r.ok === false && /فشل: الرام مش كفاية/.test(r.verdict), 'المحرك ماردّش = فشل بسببه');

/* الشات: البوابة بتتعرف على السؤال */
const gate = fnSource('nvOffAsk');
const g = { console, String, RegExp, Object };
vm.createContext(g);
vm.runInContext(gate, g);
const ask = (t) => vm.runInContext('nvOffAsk(' + JSON.stringify(t) + ')', g);
check(ask('الموديل شغال؟') === true, '«الموديل شغال؟» بتفتح الفحص');
check(ask('المحرك الأوفلاين بيشتغل؟') === true, '«المحرك الأوفلاين بيشتغل؟» كذلك');
check(ask('إزيك يا نوفا') === false, 'الكلام العادي مش فحص');

console.log(failed === 0 ? 'PASS: كل التستات عدّت' : 'FAIL: ' + failed + ' تست فشل');
process.exit(failed === 0 ? 0 : 1);
