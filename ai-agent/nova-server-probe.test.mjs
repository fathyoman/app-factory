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
const tryReply = fn(page, 'nvServerTryReply');
if (!urlRule || !probe || !tryReply) { bad('دوال السيرفر مش موجودة'); process.exit(1); }
const both = new Function(urlRule + '\n' + probe + '\n' + tryReply + '\nreturn {probe:nvServerProbe,tryReply:nvServerTryReply};')();
const P = both.probe;
const R = both.tryReply;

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
r = await P('https://box.local/v1', '', res(429, ''));
check(r.code === 'limit' && /الحد/.test(r.message) && !/راجع عنوان/.test(r.message), '429 → الحد خلص، مش عنوان غلط');
r = await P('https://box.local/v1', '', res(500, ''));
check(r.code === 'status' && r.status === 500 && /500/.test(r.message), '500 → كود الخطأ في الرسالة');

r = await P('https://box.local/v1', '', res(200, '{"data":[{"id":"qwen3:8b"},{"id":"llama3.1:8b"}]}'));
check(r.ok === true && r.models.length === 2 && r.models[0] === 'qwen3:8b', 'قايمة data بتتقرا');
r = await P('https://box.local/v1', '', res(200, '{"models":[{"name":"mistral:7b"}]}'));
check(r.ok === true && r.models[0] === 'mistral:7b', 'شكل Ollama (models[].name) بيتقرا كمان');
r = await P('https://box.local/v1', '', res(200, '[{"id":"qwen3:8b"}]'));
check(r.ok === true && r.models[0] === 'qwen3:8b', 'قايمة array على طول بتتقرا');
r = await P('https://box.local/v1', '', res(200, '{}'));
check(r.ok === true && r.models.length === 0 && /بإيدك/.test(r.message), 'شغال من غير قايمة → إدخال يدوي');
r = await P('https://box.local/v1', '', res(200, '<html><body>Sign in to Wi-Fi</body></html>'));
check(r.code === 'notjson' && r.ok === false, 'رد ٢٠٠ مش JSON → مش سيرفر موديل: ' + r.code);
check(/مش JSON/.test(r.message), 'والرسالة بتقول إن الرد مش JSON وممكن يكون صفحة دخول شبكة');
r = await P('https://box.local/v1', '', res(200, ''));
check(r.ok === false, 'رد ٢٠٠ فاضي مابيتحسبش «شغال»');

/* ---- «جرّب رد» بينجح: بيقول كمان إنه لازم يختار «سيرفر خاص» ---- */
const tryUi = page.slice(page.indexOf('function nvServerTryReplyUI'), page.indexOf('function nvServerTryReplyUI') + 1400);
check(/سيرفر خاص/.test(tryUi) && /aiProvider/.test(tryUi), 'نجاح الرد بيقول يختار «سيرفر خاص»');

/* ---- فشل الفحص: قايمة الموديلات القديمة بتتفضى ---- */
check(/if\(!r\.ok\)\{[\s\S]{0,400}?getElementById\('customModelList'\)[\s\S]{0,60}?innerHTML=''/.test(page),
  'الفحص الفاشل بيفضّي قايمة الموديلات القديمة');

/* ---- «جرّب رد» بينجح: بيحفظ العنوان والموديل ---- */
check(/localStorage\.setItem\('customModel',String\(m\|\|''\)\.trim\(\)\)/.test(page),
  'نجاح «جرّب رد» بيحفظ اسم الموديل');
check(/if\(r\.ok\)\{[\s\S]{0,200}?localStorage\.setItem\('customUrl'/.test(page),
  'وبيحفظ العنوان كمان');

/* ---- جرّب رد: موديل تفكير بياخد الحد كله في التفكير ---- */
const chat = (body) => () => Promise.resolve({ status: 200, ok: true, text: () => Promise.resolve(body) });
r = await R('https://box.local/v1', '', 'thinker:7b', chat(JSON.stringify({ choices: [{ message: { content: '', reasoning_content: '...' }, finish_reason: 'length' }] })));
check(r.code === 'cut' && /٨ توكنز/.test(r.message), 'رد فاضي بسبب حد التوكنز → cut، والسيرفر شغال: ' + r.code);
check(!/راجع السيرفر/.test(r.message), 'ومابيقولش للمستخدم يراجع السيرفر وهو سليم');
r = await R('https://box.local/v1', '', 'qwen3:8b', chat(JSON.stringify({ choices: [{ message: { content: 'تمام' }, finish_reason: 'stop' }] })));
check(r.code === 'ok' && /تمام/.test(r.reply), 'الرد العادي لسه شغال');
check(/qwen3:8b/.test(r.message) && r.model === 'qwen3:8b', 'رسالة النجاح بتقول أنهي موديل رد');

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

/* ---- «جرّب رد»: الاتصال مش دليل إن الموديل بيرد ---- */
let seenBody = null;
let rr = await R('https://box.local/v1', 'k', 'qwen3:8b', (u, o) => { seenBody = { u: u, o: o }; return Promise.resolve({ status: 200, ok: true, text: () => Promise.resolve('{"choices":[{"message":{"content":"تمام"}}]}') }); });
check(rr.ok === true && rr.reply === 'تمام', 'رد OpenAI بيتقرا: ' + rr.message);
check(seenBody && seenBody.u === 'https://box.local/v1/chat/completions', 'الطلب بيروح على /chat/completions: ' + (seenBody && seenBody.u));
check(seenBody && /"model":"qwen3:8b"/.test(seenBody.o.body), 'اسم الموديل في الطلب');
check(seenBody && seenBody.o.headers.Authorization === 'Bearer k', 'المفتاح في الهيدر');
check(seenBody && /max_tokens":8/.test(seenBody.o.body), 'طلب صغير (٨ توكنز)');

rr = await R('https://box.local/v1', '', 'llama3', () => Promise.resolve({ status: 200, ok: true, text: () => Promise.resolve('{"response":"أهلا"}') }));
check(rr.ok === true && rr.reply === 'أهلا', 'رد Ollama (response) بيتقرا كمان');

rr = await R('https://box.local/v1', '', 'ghost:1b', () => Promise.resolve({ status: 404, ok: false, text: () => Promise.resolve('model not found') }));
check(rr.code === 'nomodel' && /ghost:1b/.test(rr.message), 'موديل مش موجود → رسالة باسم الموديل');

rr = await R('https://box.local/v1', '', 'qwen3:8b', () => Promise.resolve({ status: 401, ok: false, text: () => Promise.resolve('') }));
check(rr.code === 'auth', 'مفتاح غلط → auth');

rr = await R('https://box.local/v1', '', 'qwen3:8b', () => Promise.resolve({ status: 500, ok: false, text: () => Promise.resolve('boom happened') }));
check(rr.code === 'status' && /500/.test(rr.message) && /boom/.test(rr.message), 'كود خطأ + نص السيرفر');

rr = await R('https://box.local/v1', '', 'qwen3:8b', () => Promise.resolve({ status: 200, ok: true, text: () => Promise.resolve('{}') }));
check(rr.code === 'empty' && /فاضي/.test(rr.message), 'رد فاضي → رسالة صريحة');

rr = await R('https://box.local/v1', '', 'qwen3:8b', () => Promise.reject(new Error('Failed to fetch')));
check(rr.code === 'down', 'السيرفر واقع → down');

rr = await R('https://box.local/v1', '', '  ', () => Promise.reject(new Error('should not be called')));
check(rr.code === 'nomodel' && /اكتب اسم الموديل/.test(rr.message), 'من غير اسم موديل مفيش طلب أصلاً');

rr = await R('http://192.168.1.9:11434/v1', '', 'qwen3:8b', () => Promise.reject(new Error('should not be called')));
check(rr.code === 'url', 'http على الشبكة مرفوض زي بند أمان ٦');

check(/onclick="nvServerTryReplyUI\(\)"/.test(page), 'زرار «جرّب رد» موجود');
check(/localStorage\.setItem\('aiSrvLast'/.test(page), 'آخر نتيجة فحص بتتحفظ');
check(/function nvSrvLastPaint\(/.test(page), 'وفيه دالة بترسمها لما الإعدادات تفتح');
check(/nvSrvSave\(r\)/.test(fn(page, 'nvServerTest') || ''), 'الفحص بيحفظ نتيجته');
check(/nvSrvSave\(r\)/.test(fn(page, 'nvServerTryReplyUI') || ''), 'وتجربة الرد كمان');
check(/آخر فحص/.test(page), 'والنص بيقول «آخر فحص»');
check(/جرّب رد/.test(page), 'ومكتوب عليه بالسوري');

console.log(failures ? `FAILURES: ${failures}` : 'ALL OK');
process.exit(failures ? 1 : 0);
