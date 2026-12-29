/* «تعرفي تتحكمي في الموبايل؟» لازم تتجاوب من سجل القدرات الحقيقي.
 *
 * المشكلة اللي التست ده بيقفلها: على 1323 نوفا قالت «صلاحيات Shizuku مش مربوطة بكود برمجي
 * جاهز، فهنحتاج نعتمد على الإذن العادي» — وهي عندها جسر تصحيح لاسلكي و٣٩ قدرة في السجل.
 * المعرفة كانت غلط مش الكود، فالعلاج إن السجل يدخل البرومبت، وإن أي كلام عن القدرات
 * يبدأ منه.
 *
 *   node ai-agent/capability-answer.test.mjs
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failures++; console.log('FAIL: ' + m); } };

function sliceFn(name) {
  const at = page.indexOf('function ' + name + '(');
  if (at < 0) { throw new Error('no function ' + name); }
  let i = page.indexOf('{', at);
  let depth = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return page.slice(at, i);
}

function run(registry) {
  const code = ['var __capRegCache={ts:0,data:null};', sliceFn('nvB'), sliceFn('capRegistry'), sliceFn('capRegistryLine')].join('\n');
  const android = registry === null ? {} : { capabilitiesJson: () => JSON.stringify(registry) };
  const box = { window: { Android: android }, Android: android, console, Date };
  vm.createContext(box);
  vm.runInContext(code, box);
  return vm.runInContext('capRegistryLine()', box);
}

const ready = {
  capabilities: [
    { id: 'grant_permission', title: 'منح صلاحية لتطبيق', need: 'shell', state: 'ready', step: '' },
    { id: 'uninstall_app', title: 'شيل تطبيق', need: 'shell', state: 'ready', step: '' },
    { id: 'read_screen', title: 'قراءة الشاشة', need: 'accessibility', state: 'ready', step: '' },
    { id: 'wifi_passwords', title: 'باسوردات الواي فاي', need: 'root', state: 'needs_root', step: 'محتاج روت' }
  ],
  summary: { ready: 3, needs_root: 1 },
  transports: { wireless_debugging: { paired: true, connected: true }, shizuku: { ready: true }, root: { ready: false }, accessibility: { enabled: true } }
};

const unpaired = {
  capabilities: [
    { id: 'grant_permission', title: 'منح صلاحية لتطبيق', need: 'shell', state: 'needs_setup', step: 'شغّل التصحيح اللاسلكي واربط الجهاز' },
    { id: 'read_screen', title: 'قراءة الشاشة', need: 'accessibility', state: 'needs_setup', step: 'شغّل خدمة الوصول' }
  ],
  summary: { needs_setup: 2 },
  transports: { wireless_debugging: { paired: false, connected: false }, shizuku: { ready: false }, root: { ready: false }, accessibility: { enabled: false } }
};

const shizukuOnly = {
  capabilities: [
    { id: 'grant_permission', title: 'منح صلاحية لتطبيق', need: 'shell', state: 'ready', step: '' }
  ],
  summary: { ready: 1 },
  transports: { wireless_debugging: { paired: false, connected: false }, shizuku: { ready: true }, root: { ready: false }, accessibility: { enabled: false } }
};

const rootOnly = {
  capabilities: [
    { id: 'grant_permission', title: 'منح صلاحية لتطبيق', need: 'shell', state: 'ready', step: '' }
  ],
  summary: { ready: 1 },
  transports: { wireless_debugging: { paired: false, connected: false }, shizuku: { ready: false }, root: { ready: true }, accessibility: { enabled: false } }
};

/* ---- ١) الجسر شغال: السطر بيقول كده، ومش بيقول «مش مربوطة» ---- */
const lineReady = run(ready);
check(/جسر التصحيح اللاسلكي متصل/.test(lineReady), 'لما التصحيح اللاسلكي متصل، السطر بيقول الحقيقة');
check(/2 قدرة من 2 شغالة/.test(lineReady), 'وبيقول كام قدرة شل شغالة من كام');
check(/شغالة: 3 من 4/.test(lineReady), 'وبيقول الإجمالي الحقيقي من السجل');
check(!/مش مربوطة/.test(lineReady), 'ومابيقولش «مش مربوطة»');
check(/Shizuku متاح كاحتياطي/.test(lineReady), 'وShizuku متوصف كبوابة احتياطية لما التصحيح اللاسلكي متصل');
check(/التصحيح اللاسلكي متصل/.test(lineReady), 'وجسر التصحيح يتوصف حسب حالته الفعلية');

/* ---- ٢) الجسر مش موصول: بيقول السبب والخطوة، مش «مش موجودة» ---- */
const lineOff = run(unpaired);
check(/مفيش جسر شل متصل/.test(lineOff), 'لما مفيش ناقل شل متصل، السطر بيقول كده صريح');
check(/شغّل التصحيح اللاسلكي/.test(lineOff), 'وبيقول الخطوة اللي تتحل بيها');
check(!/مش موجودة/.test(lineOff), 'ومابيقولش إن القدرة مش موجودة');

/* ---- ٣) READY عبر Shizuku أو root لا يتسمّى تصحيحًا لاسلكيًا ---- */
const lineShizuku = run(shizukuOnly);
check(/Shizuku هو الجسر المتاح الآن/.test(lineShizuku), 'لو Shizuku هو الناقل، يتسمّى باسمه كناقل نشط');
check(!/جسر التصحيح اللاسلكي متصل/.test(lineShizuku), 'Shizuku لا يتسجّل كأنه تصحيح لاسلكي');
const lineRoot = run(rootOnly);
check(/الروت هو الجسر المتاح الآن/.test(lineRoot), 'لو الروت هو الناقل، يتسمّى باسمه كناقل نشط');
check(!/جسر التصحيح اللاسلكي متصل/.test(lineRoot), 'الروت لا يتسجّل كأنه تصحيح لاسلكي');

/* ---- ٤) مفيش سجل (نسخة قديمة): مفيش تخمين ---- */
const lineNone = run(null);
check(lineNone === '', 'من غير سجل، مفيش سطر مخترع — البرومبت بيفضل زي ما هو');

/* ---- ٥) سجل قديم من غير transports: حكم واحد بدل حكمين متضادين ---- */
const noTransports = {
  capabilities: [
    { id: 'grant_permission', title: 'منح صلاحية لتطبيق', need: 'shell', state: 'ready', step: '' }
  ],
  summary: { ready: 1 }
};
const lineNoTr = run(noTransports);
check(/الناقل مش معروف/.test(lineNoTr), 'من غير transports السطر بيقول إن الناقل مش معروف');
check(!/مفيش جسر شل متصل/.test(lineNoTr), 'ومايقولش «مفيش جسر» وهو شايف قدرة شل شغالة');
check(!/البوابات/.test(lineNoTr), 'ومايعطيش حكم بوابات تاني من غير دليل');
check(/1 قدرة من 1 شغالة/.test(lineNoTr), 'وبيقول عدد القدرات الشغالة الحقيقي');

/* ---- ٤) التوصيل نفسه: السجل داخل البرومبت والتشخيص ---- */
const lead = sliceFn('personaLead');
check(/capRegistryLine\(\)/.test(lead), 'personaLead بيقرا سطر السجل');
check(/قاعدة القدرات/.test(lead), 'وفيه قاعدة صريحة عن الكلام في القدرات');
check(/ماتقولش «مش موجود» ولا «مش مربوطة»/.test(lead), 'والقاعدة بتمنع الرد الغلط اللي فتحي سمعه');
const status = sliceFn('capStatus');
check(/capRegistryLine\(\)/.test(status), 'capStatus (أداة capabilities والتشخيص) بيقرا السجل مش بيخمّن');

console.log(failures ? 'FAILURES: ' + failures : 'كل التستات نجحت');
process.exit(failures ? 1 : 0);
