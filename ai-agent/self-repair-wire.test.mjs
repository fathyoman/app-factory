/* الإصلاح الذاتي مربوط بالصفحة فعلًا: الوحدة محمّلة، الأمر موصول، والوصفة مش بتتنفذ
 * من غير دليل، والتحقق الفاشل مش نجاح. البريدج الأصلي محصور في مجلدات التطبيق.
 *
 *   node ai-agent/self-repair-wire.test.mjs
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const native = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', import.meta.url), 'utf8');
let failed = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failed++; console.log('FAIL: ' + m); } };

/* ١) الوحدة محمّلة: كانت مكتوبة ومتختبرة ومش محمّلة خالص. */
check(/<script src="nova-repair\.js"><\/script>/.test(page), 'nova-repair.js لازم يكون محمّل في الصفحة');
check(/window\.NovaRepair/.test(page), 'الصفحة بتحاول تستخدم NovaRepair');

/* ٢) المسار والأمر موصولين. */
check(/function nvSelfRepair\s*\(/.test(page), 'مفيش دالة إصلاح في الصفحة');
check(/window\.nvSelfRepair=nvSelfRepair/.test(page), 'دالة الإصلاح مش متاحة');
check(/function nvRepairHost\s*\(/.test(page), 'مفيش host للعمليات');
check(/function nvRepairTrusted\s*\(/.test(page), 'مفيش trusted للقياس والتفعيل');
/* ٢٦ ديسمبر: التفريغ بقى nvBoxClear() (شرط المسودة) بدل _i.value='' المباشر. */
check(/addMsg\('me',_t\);\s*\n\s*if\(_i\)\{nvBoxClear\(\);\}\s*\n\s*var _rp=await nvSelfRepair\(\);\s*\n\s*return;/.test(page), 'أمر «صلّح نفسك» مش موصول قبل الموديل، أو الرسالة مش متسجلة قبل تفريغ المربع');

/* ٣) الأمر من الكلام العادي: ٥ صياغات على الأقل. */
{
  const src = page.slice(page.indexOf('var NV_REPAIR_MAX_CHARS='), page.indexOf('async function nvSelfRepair(){'));
  const box = { nvArNorm: (t) => String(t || '').replace(/[أإآ]/g, 'ا').replace(/ة/g, 'ه').replace(/[؟?،,.]/g, '').trim() };
  vm.createContext(box);
  vm.runInContext(src + '\nthis.f=nvRepairIntent;', box);
  const yes = ['صلح نفسك', 'صلّح نفسك', 'أصلح نفسك', 'فيه حاجة باظت', 'حاجه باظت', 'صلح نفسك يا نوفا', 'اصلح نفسك'];
  yes.forEach(t => check(box.f(t) === true, 'الأمر ما اتعرفش من: «' + t + '»'));
  ['النهاردة الجو حلو', 'افتح يوتيوب', 'إيه التطبيقات اللي عندي'].forEach(t =>
    check(box.f(t) === false, 'جملة مالهاش علاقة اتحسبت أمر إصلاح: «' + t + '»'));
}

/* ٤) مفيش وصفة من غير دليل، والتحقق الفاشل مش نجاح — على الوحدة نفسها. */
await (async () => {
  const mod = readFileSync(new URL('./nova-repair.js', import.meta.url), 'utf8');
  const box = { console, Promise, Date, JSON, Number, String, Array, Math, isFinite, setTimeout };
  box.window = box; box.globalThis = box;
  vm.createContext(box);
  vm.runInContext(mod, box);
  const NR = box.NovaRepair;
  check(!!NR && typeof NR.detect === 'function', 'الوحدة مش محمّلة في الـvm');
  const none = NR.detect([{ kind: 'download', state: 'stopped', got: 0, want: 10 }]);
  const p = none.length ? NR.propose(none[0]) : { ok: false };
  check(!(p && p.ok), 'وصفة اتبنت من غير أرقام دليل');
  const applied = await NR.apply({ steps: [], verify: { kind: 'file', path: '/x', size: 1, sha256: 'a'.repeat(64) } }, { do: async () => true }, { confirm: false });
  check(applied && applied.ok === false, 'الوصفة اتنفذت من غير تأكيد');
  /* تحقق فاشل: القياس بيرجع بصمة غلط → مش نجاح. */
  const rec = { steps: [{ op: 'abort_download', args: {} }], verify: { kind: 'file', path: '/x', size: 1, sha256: 'b'.repeat(64) } };
  const bad = await NR.apply(rec, { do: async () => true }, {
    confirm: true,
    trusted: { measure: async () => ({ size: 1, sha256: 'c'.repeat(64) }), readFlag: async () => '', activate: async () => true }
  });
  check(bad && bad.ok === false, 'تحقق فاشل اتحسب نجاح');
})();

/* ٥) البريدج الأصلي: قياس ونقل وحجر، ومحصور في مجلدات التطبيق. */
check(/repairMeasure\(String path\)/.test(native), 'مفيش repairMeasure');
check(/repairMove\(String from, String to\)/.test(native), 'مفيش repairMove');
check(/repairQuarantine\(String path, String id\)/.test(native), 'مفيش repairQuarantine');
check(/t\.contains\("\.\."\)/.test(native), 'البريدج مش بيرفض المسارات اللي فيها ..');
check(/getFilesDir\(\)\.getCanonicalPath\(\)/.test(native) && /getCacheDir\(\)\.getCanonicalPath\(\)/.test(native), 'البريدج مش محصور في مجلدات التطبيق');

console.log(failed ? 'FAILURES: ' + failed : 'كل التستات نجحت');
process.exit(failed ? 1 : 0);
