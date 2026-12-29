/* الحزمة بتنزل ١٠٠٪ وماتتطبقش: حلقة قراءة التنزيل كانت بتستنى إشارة done من الشبكة للأبد.
 * فتحي ٢٩ ديسمبر: الشاشة وقفت على «١٠٠٪ (٧٥٨ من ٧٥٨ كيلو)» ومفيش خطأ ومفيش تطبيق.
 * التشغيل: node ai-agent/ota-download-stall.test.mjs */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');

let failed = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failed++; console.log('FAIL: ' + m); };

const at = PAGE.indexOf('var rdr=rz.body.getReader()');
if (at < 0) { bad('حلقة التنزيل مش موجودة في الصفحة'); process.exit(1); }
const loop = PAGE.slice(at, at + 1400);

if (/if\(total>0&&gotb>=total\)\{break;\}/.test(loop)) ok('الحلقة بتخرج لما البايتات توصل للحجم المعلن');
else bad('الحلقة لسه بتستنى done بعد ما البايتات تخلص');

if (/__nvStall/.test(loop) && /25000/.test(loop)) ok('فيه مهلة ٢٥ ثانية لأي شريحة بتتأخر');
else bad('مفيش مهلة على الشريحة');

if (/التنزيل وقف عند/.test(loop)) ok('الرسالة بتقول وقف عند كام كيلو من كام');
else bad('مفيش رسالة بتقول وقف فين');

if (/rdr\.cancel\(\)/.test(loop)) ok('القارئ بيتلغي قبل ما نرمي');
else bad('القارئ مش بيتلغي');

for (const [re, name] of [[/nvShaHex\(zbuf\)/, 'فحص البصمة'], [/nvUnzipFirst\(zbuf\)/, 'فك الضغط'], [/nvIdbPut\(html/, 'التخزين']]) {
  if (re.test(PAGE)) ok(name + ' لسه في المسار');
  else bad(name + ' اختفى من المسار');
}

console.log(failed ? ('FAILURES: ' + failed) : 'ALL OK');
process.exit(failed ? 1 : 0);
