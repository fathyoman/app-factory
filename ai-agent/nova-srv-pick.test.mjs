/* اختيار الموديل من قايمة السيرفر: أول موديل محادثة، مش أول واحد في القايمة.
 * التشغيل: node ai-agent/nova-srv-pick.test.mjs */
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

function fn(src, name) {
  const start = src.indexOf('function ' + name + '(');
  if (start < 0) { return null; }
  const end = src.indexOf('\n}', start);
  return end < 0 ? null : src.slice(start, end + 2);
}
const listLine = /var NV_NONCHAT=\[[^\]]*\];/.exec(page);
check(!!listLine, 'قايمة الموديلات اللي مش محادثة موجودة');
const api = new Function((listLine ? listLine[0] : '') + '\n' + fn(page, 'nvSrvIsChatModel') + '\n' + fn(page, 'nvSrvPickModel') +
  '\nreturn {pick:nvSrvPickModel,isChat:nvSrvIsChatModel};')();

check(api.pick(['nomic-embed-text', 'qwen3:8b']) === 'qwen3:8b', 'بيتخطى موديل embedding ويختار موديل محادثة');
check(api.pick(['bge-m3', 'llama3.1:8b']) === 'llama3.1:8b', 'bge كمان بيتخطى');
check(api.pick(['nomic-embed-text', 'bge-m3']) === '', 'لو كله embedding مابيختارش حاجة ويسيبها للمستخدم');
check(api.pick([]) === '', 'قايمة فاضية → مفيش اختيار');
check(api.pick(['qwen3:8b']) === 'qwen3:8b', 'موديل واحد محادثة → هو');
check(api.isChat('text-embedding-3-small') === false, 'openai embedding معروف');
check(api.isChat('gpt-oss-120b') === true, 'موديل محادثة عادي');

check(/nvSrvPickModel\(r\.models\)/.test(page), 'الشاشة بتستخدم الاختيار الجديد');
check(!/mIn\.value=r\.models\[0\]/.test(page), 'ومابقتش تاخد أول واحد في القايمة');

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
