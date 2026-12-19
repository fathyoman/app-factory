/* تستات عنوان السيرفر الخاص (بند الأمان 6: الشبكة المحلية).
 * القاعدة: https هو الأساس. http مسموح بس للـloopback (نفس الموبايل أو المحاكي)،
 * وأي عنوان تاني بالـhttp بيترفض قبل ما يتبعت أي حاجة مكشوفة على الشبكة.
 * اللي مابيتأكدش منه: إن أندرويد نفسه بيمنع الـcleartext على جهاز حقيقي — ده بيتأكد من
 * network_security_config.xml بالتحليل، ومنع الاتصال الفعلي محتاج جهاز.
 * التشغيل: node ai-agent/nova-server-url.test.mjs */
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const repo = join(here, '..');
const page = readFileSync(join(here, 'index.html'), 'utf8');
const nsc = readFileSync(join(repo, 'app/src/main/res/xml/network_security_config.xml'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };

function fn(src, name) {
  const start = src.indexOf('function ' + name + '(');
  if (start < 0) { return null; }
  const end = src.indexOf('\n}', start);
  return end < 0 ? null : src.slice(start, end + 2);
}

const src = fn(page, 'nvServerUrlProblem');
if (!src) {
  bad('nvServerUrlProblem مش موجودة في الصفحة');
  process.exit(1);
}
const problem = new Function(src + '\nreturn nvServerUrlProblem;')();

const accepts = (u) => problem(u) === '';
const rejects = (u) => problem(u) !== '';

/* ---- https مقبول في كل الأشكال ---- */
ok('https://192.168.1.5:11434/v1 مقبول: ' + accepts('https://192.168.1.5:11434/v1'));
ok('https://server.example.com/v1 مقبول: ' + accepts('https://server.example.com/v1'));
ok('HTTPS بحروف كبيرة مقبول: ' + accepts('HTTPS://Server.Example.com/v1'));
ok('مسافات حوالين العنوان بتتشال: ' + accepts('  https://box.local/v1  '));

/* ---- http مسموح بس للـloopback ---- */
ok('http://localhost:11434/v1 مقبول: ' + accepts('http://localhost:11434/v1'));
ok('http://127.0.0.1:11434 مقبول: ' + accepts('http://127.0.0.1:11434'));
ok('http://10.0.2.2:11434/v1 (المحاكي) مقبول: ' + accepts('http://10.0.2.2:11434/v1'));
ok('http://LOCALHOST مقبول (حالة الأحرف مش مهمة): ' + accepts('http://LOCALHOST:8080'));

/* ---- http على الشبكة المحلية أو الإنترنت مرفوض ---- */
ok('http://192.168.1.5:11434/v1 مرفوض', rejects('http://192.168.1.5:11434/v1'));
ok('http://192.168.0.20:8080 مرفوض', rejects('http://192.168.0.20:8080'));
ok('http://10.0.0.7:11434 مرفوض (شبكة محلية تانية)', rejects('http://10.0.0.7:11434'));
ok('http://myserver.local/v1 مرفوض', rejects('http://myserver.local/v1'));
ok('http://example.com/v1 مرفوض', rejects('http://example.com/v1'));
ok('رسالة الرفض بتقول https صريحة: ' + /https/i.test(problem('http://192.168.1.5:11434/v1')));

/* ---- فاضي أو من غير بروتوكول ---- */
ok('فاضي مرفوض', rejects(''));
ok('مسافات بس مرفوض', rejects('   '));
ok('null مرفوض', rejects(null));
ok('undefined مرفوض', rejects(undefined));
ok('عنوان من غير بروتوكول مرفوض: ' + problem('192.168.1.5:11434'));
ok('بدون بروتوكول رسالة مختلفة: ' + (problem('192.168.1.5:11434') !== problem('http://192.168.1.5:11434')));

/* ---- الصفحة نفسها: usable() بتستخدم القاعدة، والـplaceholder مش http لشبكة ---- */
const usableSrc = fn(page, 'usable');
if (!usableSrc) {
  bad('usable() مش موجودة');
} else if (!/nvServerUrlProblem\s*\(\s*localStorage\.getItem\('customUrl'\)/.test(usableSrc)) {
  bad('usable() لسه بتقبل أي حاجة بتبدأ بـhttp');
} else {
  ok('usable() للسيرفر الخاص بتمر على nvServerUrlProblem');
}
const ph = /id="customUrl" placeholder="([^"]*)"/.exec(page);
if (!ph) {
  bad('خانة customUrl مش موجودة');
} else if (/^https:\/\//.test(ph[1])) {
  ok('الـplaceholder بيوري https: ' + ph[1]);
} else {
  bad('الـplaceholder لسه بيوري http: ' + ph[1]);
}

/* ---- ملف سياسة الشبكة في أندرويد ---- */
ok('base-config بيمنع الـcleartext', /<base-config cleartextTrafficPermitted="false">/.test(nsc));
ok('الـloopback مسموح صريح', /<domain includeSubdomains="false">localhost<\/domain>/.test(nsc) && /<domain includeSubdomains="false">127\.0\.0\.1<\/domain>/.test(nsc));
ok('عنوان المحاكي 10.0.2.2 مسموح', /<domain includeSubdomains="false">10\.0\.2\.2<\/domain>/.test(nsc));
ok('مفيش نطاقات شبكة محلية (192.168.*) في الملف', !/192\.168\./.test(nsc));

console.log(failures ? `FAILURES: ${failures}` : 'ALL OK');
process.exit(failures ? 1 : 0);
