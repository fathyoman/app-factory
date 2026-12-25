/* التنزيل من الكلام — البوابة بتحقن حقائق والموديل بيرد، والتنفيذ بيقرا الحالة الحقيقية.
 *
 *   node ai-agent/nv-download-command.test.mjs
 *
 * اللي بيتحرس هنا:
 *  ١. البوابة بتفتح على موضوع التنزيل بس، ومش على كلمة وسط كلام طويل.
 *  ٢. مفيش اختيار مفتوح = مفيش تنفيذ: الصفحة مابتاخدش الأمر من الموديل.
 *  ٣. القايمة بتتعرض من الحالة الحقيقية (مكتبة + موديل + كتالوج)، والاختيار بيتطابق معها.
 *  ٤. التنفيذ بيقول الحقيقة في التلات حالات: شغال خلاص، وقف بسبب، وبدأ فعلًا.
 *  ٥. البلوك قبل بنك الردود، ومفيش جملة محفوظة بتتقال من غير حالة.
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

const partsState = { known: true, total: 88, done: 0, bytes: 0, allBytes: 2202041936, installed: false, running: false };
let brainJson = { tierModel: 'qwen3-0.6b', sizeLabel: '0.4 جيجا', state: 'ABSENT', ready: false, reason: '' };
let catalogRows = [
  { id: 'gemma-3-270m', name: 'Gemma 3 270M', sizeLabel: '241 ميجا', verdictKind: 'fits', verdictLabel: 'ينفع على جهازك دلوقتي', verdictWhy: 'الرام والمساحة كفاية دلوقتي.', installed: false },
  { id: 'qwen3-5-0-8b', name: 'Qwen3 0.8B', sizeLabel: '1.1 جيجا', verdictKind: 'needs-ram', verdictLabel: 'ينفع — بس محتاج تفضّي رام', verdictWhy: 'الفاضي دلوقتي 900 ميجا.', installed: false },
];
let started = [];
const K = {
  status: () => JSON.stringify({ parts: partsState }),
  downloadParts: () => { started.push(1); return true; },
};

const sb = {
  console, JSON, String, Number, Object, RegExp, Promise, setTimeout, clearInterval, setInterval, Date,
  window: { NovaKnowledge: K },
  brainB: () => ({ statusJson: () => JSON.stringify(brainJson), download: () => { started.push('brain'); } }),
  catB: () => ({
    device: () => ({ totalRamBytes: 8000000000 }),
    rows: () => catalogRows,
  }),
  catStatus: () => ({}),
  catRaw: () => null,
  catDescJson: () => '',
  nvDlOffer: null,
};
vm.createContext(sb);
for (const f of ['nvDlNorm', 'nvDlMb', 'nvDlAsk', 'nvDlFacts', 'nvDlOfferSet', 'nvDlOfferGet', 'nvDlPick', 'nvDlRun']) {
  const src = fnSource(f);
  check(src.length > 0, 'الدالة ' + f + ' موجودة');
  vm.runInContext(src, sb);
}
vm.runInContext('var nvDlOffer=null;', sb);

const ask = (t) => vm.runInContext('nvDlAsk(' + JSON.stringify(t) + ')', sb);
const pick = (t) => vm.runInContext('nvDlPick(' + JSON.stringify(t) + ')', sb);
const facts = () => vm.runInContext('nvDlFacts()', sb);
const run = (it) => vm.runInContext('nvDlRun(__it)', Object.assign(sb, { __it: it }));

/* ١) البوابة */
for (const t of ['عايز أنزّل حاجة', 'ايه المتاح', 'إيه اللي ينفع يتنزّل', 'نزّل حاجة', 'عايز احمل حاجة', 'نزّل المكتبة']) {
  check(ask(t) === true, 'البوابة بتفتح على: ' + t);
}
check(ask('المكتبة الكبيرة فيها كتب كتير وأنا قريت منها حاجة النهاردة الصبح وكانت جميلة جدًا بصراحة') === false,
  'جملة طويلة فيها كلمة المكتبة مش طلب تنزيل');
check(ask('إزيك يا نوفا') === false, 'كلام عادي مش طلب تنزيل');

/* ٢) مفيش اختيار مفتوح = مفيش تنفيذ */
check(pick('نزّل المكتبة') === null, 'من غير قايمة معروضة مفيش تنفيذ — الموديل هو اللي يرد');

/* ٣) الحقائق من الحالة الحقيقية */
const f1 = facts();
check(f1.items.length >= 2, 'القايمة فيها أكتر من حاجة');
check(f1.lines.join(' ').includes('88'), 'المكتبة بحقائقها (٨٨ جزء)');
check(f1.lines.join(' ').includes('Gemma 3 270M'), 'وموديل من الكتالوج');
check(f1.lines.join(' ').includes('محتاج تفضّي رام'), 'والموديل اللي محتاج رام بيقول السبب');
check(!f1.lines.join(' ').includes('٩٩٩٩'), 'مفيش أرقام مخترعة');

/* القايمة بتتفتح، والاختيار بيتطابق معاها */
vm.runInContext('nvDlOfferSet(__it)', Object.assign(sb, { __it: f1.items }));
const pLib = pick('نزّل المكتبة');
check(pLib && pLib.key === 'library', '«نزّل المكتبة» = المكتبة من القايمة');
const pOrd = pick('التاني');
check(pOrd && pOrd.key === f1.items[1].key, '«التاني» = التاني في القايمة اللي اتعرضت');
check(pick('حاجة مش في القايمة خالص زي الفلوس') === null, 'اختيار مش في القايمة = مفيش تنفيذ');

/* ٤) التلات حالات — مكتبة */
partsState.running = true; partsState.done = 40;
let r = run(pLib);
check(r.action === 'running', 'شغالة خلاص = مش بيبدأ تاني');
check(r.reply.includes('40 من 88'), 'وبتقول وصلت فين');
check(started.length === 0, 'ومش بينادي التنزيل');

partsState.running = false; partsState.done = 0;

/* الرفض المتزامن (الجسر رفض يبدأ) */
const Kref = { status: () => JSON.stringify({ parts: { known: true, total: 88, running: false, why: 'واقف: مستني واي فاي' } }), downloadParts: () => false };
vm.runInContext('window.NovaKnowledge=__k', Object.assign(sb, { __k: Kref }));
r = run({ key: 'library', label: 'المكتبة الكبيرة', state: 'متاحة مش منزّلة', total: 88, done: 0, sizeLabel: '2100 ميجا' });
check(r.action === 'refused' && r.reply.includes('واي فاي'), 'رفض الجسر = السبب الحقيقي مش «تمام»');
vm.runInContext('window.NovaKnowledge=__k', Object.assign(sb, { __k: K }));

const startedBefore = started.length;
const it = { key: 'library', label: 'المكتبة الكبيرة', state: 'متاحة مش منزّلة', total: 88, done: 0, sizeLabel: '2100 ميجا' };
r = run(it);
check(r.action === 'started', 'بدأ فعلًا');
check(started.length === startedBefore + 1, 'وبينادي نفس مسار التنزيل');
check(r.reply.includes('88 جزء'), 'وبيقول كام جزء');
check(typeof r.check === 'function', 'وفيه فحص بعد البدء');
partsState.running = true; partsState.done = 1;
const settled = await r.check();
check(settled.includes('88 جزء') && settled.includes('2100 ميجا'), 'والفحص بيأكد من حالة الجسر بالحجم');

/* ٥) البلوك قبل بنك الردود، ومفيش دالة أمر قديمة */
const pickAt = page.indexOf('nvDlPick(_t)');
const cannedAt = page.indexOf('NovaKnowledgePage.answer(_t');
check(pickAt > 0 && cannedAt > 0 && pickAt < cannedAt, 'التنفيذ بيتقرا قبل بنك الردود');
check(page.indexOf('nvLibIntent') < 0, 'جدول الكلمات القديم اتشال خالص');
const gateAt = page.indexOf('nvDlAsk(_t)');
const modelAt = page.indexOf('حالة حقيقية من الجهاز (استخدمها');
check(gateAt > 0 && modelAt > 0 && gateAt < modelAt, 'بوابة الحقائق بتتحقن قبل ما السياق يوصل للموديل');
check(page.includes('nvDlOfferSet(_dlf.items)'), 'والقايمة اللي بتتعرض هي اللي بتفتح الاختيار');

console.log(failed === 0 ? 'PASS: كل التستات عدّت' : 'FAIL: ' + failed + ' تست فشل');
process.exit(failed === 0 ? 0 : 1);
