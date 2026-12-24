// البند الرابع: نوفا تعرف الموديلات، تبدّلها بأمر، وتنزّل اللي ناقص بسؤال قبل الكبير.
//
// اللي بيتقاس: التبديل بالمصري والفصحى، الموديل اللي مش موجود مايتخترعش، التنزيل الأكبر من ١٠٠
// ميجا على الداتا بيستنى واي فاي ويكمّل لوحده لما يرجع، التنزيل ١٠٠ ميجا أو أقل بيبدأ ويقول،
// والنت الواقف بيوقف التنزيل بكلام.
// اللي مابيتقاسش: التنزيل الحقيقي على الشبكة (محتاج جهاز/جسر).
//
// التشغيل: node --test ai-agent/nova-model-cmd.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

/* الصفحة المنشورة: بناخد مسارها كأول وسيط، زي قاعدة NOVA_TEST_STRATEGY (التست على الملف اللي نزل،
   مش على الريبو). من غير وسيط بنقرا الصفحة اللي جنب التست. */
const page = readFileSync(process.argv[2] || new URL('./index.html', import.meta.url), 'utf8');
const START = '/* ===== الموديلات والتنزيل بأمر عادي';
const END = '/* ===== نهاية «الموديلات والتنزيل بأمر عادي» ===== */';

function section() {
  const a = page.indexOf(START);
  const b = page.indexOf(END);
  assert.ok(a > 0 && b > a, 'المقطع مش موجود في الصفحة');
  return page.slice(a, b);
}

function world(store, opts) {
  opts = opts || {};
  const data = Object.assign({}, store || {});
  const ran = [];
  const ctx = {
    console: { log() {} },
    Date, Math, JSON,
    /* الإذن بالتنزيل دائم (فتحي: «ادي نوفا صلاحية انها تنزلها»)؛ السؤال بس على داتا الموبايل
       والملف كبير — ده حماية فلوس النت، مش إذن تنزيل. */
    navigator: {
      onLine: opts.online !== false,
      connection: opts.mobile ? { type: 'cellular' } : (opts.wifi ? { type: 'wifi' } : undefined)
    },
    ran,
    /* الجسور المزيّفة: بتسجل إن التنزيل بدأ فعلًا. */
    NativeArz: { download: () => ran.push('voice') },
    brainDl: () => ran.push('brain'),
    nvAsrDownload: () => ran.push('asr'),
    nvProjNorm(x) {
      return String(x == null ? '' : x).toLowerCase()
        .replace(/[\u064B-\u0652\u0670]/g, '')
        .replace(/[أإآٱ]/g, 'ا').replace(/ى/g, 'ي').replace(/ة/g, 'ه')
        .replace(/[^\p{L}\p{N}\s]/gu, ' ').replace(/\s+/g, ' ').trim();
    },
    localStorage: {
      _d: data,
      getItem(k) { return Object.prototype.hasOwnProperty.call(this._d, k) ? this._d[k] : null; },
      setItem(k, v) { this._d[k] = String(v); },
      removeItem(k) { delete this._d[k]; }
    }
  };
  /* جسر الدماغ المزيّف: نفس الشكل اللي statusJson بيرجّعه على الموبايل.
     بيتسجل كل نداء (setTier/download) عشان التست يشوف اللي حصل فعلًا. */
  if (opts.brain) {
    const st = Object.assign({}, opts.brain);
    const calls = [];
    ctx.NovaBrain = {
      statusJson() { return JSON.stringify(st); },
      setTier(t) { calls.push('tier:' + t); st.tier = t; },
      download() {
        if (opts.downloadThrows) { throw new Error(opts.downloadThrows); }
        calls.push('download');
      }
    };
    ctx.brainCalls = calls;
  }
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(section(), ctx);
  return { M: ctx.NovaModelCmd, ctx, data, ran, calls: ctx.brainCalls || [] };
}

test('تبديل بالمصري: «استخدم جيميناي» بيغيّر التثبيت ويقول غيّره', () => {
  const w = world();
  const r = w.M.model('استخدم جيميناي');
  assert.equal(r.action, 'switch');
  assert.equal(r.pin, 'gemini');
  assert.equal(w.data.aiModelPin, 'gemini');
  assert.match(r.reply, /غيّرت الموديل/);
  assert.match(r.reply, /Gemini/);
});

test('تبديل بالفصحى: «رجّع الموبايل» بيرجّع للمحلي', () => {
  const w = world({ aiModelPin: 'gemini' });
  const r = w.M.model('رجّع الموبايل');
  assert.equal(r.action, 'switch');
  assert.equal(r.pin, 'local');
  assert.equal(w.data.aiModelPin, 'local');
});

test('موديل مش موجود: بتقول مش موجود ومابتخترعش', () => {
  const w = world();
  const r = w.M.model('استخدم موديل سلمى 9000');
  assert.equal(r.action, 'unknown');
  assert.match(r.reply, /مش في القايمة/);
  assert.equal(w.data.aiModelPin, undefined, 'ثبتت موديل مش موجود');
});

test('قايمة الموديلات: بتعرض المتاح والمثبت', () => {
  const w = world({ aiModelPin: 'groq' });
  const r = w.M.model('ايه الموديلات المتاحة');
  assert.equal(r.action, 'list');
  assert.match(r.reply, /Gemini/);
  assert.match(r.reply, /الموبايل/);
  assert.match(r.reply, /groq/);
});

test('تنزيل أكبر من ١٠٠ ميجا على الداتا: مابيبدأش وبيستنى واي فاي', () => {
  const w = world({}, { mobile: true });
  const r = w.M.download('نزّل دماغ نوفا');
  assert.equal(r.action, 'wait-wifi');
  assert.match(r.reply, /378 ميجا|396|ميجا/);
  assert.match(r.reply, /١٠٠ ميجا/);
  assert.doesNotMatch(r.reply, /أنزّله/, 'لسه بيسأل بدل ما يستنى واي فاي');
  assert.equal(w.ran.length, 0, 'بدأ التنزيل على الداتا');
  const pend = w.M.wifiPending();
  assert.ok(pend && pend.target, 'مفيش تسجيل إن التنزيل مستني واي فاي');
});

test('لما الواي فاي يرجع: بيكمّل التنزيل اللي كان مستني لوحده', () => {
  const w = world({}, { mobile: true });
  const r = w.M.download('نزّل دماغ نوفا');
  assert.equal(r.action, 'wait-wifi');
  /* نفس الصفحة، والشبكة اتغيّرت لواي فاي: الدالة بترجع تكمل من غير أي تدخل من المستخدم. */
  w.ctx.navigator.connection = { type: 'wifi' };
  const done = w.M.resumeOnWifi();
  assert.equal(done, true, 'ماكمّلش التنزيل بعد رجوع الواي فاي');
  assert.deepEqual(w.ran, ['brain']);
  assert.equal(w.M.wifiPending(), null, 'التنزيل فضل مسجّل كأنه مستني');
});

test('على الداتا: ١٠٠ ميجا أو أقل بينزل من غير سؤال', () => {
  const w = world({}, { mobile: true });
  const r = w.M.download('نزّل الصوت');
  assert.equal(r.action, 'start');
  assert.deepEqual(w.ran, ['voice']);
  assert.equal(w.M.wifiPending(), null, 'اتسجّل كأنه مستني واي فاي وهو صغير');
});

test('تنزيل صغير: بيبدأ من غير سؤال وبيقول حجمه', () => {
  const w = world();
  const r = w.M.download('نزّل الصوت');
  assert.equal(r.action, 'start');
  assert.deepEqual(w.ran, ['voice']);
  assert.match(r.reply, /26 ميجا|27 ميجا|ميجا/);
  assert.match(r.reply, /بنزّل/);
});

test('على الواي فاي: الكبير بينزل على الطول من غير سؤال', () => {
  const w = world({}, { wifi: true });
  const r = w.M.download('نزّل دماغ نوفا');
  assert.equal(r.action, 'start');
  assert.deepEqual(w.ran, ['brain']);
  assert.doesNotMatch(r.reply, /أنزّله/);
});

test('على الداتا: الصغير بينزل على الطول من غير سؤال', () => {
  const w = world({}, { mobile: true });
  const r = w.M.download('نزّل الصوت');
  assert.equal(r.action, 'start');
  assert.deepEqual(w.ran, ['voice']);
  assert.doesNotMatch(r.reply, /أنزّله/);
});

test('على الداتا: سبب الانتظار داتا الموبايل، والرقم ١٠٠ ميجا', () => {
  const w = world({}, { mobile: true });
  const r = w.M.download('نزّل دماغ نوفا');
  assert.equal(r.action, 'wait-wifi');
  assert.match(r.reply, /داتا/);
  assert.match(r.reply, /١٠٠ ميجا/);
  assert.equal(w.M.big, 100 * 1024 * 1024, 'الحد مش ١٠٠ ميجا');
});

test('النت واقف: بتقول قبل ما تبدأ', () => {
  const w = world({}, { online: false });
  const r = w.M.download('نزّل الصوت');
  assert.equal(r.action, 'offline');
  assert.match(r.reply, /النت واقف/);
  assert.equal(w.ran.length, 0);
});

test('البوابة موصولة في send() قبل أي مزوّد', () => {
  const at = page.indexOf('nvDlConfirm(_t)||nvModelCmd(_t)||nvDlCmd(_t)');
  assert.ok(at > 0, 'بوابة الموديلات مش موصولة');
  assert.ok(page.indexOf('chatGemini(', at) > at, 'البوابة بعد نداء المزوّد');
});


/* ===== الموديلات التلاتة: من الجسر، بالحجم والحالة ===== */

function brain(over) {
  const tiers = [
    { tier: '4b', label: 'قوي', model: 'Qwen3-4B-Instruct-2507', sizeLabel: '2.50 جيجا', ramLabel: '6.00 جيجا', bytes: 2497281120, installed: false, ramVerdict: 'short', ramFits: false, diskFits: true },
    { tier: '1.7b', label: 'متوسط', model: 'Qwen3-1.7B', sizeLabel: '1.11 جيجا', ramLabel: '2.20 جيجا', bytes: 1107409472, installed: true, ramVerdict: 'fits', ramFits: true, diskFits: true },
    { tier: '0.6b', label: 'خفيف', model: 'Qwen3-0.6B', sizeLabel: '397 ميجا', ramLabel: '900 ميجا', bytes: 396705472, installed: false, ramVerdict: 'fits', ramFits: true, diskFits: true }
  ];
  const st = { tier: '1.7b', runTier: '1.7b', state: 'READY', ready: true, percent: 0, totalMemMb: 7674, availRamMb: 2100, freeDiskMb: 12000, tiers };
  return Object.assign(st, over || {});
}

test('«ايه الموديلات» بتقول التلاتة: الحجم، نازل ولا لأ، وبتشتغل ولا لأ', () => {
  const w = world({}, { brain: brain() });
  const r = w.M.model('ايه الموديلات');
  assert.equal(r.action, 'list');
  assert.match(r.reply, /قوي/);
  assert.match(r.reply, /2\.50 جيجا/);
  assert.match(r.reply, /1\.11 جيجا/);
  assert.match(r.reply, /397 ميجا/);
  assert.match(r.reply, /نازل على الموبايل/);
  assert.match(r.reply, /مش نازل/);
  assert.match(r.reply, /مش هيشتغل دلوقتي/);
});

test('«نزّل القوي» على واي فاي: بيختار الحجم الصح وينزّله بحجمه الحقيقي', () => {
  const w = world({}, { brain: brain(), wifi: true });
  const r = w.M.download('نزّل القوي');
  assert.equal(r.action, 'start');
  assert.deepEqual(w.calls, ['tier:4b', 'download']);
  assert.match(r.reply, /2\.50 جيجا/);
  assert.doesNotMatch(r.reply, /397 ميجا/);
  assert.match(r.reply, /رام/);
});

test('«نزّل القوي» على داتا موبايل: بيستنى واي فاي بحجمه الحقيقي مش بحجم الأصغر', () => {
  const w = world({}, { brain: brain(), mobile: true });
  const r = w.M.download('نزّل القوي');
  assert.equal(r.action, 'wait-wifi');
  assert.equal(r.target, 'brain:4b');
  assert.equal(r.bytes, 2497281120);
  assert.match(r.reply, /2\.50 جيجا/);
  assert.deepEqual(w.calls, []);
});

test('الحجم الوحيد الناقص: بينزل على الطول من غير سؤال أنهي واحد', () => {
  const b = brain();
  b.tiers = b.tiers.map((t) => Object.assign({}, t, { installed: t.tier === '1.7b' || t.tier === '4b' }));
  const w = world({}, { brain: b, wifi: true });
  const r = w.M.download('نزّل موديل');
  assert.equal(r.action, 'start');
  assert.deepEqual(w.calls, ['tier:0.6b', 'download']);
  assert.match(r.reply, /خفيف/);
});

test('اتنين ناقصين ومفيش اسم: بتسأل أنهي واحد وتسمّي الاتنين', () => {
  const w = world({}, { brain: brain(), wifi: true });
  const r = w.M.download('نزّل الموديل');
  assert.equal(r.action, 'ask');
  assert.match(r.reply, /قوي/);
  assert.match(r.reply, /خفيف/);
  assert.deepEqual(w.calls, []);
});

test('حجم أكبر من رام الموبايل: بترفض وتقول السبب ومش بتنزّل', () => {
  const b = brain();
  b.totalMemMb = 6000;
  b.tiers[0].ramVerdict = 'never';
  const w = world({}, { brain: b, wifi: true });
  const r = w.M.download('نزّل القوي');
  assert.equal(r.action, 'refused');
  assert.match(r.reply, /مش هيشتغل/);
  assert.match(r.reply, /6000/);
  assert.deepEqual(w.calls, []);
});

test('نازل جزء: بتقول هيكمّل من النسبة اللي نزلت', () => {
  const b = brain({ state: 'PARTIAL', percent: 42, ready: false });
  const w = world({}, { brain: b, wifi: true });
  const r = w.M.download('نزّل القوي');
  assert.equal(r.action, 'start');
  assert.match(r.reply, /هيكمّل من 42/);
});

test('التنزيل رمى: الرد بيقول السبب الحقيقي مش «فشل»', () => {
  const b = brain({ storedError: 'الرابط رفض الطلب (403)' });
  const w = world({}, { brain: b, wifi: true, downloadThrows: 'الجسر مش موجود' });
  const r = w.M.download('نزّل الخفيف');
  assert.equal(r.action, 'failed');
  assert.match(r.reply, /403/);
  assert.doesNotMatch(r.reply, /الجسر مش في النسخة دي/);
});

test('السبب بيجيله ترتيب: خطأ التنزيل المخزّن قبل حالة التثبيت', () => {
  const w = world({}, { brain: brain({ storedError: 'مساحة مش كفاية', reason: 'الملف مش موجود', state: 'FAILED' }) });
  assert.equal(w.M.brainWhy(), 'مساحة مش كفاية');
});

test('سبب صامت مش مقبول: NOT_LOADED من غير خطأ بيقول السبب مش سكوت', () => {
  const w = world({}, { brain: brain({ state: 'NOT_LOADED', ready: false, storedError: '', reason: '' }) });
  assert.match(w.M.brainWhy(), /مش موجود|ما اتحمّلش/);
});

test('«استخدم القوي»: بيختار الحجم ويقول ملفه مش نازل', () => {
  const w = world({}, { brain: brain() });
  const r = w.M.model('استخدم القوي');
  assert.equal(r.action, 'switch');
  assert.equal(r.tier, '4b');
  assert.deepEqual(w.calls, ['tier:4b']);
  assert.match(r.reply, /مش نازل/);
  assert.equal(w.data.aiModelPin, 'local');
});

test('التلاتة نازلين: «نزّل موديل» مابيبدأش تنزيل وبيقول إنهم نازلين', () => {
  const b = brain();
  b.tiers = b.tiers.map((t) => Object.assign({}, t, { installed: true }));
  const w = world({}, { brain: b, wifi: true });
  const r = w.M.download('نزّل موديل');
  assert.equal(r.action, 'none');
  assert.deepEqual(w.calls, []);
});
