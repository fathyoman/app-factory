/* قايمة الموديلات من ملف: التحقق قبل التطبيق، والرجوع للكود لو الملف غلط.
 *
 * اللي بيتأكد منه هنا: الملف السليم بيتطبق، وأي شكل غلط (ناقص، مش JSON، صيغة غلط، مزود أو موديل
 * مش معروف، فاضي) بيترمي كله والتطبيق بيفضل زي ما هو، والموديل المثبّت اللي اتشال بيرجع للافتراضي
 * **ومعاه رسالة** بدل ما يتبدّل في السكات.
 *
 * اللي ما بيتأكدش منه: إن الملف اللي بينزل من النت هو فعلًا بتاعنا — ده محتاج توقيع، وده شغل تاني.
 *
 * التشغيل: node --test ai-agent/models.test.mjs
 */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const src = readFileSync(new URL('./nova-models.js', import.meta.url), 'utf8');
const bundled = JSON.parse(readFileSync(new URL('./models.json', import.meta.url), 'utf8'));
new Function('globalThis', src)(globalThis);
const M = globalThis.NovaModels;

/* الكتالوج اللي التطبيق عارفه في اللحظة دي: موديلات جوجل اللي الخدمة رجّعتها، والموديل اللي
   المستخدم حاطه لكل مزود تاني، ودرجات دماغ الموبايل. */
const CTX = {
  catalog: {
    gemini: ['gemini-flash-latest', 'gemini-2.5-flash', 'gemini-2.5-flash-lite'],
    groq: ['openai/gpt-oss-120b'],
    openrouter: ['google/gemma-4-31b-it:free'],
    custom: ['qwen3:8b'],
    local: ['0.6b', '1.7b'],
    pollinations: ['openai']
  }
};

const file = (o) => JSON.stringify(o);
const apply = (doc, state) => M.apply(doc, CTX, state || { pin: '', mode: 'auto' });

test('الملف اللي في التطبيق نفسه سليم وبيتطبق', () => {
  const r = apply(bundled, { pin: '', mode: 'auto' });
  assert.equal(r.applied, true, r.reason);
  assert.equal(r.value.def.provider, 'gemini');
  assert.equal(r.value.def.model, 'gemini-flash-latest');
  assert.equal(r.mode, 'auto');
});

test('ملف سليم بيغيّر الافتراضي والوضع', () => {
  const r = apply({
    schema: 1,
    mode: 'single',
    default: { provider: 'gemini', model: 'gemini-2.5-flash' },
    providers: { gemini: ['gemini-2.5-flash', 'gemini-2.5-flash-lite'] }
  });
  assert.equal(r.applied, true, r.reason);
  assert.equal(r.mode, 'single');
  assert.deepEqual(r.value.providers.gemini, ['gemini-2.5-flash', 'gemini-2.5-flash-lite']);
  /* الافتراضي مش تثبيت: اللي مش مثبّت حاجة ياخد الافتراضي الجديد، واللي مثبّت يفضل مثبّت. */
  assert.equal(r.pin, '');
  assert.equal(r.value.def.model, 'gemini-2.5-flash');
});

test('ملف ناقص (مفيش حاجة خالص) بيترمي والتطبيق زي ما هو', () => {
  for (const doc of [null, undefined]) {
    const r = apply(doc, { pin: 'gemini:gemini-flash-latest', mode: 'auto' });
    assert.equal(r.applied, false);
    assert.equal(r.pin, 'gemini:gemini-flash-latest', 'الحالة اتغيّرت والملف مرفوض');
  }
});

test('ملف فاضي أو بصيغة غلط بيترمي كله', () => {
  const bad = [
    '',
    '   ',
    'not json at all',
    '{',
    '[]',
    '"نص"',
    '42',
    file({}),                       // مفيش schema
    file({ schema: 2 }),            // صيغة تانية
    file({ schema: '1' }),
    file({ schema: 1, surprise: true }) // مفتاح مش معروف
  ];
  for (const t of bad) {
    const r = M.fromText(t, CTX, { pin: 'groq', mode: 'auto' });
    assert.equal(r.applied, false, 'اتطبق وهو غلط: ' + String(t).slice(0, 40));
    assert.equal(r.pin, 'groq');
    assert.equal(r.mode, 'auto');
  }
});

test('مزود مش معروف أو موديل بره الكتالوج بيترمي كله', () => {
  const cases = [
    { schema: 1, providers: { anthropic: ['claude-3'] } },
    { schema: 1, providers: { gemini: ['gemini-9-ultra'] } },
    { schema: 1, default: { provider: 'gemini', model: 'gpt-4o' } },
    { schema: 1, default: { provider: 'anthropic', model: 'claude-3' } },
    { schema: 1, providers: { gemini: [123] } },
    { schema: 1, providers: { gemini: 'gemini-2.5-flash' } },
    { schema: 1, mode: 'turbo' }
  ];
  for (const doc of cases) {
    const r = apply(doc, { pin: 'gemini:gemini-flash-latest', mode: 'auto' });
    assert.equal(r.applied, false, 'اتطبق وهو غلط: ' + JSON.stringify(doc));
    assert.ok(r.reason.length > 3, 'مفيش سبب مقروء للرفض');
  }
});

test('الموديل المثبّت اللي اتشال: يرجع للافتراضي ويقول', () => {
  const r = apply({
    schema: 1,
    default: { provider: 'gemini', model: 'gemini-2.5-flash' },
    providers: { gemini: ['gemini-2.5-flash'] }
  }, { pin: 'gemini:gemini-2.5-flash-lite', mode: 'auto' });
  assert.equal(r.applied, true, r.reason);
  assert.equal(r.droppedPin, 'gemini:gemini-2.5-flash-lite');
  assert.equal(r.pin, 'gemini:gemini-2.5-flash');
  assert.match(r.message, /اتشال/, 'مفيش رسالة للمستخدم: ' + r.message);
});

test('الموديل المثبّت اللي لسه موجود بيفضل زي ما هو', () => {
  const r = apply({
    schema: 1,
    default: { provider: 'gemini', model: 'gemini-flash-latest' },
    providers: { gemini: ['gemini-flash-latest', 'gemini-2.5-flash'] }
  }, { pin: 'gemini:gemini-2.5-flash', mode: 'auto' });
  assert.equal(r.applied, true, r.reason);
  assert.equal(r.droppedPin, '');
  assert.equal(r.pin, 'gemini:gemini-2.5-flash');
  assert.equal(r.message, '');
});

test('ملف الصيغة الصح من غير أي اختيار = مفيش تغيير', () => {
  const r = apply({ schema: 1 }, { pin: 'groq', mode: 'single' });
  assert.equal(r.applied, true, r.reason);
  assert.equal(r.pin, 'groq');
  assert.equal(r.mode, 'single');
  assert.equal(r.droppedPin, '');
});

test('أسماء العرض: HTML أو اسم طويل بيترمي الملف كله', () => {
  assert.equal(apply({ schema: 1, labels: { 'gemini-2.5-flash': '<b>خبيث</b>' } }).applied, false);
  assert.equal(apply({ schema: 1, labels: { 'gemini-2.5-flash': 'x'.repeat(41) } }).applied, false);
  const ok = apply({ schema: 1, labels: { 'gemini-2.5-flash': 'جيميناي ٢.٥ فلاش' } });
  assert.equal(ok.applied, true, ok.reason);
  assert.equal(ok.value.labels['gemini-2.5-flash'], 'جيميناي ٢.٥ فلاش');
});

test('الملف ما يقدرش يضيف مزود ولا موديل مش موجود في الكود', () => {
  /* ده الاختبار اللي بيقفل الباب اللي فتحي خاف منه: توجيه التطبيق لمكان جديد من بره. */
  assert.equal(apply({ schema: 1, providers: { mine: ['my-model'] } }).applied, false);
  assert.equal(apply({ schema: 1, default: { provider: 'custom', model: 'llama-9-900b' } }).applied, false);
  const known = apply({ schema: 1, default: { provider: 'custom', model: 'qwen3:8b' } });
  assert.equal(known.applied, true, known.reason);
});

test('الصفحة بتحمّل الملف من غير ما تقدر تمنع الإقلاع', () => {
  const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  assert.match(page, /<script src="nova-models\.js"><\/script>/, 'the models module is not loaded');
  assert.match(page, /function nvModelsBoot\(\)/, 'the page never reads models.json');
  assert.match(page, /try\{nvModelsBoot\(\);\}catch\(e\)\{\}/, 'the boot call is not guarded: a bad file could stop the app');
  const at = page.indexOf('function nvModelsApplyText');
  const body = page.slice(at, page.indexOf('\nfunction nvModelsBoot', at));
  assert.match(body, /try\{r=NovaModels\.apply\(/, 'the apply call is not guarded');
});

/* ===== الملف اللي بينزل من الشبكة ===== */

test('البصمة صح على قيم معروفة', () => {
  assert.equal(M.sha256(''), 'e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855');
  assert.equal(M.sha256('abc'), 'ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad');
  assert.equal(M.sha256('مرحبا'), '80eff1a750bb540045622ad23c148c8875790515e3f768c77d5dff8c1d221b49');
});

test('ملف نزّل سليم: بيتطبق وبيرجّع بصمته للكاش', () => {
  const text = file({ schema: 1, mode: 'single', default: { provider: 'gemini', model: 'gemini-2.5-flash' } });
  const r = M.acceptRemote(text, CTX, { pin: '', mode: 'auto' });
  assert.equal(r.applied, true, r.reason);
  assert.equal(r.mode, 'single');
  assert.equal(r.sha, M.sha256(text));
  assert.equal(M.cacheIsSound(text, r.sha), true);
});

test('ملف نزّل بايظ أو بيسمّي موديل/مزود مش موجود: بيترمي والمثبت بيفضل', () => {
  const bad = [
    'not json',
    file({}),
    file({ schema: 1, default: { provider: 'gemini', model: 'gemini-9-ultra' } }),
    file({ schema: 1, providers: { anthropic: ['claude-3'] } }),
    file({ schema: 1, providers: { gemini: ['gemini-2.5-flash'] }, default: { provider: 'gemini', model: 'gemini-2.5-flash-lite' } })
  ];
  for (const text of bad) {
    const r = M.acceptRemote(text, CTX, { pin: 'gemini:gemini-2.5-flash', mode: 'auto' });
    assert.equal(r.applied, false, 'اتطبق وهو بايظ: ' + text.slice(0, 40));
    assert.equal(r.pin, 'gemini:gemini-2.5-flash');
  }
});

test('الكاش: بصمة مش مطابقة للنص معناها إن الكاش ما يتطبقش', () => {
  const text = file({ schema: 1 });
  const other = file({ schema: 1, mode: 'group' });
  assert.equal(M.cacheIsSound(text, M.sha256(text)), true);
  assert.equal(M.cacheIsSound(text, M.sha256(other)), false);
  assert.equal(M.cacheIsSound(text, ''), false);
  assert.equal(M.cacheIsSound(text, 'x'.repeat(64)), false);
});

test('التحديث في الخلفية: مهلة قصيرة، محاولة واحدة، وفشل صامت', () => {
  const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  const at = page.indexOf('function nvModelsRefresh');
  assert.ok(at > 0, 'the background refresh is gone');
  const body = page.slice(at, page.indexOf('\ntry{nvModelsBoot();}', at));
  assert.match(body, /setTimeout\(function\(\)\{[^}]*ac\.abort\(\)/, 'the timeout does not abort the fetch');
  assert.match(body, /4000/, 'the timeout is not the short one');
  assert.equal((body.match(/fetch\(NV_MODELS_URL/g) || []).length, 1, 'more than one network attempt');
  assert.match(body, /DG\.add\('models','منزّل مرفوض/, 'a rejected download is not logged');
  assert.doesNotMatch(body, /addMsg\(/, 'a failed download talks to the user');
  assert.match(page, /NV_MODELS_URL='https:\/\/raw\.githubusercontent\.com\/fathyoman\/app-factory\/main\/ai-agent\/models\.json'/, 'the download URL changed');
});
