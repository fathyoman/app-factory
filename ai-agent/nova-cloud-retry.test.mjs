/* أخطاء المزوّد على الصورة: المؤقت بيتعاد، الدايم لأ، والإلغاء بيقطع، ومفيش JSON خام.
 *
 * عيب ٢٧ ديسمبر (فتحي): ضغط «أرسلها للموديل» فرجع 503، والتطبيق عرض جسم الخطأ الخام
 * {"error":{"code":503,...}} في فقاعة الشات. اللي بيتقاس هنا:
 *  ١) 503 مرتين وبعدين نجاح → المستخدم بيشوف الرد، مش الخطأ.
 *  ٢) 503 على طول → رسالة عربية + زرار «جرّب تاني» (٤ محاولات: واحدة + ٣ إعادات).
 *  ٣) 400 → محاولة واحدة، مفيش إعادة.
 *  ٤) إلغاء المستخدم في نص الانتظار → مفيش محاولة جديدة.
 *  ٥) صفر JSON خام في أي رسالة خطأ.
 *
 * Run: node --test ai-agent/nova-cloud-retry.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function slice(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, name + ' مش موجودة في الصفحة');
  const isAsync = page.slice(Math.max(0, at - 6), at) === 'async ';
  let i = page.indexOf('{', at), depth = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return (isAsync ? 'async ' : '') + page.slice(at, i);
}

function box() {
  const calls = [];
  const ctx = {
    console, JSON, Math, Date, String, Number, isFinite, Promise, RegExp, Array, Object,
    setTimeout: (fn) => { fn(); return 0; },   /* الانتظار بيتشال: التست بيقيس المحاولات مش الثواني */
    DG: { add: () => {} },
    gkey: () => 'k',
    GMODELS: ['gemini-flash-latest'], gmIdx: 0,
    NV_RETRY_WAITS: [1000, 3000, 7000], NV_RETRY_CAP_MS: 15000,
    fetch: (url, opts) => { calls.push(opts); return ctx.__next(calls.length); },
    __next: () => { throw new Error('no response queued'); },
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  vm.runInContext([
    slice('nvErrKind'), slice('nvErrArabic'), slice('nvNoRaw'),
    slice('nvHttpTransient'), slice('nvRetryWait'), slice('nvImageInstruction'),
    /* النوع بقى بيتحدد من البايتس جوه describeImage، فالدالة دي لازم تكون في نفس الصندوق. */
    slice('nvSniffMime'), slice('describeImage'),
  ].join('\n'), ctx);
  return { ctx, calls };
}
const ok200 = () => ({
  ok: true, status: 200,
  json: async () => ({ candidates: [{ content: { parts: [{ text: 'دي لقطة شاشة فيها قايمة إعدادات.' }] } }] }),
  text: async () => '',
});
const err = (status, body) => ({ ok: false, status, json: async () => ({}), text: async () => body });

test('٥٠٣ مرتين وبعدين نجاح: المستخدم بيشوف الرد مش الخطأ', async () => {
  const b = box();
  const q = [err(503, '{"error":{"code":503,"message":"high demand"}}'), err(503, '{"error":{"code":503}}'), ok200()];
  b.ctx.__next = () => q.shift();
  const dr = await b.ctx.describeImage('AAAA', '', 'image/jpeg');
  assert.equal(dr.ok, true, JSON.stringify(dr));
  assert.match(dr.text, /لقطة شاشة/);
  assert.equal(b.calls.length, 3, 'المحاولات: ' + b.calls.length);
});

test('٥٠٣ على طول: ٤ محاولات (واحدة + ٣ إعادات) ورسالة عربية', async () => {
  const b = box();
  b.ctx.__next = () => err(503, '{"error":{"code":503,"message":"This model is currently experiencing high demand."}}');
  const dr = await b.ctx.describeImage('AAAA', '', 'image/jpeg');
  assert.equal(dr.ok, false);
  assert.equal(dr.kind, 'busy');
  assert.equal(b.calls.length, 4, 'عدد المحاولات: ' + b.calls.length);
  assert.equal(dr.err, 'جوجل مشغولة دلوقتي والضغط عالي. جرّب تاني بعد شوية.');
  assert.ok(!dr.err.includes('{'), 'JSON خام في رسالة الخطأ');
});

test('٤٠٠ خطأ دايم: محاولة واحدة بس، مفيش إعادة', async () => {
  const b = box();
  b.ctx.__next = () => err(400, '{"error":{"code":400,"message":"API key not valid"}}');
  const dr = await b.ctx.describeImage('AAAA', '', 'image/jpeg');
  assert.equal(dr.ok, false);
  assert.equal(b.calls.length, 1, 'إعادة محاولة على خطأ دايم: ' + b.calls.length);
});

test('٤٢٩: بيتعاد وبعدها رسالة الحد', async () => {
  const b = box();
  b.ctx.__next = () => err(429, '{"error":{"code":429,"message":"quota"}}');
  const dr = await b.ctx.describeImage('AAAA', '', 'image/jpeg');
  assert.equal(dr.kind, 'quota');
  assert.equal(dr.err, 'وصلت لحد الاستخدام دلوقتي. استنى شوية وجرّب تاني.');
  assert.equal(b.calls.length, 4);
});

test('الإلغاء في نص الانتظار بيقطع: مفيش محاولة جديدة', async () => {
  const b = box();
  b.ctx.__next = () => err(503, '{"error":{"code":503}}');
  b.ctx.nvImgAbortNow = () => b.calls.length >= 1;   /* المستخدم لغى بعد أول محاولة */
  const dr = await b.ctx.describeImage('AAAA', '', 'image/jpeg');
  assert.equal(dr.kind, 'aborted');
  assert.equal(b.calls.length, 1, 'بدأت محاولة بعد الإلغاء: ' + b.calls.length);
});

test('خطأ الشبكة بيتعاد، وبعده رسالة النت', async () => {
  const b = box();
  b.ctx.__next = () => { throw new Error('Failed to fetch'); };
  const dr = await b.ctx.describeImage('AAAA', '', 'image/jpeg');
  assert.equal(dr.kind, 'network');
  assert.equal(dr.err, 'النت قطع. اتأكد من الاتصال وجرّب تاني.');
  assert.equal(b.calls.length, 4);
});

test('مفيش JSON خام في أي مسار خطأ', () => {
  const b = box();
  const raw = '{"error":{"code":503,"message":"This model is currently experiencing high demand."}}';
  assert.equal(b.ctx.nvNoRaw(raw), 'الطلب ما كملش. جرّب تاني.');
  assert.equal(b.ctx.nvNoRaw('[{"x":1}]'), 'الطلب ما كملش. جرّب تاني.');
  assert.equal(b.ctx.nvNoRaw('Gemini 503 high demand'), 'الطلب ما كملش. جرّب تاني.', 'إنجليزي من المزود ما بيوصلش');
  assert.equal(b.ctx.nvNoRaw('النت قطع. اتأكد من الاتصال وجرّب تاني.'), 'النت قطع. اتأكد من الاتصال وجرّب تاني.');
});

test('nvErrLine بيمرّر الرسالة على الحاجز: مفيش قوس في الفقاعة', () => {
  assert.match(page, /t=nvNoRaw\(t\);/, 'nvErrLine مش بيمرّر النص على الحاجز');
});

test('زرار «جرّب تاني» موجود وبيعيد نفس الصورة بنفس النص', () => {
  const retry = slice('nvImgRetry');
  assert.match(retry, /pendingAttach=\{name:L\.name,image:L\.image,mime:L\.mime\}/, 'الزرار مش بيرجّع الصورة');
  /* بعد فشل شبكي، الصورة نفسها اتوافق عليها خلاص: الزرار مابيسألش تاني.
     أما لو الحالة جهزته عشان تسأل (رد بقايمة قدرات)، بيسأل — والعلم بيتصفّر بعدها. */
  assert.match(retry, /NV_IMG_APPROVE=NV_IMG_ASK\?'':nvImgFp\(pendingAttach\)/, 'الزرار مش بيمرّر الموافقة');
  assert.match(retry, /window\.__nvSendText=L\.text/, 'الزرار مش بيرجّع السؤال');
  const bubble = slice('nvImgRetryBubble');
  assert.match(bubble, /جرّب تاني/);
  assert.match(page, /nvImgRetryBubble\(thinking,/, 'الزرار مش بيتحط في فقاعة الفشل');
});

test('رفض المستخدم للإرسال بيقول «مقدرتش أقرا الصورة» مش قايمة قدرات', () => {
  const at = page.indexOf('if(!_goCloud){');
  assert.ok(at > 0, 'فرع الرفض مش موجود');
  const line = page.slice(at, page.indexOf('\n', at));
  assert.match(line, /مقدرتش أقرا الصورة محليًا/);
  assert.ok(!/قدرات|بناء التطبيقات/.test(line), 'الرفض بيرد بقايمة قدرات');
});
