/* تست قايمة الأدوات الوحيدة في برومبت الموديل المحلي.
 * التشغيل:  node ai-agent/local-prompt-one-list.test.mjs
 *
 * اللي بيتأكد منه فعليًا: إن البرومبت المختصر (nvLocalShortSys) مابيبنيش قايمة من TOOLS، وإنه
 * بيقول القايمة اللي اتطلبها في الدور بس، وإن مثال النداء أداة من نفس القايمة (ومطابقة للطلب لما
 * فيه لينك). الباني الطويل (nvLocalSys) كان بيعمل نفس الحاجة واتشال لأنه مفيش حاجة بتناديه.
 * اللي مابيتأكدش منه: سلوك الموديل نفسه.
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');

let failed = 0;
const ok = m => console.log('PASS: ' + m);
const bad = m => { failed++; console.log('FAIL: ' + m); };

function sliceBraced(startMarker) {
  const i = PAGE.indexOf(startMarker);
  if (i < 0) return '';
  let depth = 0, started = false;
  for (let p = PAGE.indexOf('{', i); p < PAGE.length; p++) {
    if (PAGE[p] === '{') { depth++; started = true; }
    else if (PAGE[p] === '}') { depth--; if (started && depth === 0) return PAGE.slice(i, p + 1); }
  }
  return '';
}

const sysSrc = sliceBraced('function nvLocalShortSys(question,names){');
if (!sysSrc) { bad('nvLocalShortSys مش موجودة'); process.exit(1); }
if (sysSrc.includes('window.TOOLS')) { bad('nvLocalShortSys لسه بيبني قايمة تانية من TOOLS'); }
else ok('nvLocalShortSys مابيقراش TOOLS — قايمة واحدة');

const exSrc = sliceBraced('function nvRouteExample(names,text){');
if (!exSrc) { bad('nvRouteExample مش موجودة'); process.exit(1); }

const sandbox = { console };
sandbox.window = sandbox;
sandbox.HIST = [];
sandbox.NV_ROUTE_ALWAYS = ['capabilities', 'selfmap', 'read_file', 'open_url'];
vm.createContext(sandbox);
vm.runInContext(sliceBraced('function nvLocalShortLead(){') + '\n' +
  sliceBraced('function nvLocalShortTools(names){') + '\n' + sysSrc + '\n' + exSrc +
  '\nthis.__x={nvLocalShortSys,nvRouteExample};', sandbox);
const { nvLocalShortSys, nvRouteExample } = sandbox.__x;

/* ---------- القايمة اللي بتوصل هي اللي اتطلبت ---------- */
const out = nvLocalShortSys('شخصية', ['recall', 'list_notes']);
if (!out.includes('recall') || !out.includes('list_notes')) { bad('القايمة اللي اتطلبت مابانتش'); }
else if (out.includes('send_whatsapp')) { bad('أداة مش في الدور بانت في البرومبت'); }
else ok('القايمة في البرومبت = قايمة الدور بس');

const none = nvLocalShortSys('شخصية');
if (/أدوات تقدر تطلبها/.test(none)) { bad('لسه بيحط قايمة من غير ما حد يطلبها'); }
else ok('من غير قايمة دور → مفيش قايمة في البرومبت');

/* ---------- مثال النداء من نفس القايمة ---------- */
if (nvRouteExample(['recall', 'open_url'], 'خش على https://github.com/fathyoman/app-factory واقراه') !== 'open_url') {
  bad('طلب فيه لينك ماخدش open_url كمثال');
} else ok('لينك في الطلب → المثال open_url');

const ex = nvRouteExample(['capabilities', 'selfmap', 'recall'], 'فكرني');
if (ex !== 'recall') { bad('المثال ماختارش أداة من الدور: ' + ex); } else ok('من غير لينك → أول أداة مش دايما معروضة');

if (nvRouteExample([], '') !== 'capabilities') { bad('قايمة فاضية مارجعتش مثال آمن'); } else ok('قايمة فاضية → capabilities');

/* ---------- الربط في الصفحة ---------- */
/* ٣١ ديسمبر: المسار المحلي بقى بيستخدم البرومبت المختصر nvLocalShortSys — والقايمة اللي
   بتوصله هي قايمة الدور، مش قايمة TOOLS. */
if (!PAGE.includes('nvLocalShortSys(text,_nvLr.names)')) { bad('نداء البرومبت المحلي مابيبعتش قايمة الدور'); }
else ok('نداء البرومبت المحلي (nvLocalShortSys) بيبعت قايمة الدور');

if (PAGE.includes('{"tool":"\'+_nvLr.names[0]+\'"')) { bad('مثال النداء لسه names[0]'); }
else if (!PAGE.includes("nvRouteExample(_nvLr.names,text)")) { bad('مثال النداء مابيستخدمش nvRouteExample'); }
else ok('مثال النداء من nvRouteExample');

if (failed) { console.log('\n' + failed + ' FAILED'); process.exit(1); }
console.log('\nكل تستات قايمة الأدوات الوحيدة عدّت');
