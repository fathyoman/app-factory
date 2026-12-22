// البند الرابع: نوفا تعرف الموديلات، تبدّلها بأمر، وتنزّل اللي ناقص بسؤال قبل الكبير.
//
// اللي بيتقاس: التبديل بالمصري والفصحى، الموديل اللي مش موجود مايتخترعش، التنزيل الكبير بيسأل
// بحجمه، «مش دلوقتي» مابيبدأش، التنزيل الصغير بيبدأ ويقول، والنت الواقف بيوقف التنزيل بكلام.
// اللي مابيتقاسش: التنزيل الحقيقي على الشبكة (محتاج جهاز/جسر).
//
// التشغيل: node --test ai-agent/nova-model-cmd.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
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
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(section(), ctx);
  return { M: ctx.NovaModelCmd, ctx, data, ran };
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

test('تنزيل كبير: سؤال بالحجم قبل ما يبدأ', () => {
  const w = world({}, { mobile: true });
  const r = w.M.download('نزّل دماغ نوفا');
  assert.equal(r.action, 'ask');
  assert.match(r.reply, /378 ميجا|396|ميجا/);
  assert.match(r.reply, /أنزّله/);
  assert.equal(w.ran.length, 0, 'بدأ التنزيل قبل الموافقة');
});

test('«مش دلوقتي» بعد السؤال: مابيبدأش', () => {
  const w = world({}, { mobile: true });
  const ask = w.M.download('نزّل دماغ نوفا');
  w.data.aiDlPending = JSON.stringify({ target: ask.target, bytes: ask.bytes, at: 1 });
  const r = w.M.confirm('مش دلوقتي');
  assert.equal(r.action, 'declined');
  assert.equal(w.ran.length, 0, 'بدأ تنزيل بعد «مش دلوقتي»');
  assert.equal(w.data.aiDlPending, undefined, 'السؤال فضل معلّق');
});

test('«نزّله» بعد السؤال: بيبدأ', () => {
  const w = world({}, { mobile: true });
  const ask = w.M.download('نزّل دماغ نوفا');
  w.data.aiDlPending = JSON.stringify({ target: ask.target, bytes: ask.bytes, at: 1 });
  const r = w.M.confirm('نزّله');
  assert.equal(r.action, 'start');
  assert.deepEqual(w.ran, ['brain']);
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

test('على الداتا: السؤال بيقول إن السبب داتا الموبايل', () => {
  const w = world({}, { mobile: true });
  const r = w.M.download('نزّل دماغ نوفا');
  assert.equal(r.action, 'ask');
  assert.match(r.reply, /داتا/);
  assert.match(r.reply, /مش دلوقتي/);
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
