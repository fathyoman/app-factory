/* الحزمة لما تتطبق، الصفحة الشغالة لازم تبقى هي الجديدة — من غير ما فتحي يقفل التطبيق.
 * العيب اللي حصل مع v66: اتخزنت واتعلّمت «مطبّقة»، والـWebView فضل على الصفحة القديمة.
 *
 *   node ai-agent/apply-reload.test.mjs
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

check(/function nvOtaApply\(\)/.test(page), 'مفيش دالة تطبيق');
check(/location\.reload\(\)/.test(page), 'التطبيق مش بيعمل reload حقيقي للصفحة');
check(!/function nvOtaApply\(\)\{location\.replace\(location\.pathname\.replace\(\/app/.test(page), 'التطبيق لسه بيعتمد على مسار واحد بس');
check(!/اقفل التطبيق وافتحه/.test(page.slice(page.indexOf('nvOtaMsg(nvOtaInfo()'), page.indexOf('nvOtaMsg(nvOtaInfo()') + 400)), 'لسه فيه «اقفل وافتح» في مسار التطبيق');

/* الرد على سؤال التحديث: النسخة الحالية الأول، ومفيش «مافيش» لوحدها. */
{
  const src = page.slice(page.indexOf('function nvRunningLabel(){'), page.indexOf('async function nvOtaAnswer(){') + 1200);
  const store = { nvOtaArt: '66' };
  const box = {
    localStorage: { getItem: (k) => (k in store ? store[k] : null) },
    window: { __nvVC: 1326 }, Number, isFinite, String, Promise, JSON,
    fetch: async () => ({ ok: false }), nvOtaStored: (cb) => cb({ ver: '66', seq: '51', html: true }),
    nvVerLabel: (i) => 'نسخة ' + Number(i && i.ver),
  };
  vm.createContext(box);
  vm.runInContext(src.slice(0, src.indexOf('async function nvOtaAnswer(){')) + '\nthis.run=nvRunningLabel;', box);
  check(box.run() === 'نسخة 66', 'الإصدار الشغال مش بيتقرا صح: ' + box.run());
}

/* حالة «مطبّق» لازم تعني إن الصفحة هي الجديدة: مفيش «لسه ما اطبقتش» لما الرقمين متساويين. */
check(/var same=Number\(stored\.ver\)===applied/.test(page), 'الرد لسه بيعتبر الحزمة المطبّقة «لسه ما اطبقتش»');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
