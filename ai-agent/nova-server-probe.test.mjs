/* سيرفر الموديل: نتيجة واضحة بدل فشل صامت.
 * اللي بيتأكد منه: كل حالة (عنوان غلط، مفتاح غلط، مسار مش موجود، كود خطأ، واقع، شغال) ليها
 * كود وجملة بالسوري، والقايمة بتتجاب من السيرفر، وhttps لسه إلزامي زي بند أمان ٦.
 * اللي مابيتأكدش منه: إن سيرفر Ollama حقيقي بيرد على /models من موبايل — ده محتاج جهاز/سيرفر.
 * التشغيل: node ai-agent/nova-server-probe.test.mjs */
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import { readFileSync } from 'node:fs';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (cond, m) => (cond ? ok(m) : bad(m));

function fn(src, name) {
  const start = src.indexOf('function ' + name + '(');
  if (start < 0) { return null; }
  const end = src.indexOf('\n}', start);
  return end < 0 ? null : src.slice(start, end + 2);
}
const urlRule = fn(page, 'nvServerUrlProblem');
const probe = fn(page, 'nvServerProbe');
if (!urlRule || !probe) { bad('دوال السيرفر مش موجودة'); process.exit(1); }
const P = new Function(urlRule + '\n' + probe + '\nreturn nvServerProbe;')();

const res = (status, body) => () => Promise.resolve({ status: status, ok: status < 400, text: () => Promise.resolve(body) });

/* ---- العنوان ---- */
let r = await P('', '');
check(r.code === 'url' && r.ok === false, 'عنوان فاضي → url: ' + r.message);
r = await P('http://192.168.1.5:11434/v1', '');
check(r.code === 'url' && /https/.test(r.message), 'http على الشبكة مرفوض زي بند أمان ٦');
r = await P('http://localhost:11434/v1', '', res(200, '{"data":[{"id":"qwen3:8b"}]}'));
check(r.ok === true, 'http على نفس الموبايل مسموح');

/* ---- الردود ---- */
r = await P('https://box.local/v1', 'k', res(401, ''));
check(r.code === 'auth' && /المفتاح/.test(r.message), '401 → المفتاح غلط');
r = await P('https://box.local/v1', '', res(403, ''));
check(r.code === 'auth', '403 → نفس الرسالة');
r = await P('https://box.local/v1', '', res(404, ''));
check(r.code === 'notopenai' && /OpenAI/.test(r.message), '404 → مسار مش موجود، والرسالة بتقول إيه المتوقع');
r = await P('https://box.local/v1', '', res(500, ''));
check(r.code === 'status' && r.status === 500 && /500/.test(r.message), '500 → كود الخطأ في الرسالة');

r = await P('https://box.local/v1', '', res(200, '{"data":[{"id":"qwen3:8b"},{"id":"llama3.1:8b"}]}'));
check(r.ok === true && r.models.length === 2 && r.models[0] === 'qwen3:8b', 'قايمة data بتتقرا');
r = await P('https://box.local/v1', '', res(200, '{"models":[{"name":"mistral:7b"}]}'));
check(r.ok === true && r.models[0] === 'mistral:7b', 'شكل Ollama (models[].name) بيتقرا كمان');
r = await P('https://box.local/v1', '', res(200, '{}'));
check(r.ok === true && r.models.length === 0 && /بإيدك/.test(r.message), 'شغال من غير قايمة → إدخال يدوي');

/* ---- واقع / مقطوع ---- */
r = await P('https://box.local/v1', '', () => Promise.reject(new Error('Failed to fetch')));
check(r.code === 'down' && /مش قادر أوصل/.test(r.message), 'فشل الشبكة → down برسالة مفهومة');
r = await P('https://box.local/v1', '', () => { throw new Error('boom'); });
check(r.code === 'down', 'لو النداء نفسه رمى، الرسالة بتفضل مفهومة');

/* ---- المسار والمفتاح ---- */
let seen = null;
await P('https://box.local/v1/chat/completions', 'secret', (u, o) => { seen = { u: u, o: o }; return Promise.resolve({ status: 200, ok: true, text: () => Promise.resolve('{}') }); });
check(seen && seen.u === 'https://box.local/v1/models', 'بيجرّب /models على أصل العنوان مش على chat/completions: ' + (seen && seen.u));
check(seen && seen.o.headers.Authorization === 'Bearer secret', 'المفتاح بيتبعت في الهيدر');
let seen2 = null;
await P('https://box.local/v1', '', (u, o) => { seen2 = o; return Promise.resolve({ status: 200, ok: true, text: () => Promise.resolve('{}') }); });
check(seen2 && !seen2.headers.Authorization, 'من غير مفتاح مفيش هيدر');

/* ---- الواجهة ---- */
check(/onclick="nvServerTest\(\)"/.test(page), 'زرار «اختبر اتصال السيرفر» موجود');
check(/id="nvSrvOut"/.test(page) && (page.match(/id="nvSrvOut"/g) || []).length === 1, 'مكان النتيجة موجود مرة واحدة');
check(/id="customModelList"/.test(page) && /list="customModelList"/.test(page), 'قايمة الموديلات مربوطة بالخانة');
check(/nvServerProbe\(u,k\)/.test(fn(page, 'nvServerTest') || ''), 'الزرار بينده على الفحص');
check(/localStorage\.setItem\('customModel'/.test(fn(page, 'nvServerTest') || ''), 'المختار بيتحفظ');
check(/سيرفر خاص/.test(fn(page, 'nvServerTest') || ''), 'لما ينجح بيقول له يختار «سيرفر خاص» كمزوّد');
check(/aiProvider/.test(fn(page, 'nvServerTest') || ''), 'وبيشوف المزوّد الحالي قبل ما يقولها');

console.log(failures ? `FAILURES: ${failures}` : 'ALL OK');
process.exit(failures ? 1 : 0);
