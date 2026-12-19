/* «وقف» في التحكم في الموبايل: لازم يفتح القفل حتى لو الطبقة الأصلية ماردّتش.
 * اللي مابيتأكدش منه: سلوك الخدمة الأصلية نفسها — ده محتاج جهاز.
 * التشغيل: node ai-agent/nova-agent-stop.test.mjs */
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
const body = fn(page, 'agStop');
check(!!body, 'agStop موجودة');
check(/AG\.on=false/.test(body || ''), '«وقف» بيفتح قفل المهمة');
check(/DG\.add\('agent','stop'\)/.test(body || ''), 'وبيسجّل الوقفة في التشخيص');
check(/Android\.agentStop/.test(body || ''), 'وبيبلغ الطبقة الأصلية تقف');

/* سلوكيًا: قفل مفتوح + جسر بيرمي استثناء → القفل بيتفتح برضه */
const sandbox = { AG: { on: true }, dg: [], note: '' };
const run = new Function('window', 'Android', 'AG', 'DG', 'agNote', body + '\nreturn agStop;');
const stop = run({}, { agentStop: () => { throw new Error('dead'); } }, sandbox.AG,
  { add: (k, v) => sandbox.dg.push(k + ':' + v) }, (t) => { sandbox.note = t; });
stop();
check(sandbox.AG.on === false, 'لو الجسر رمى استثناء القفل بيتفتح');
check(sandbox.note === 'وقفت.', 'والمستخدم بيشوف «وقفت.»');
check(sandbox.dg.length === 1, 'وسطر تشخيص واحد: ' + JSON.stringify(sandbox.dg));

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
