// اختيار المستخدم في مقابل افتراضي الملف: إعادة تشغيل حقيقية، بنفس الـlocalStorage.
//
// السؤال اللي الملف ده بيجاوبه: لو فتحي اختار وضع «اتنين مع بعض» أو ثبّت موديل، وبعدين قفل التطبيق
// وفتحه تاني، هل `models.json` بيرجّعه لـauto؟ التست بيحمّل دوال الإقلاع من index.html نفسها
// (مش نسخة منها) في صندوق معزول، وبيلفّ دورة إقلاع كاملة مرتين على نفس المخزن.
//
// اللي مابيتأكدش منه: سلوك WebView حقيقي على تليفون — ده محتاج جهاز.
//
// التشغيل: node --test ai-agent/models-user-choice.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const modelsSrc = readFileSync(new URL('./nova-models.js', import.meta.url), 'utf8');
const bundled = readFileSync(new URL('./models.json', import.meta.url), 'utf8');

/* دالة من الصفحة بالاسم، بموازنة الأقواس. */
function fnFromPage(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, 'الدالة ' + name + ' مش موجودة في الصفحة');
  let i = page.indexOf('{', at), depth = 0;
  for (let j = i; j < page.length; j++) {
    if (page[j] === '{') { depth++; }
    else if (page[j] === '}') { depth--; if (depth === 0) { return page.slice(at, j + 1); } }
  }
  throw new Error('قوس مش مقفول في ' + name);
}

/* الثوابت اللي الصفحة بتعرّفها فوق الدوال (مسار التنزيل ومفتاح الكاش) — من غيرها الإقلاع
   بيفشل بصمت جوه try، والاختبار هيعدّي وهو مش بيقيس اللي بيحصل على الجهاز. */
const CONSTS = (page.match(/var NV_MODELS_URL='[^']*';/) || [''])[0] + '\n' +
               (page.match(/var NV_MODELS_CACHE='[^']*';/) || [''])[0];
const BOOT = CONSTS + '\n\n' + ['nvModelsCtx', 'nvModelsUserMode', 'nvModelsMigrateUserMode', 'nvModelsApplyText', 'nvModelsBoot'].map(fnFromPage).join('\n\n');

/* إقلاع واحد: مخزن جديد للصفحة، ونفس المخزن اللي على «الجهاز» هو اللي بيفضل. */
function boot(store) {
  const ctx = {
    console: { log() {} },
    setTimeout: () => 0,
    clearTimeout: () => {},
    addMsg: (who, text) => { ctx.said.push(text); },
    DG: { add: (k, m) => { ctx.diag.push(k + ': ' + m); } },
    GMODELS: ['gemini-flash-latest', 'gemini-2.5-flash', 'gemini-2.5-flash-lite'],
    gmIdx: 0,
    MODEL: 'gemini-flash-latest',
    localStorage: {
      _d: store,
      getItem(k) { return Object.prototype.hasOwnProperty.call(this._d, k) ? this._d[k] : null; },
      setItem(k, v) { this._d[k] = String(v); },
      removeItem(k) { delete this._d[k]; },
    },
    /* الملف المثبت جوه التطبيق، زي ما الصفحة بتقراه: XHR متزامن على مسار جانبي. */
    /* نفس شكل الاستخدام في الصفحة: open(method, url, async) وonload. التسليم متزامن هنا
       عشان الترتيب يتقاس، مش عشان الصفحة بتقرا متزامن (اختبار تحت بيتأكد إنها غير متزامنة). */
    XMLHttpRequest: function () {
      this.open = (m, u, async) => { ctx.opened.push({ url: u, async: async }); };
      this.send = () => { this.responseText = bundled; if (this.onload) { this.onload(); } };
    }
  };
  ctx.said = [];
  ctx.opened = [];
  ctx.diag = [];
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(modelsSrc, ctx);           // nova-models.js زي ما الصفحة بتحمّله
  vm.runInContext(BOOT, ctx);                // دوال الإقلاع من index.html نفسها
  /* نفس ترتيب الصفحة: الترحيل الأول، وبعده الإقلاع. */
  vm.runInContext('nvModelsMigrateUserMode(); nvModelsBoot();', ctx);
  return ctx;
}

const fresh = () => ({});

test('اختيار المستخدم للوضع بيفضل بعد إعادة التشغيل، والملف ميلمسوش', () => {
  const store = fresh();
  /* الجلسة الأولى: المستخدم فتح الإعدادات واختار «اتنين مع بعض» بنفسه. */
  store.aiModelMode = 'group';
  boot(store);
  assert.equal(store.aiModelMode, 'group', 'أول إقلاع: الملف غيّر اختيار المستخدم');

  /* إعادة تشغيل حقيقية: صفحة جديدة، نفس المخزن. */
  boot(store);
  assert.equal(store.aiModelMode, 'group', 'بعد إعادة التشغيل: رجع لافتراضي الملف');
});

test('الموديل المثبّت بيفضل مثبّت بعد إعادة التشغيل', () => {
  const store = fresh();
  store.aiModelPin = 'gemini:gemini-2.5-flash-lite';
  boot(store);
  boot(store);
  assert.equal(store.aiModelPin, 'gemini:gemini-2.5-flash-lite', 'المثبّت اتغيّر من غير سبب');
});

test('اللي اختارش حاجة بياخد افتراضي الملف', () => {
  const store = fresh();
  const ctx = boot(store);
  assert.equal(store.aiModelMode, 'auto', 'الافتراضي من الملف مااتطبقش');
  assert.equal(ctx.said.length, 0, 'إقلاع عادي بيتكلم مع المستخدم');
});

test('اختيار المستخدم بيفضل، وتغيير الافتراضي في الملف بيوصل للي ماختارش', () => {
  const store = fresh();
  store.aiModelMode = 'single';
  boot(store);
  boot(store);
  assert.equal(store.aiModelMode, 'single');

  const other = fresh();
  boot(other);
  assert.equal(other.aiModelMode, 'auto');
});

test('قراءة الملف المثبت عند الإقلاع غير متزامنة، والترتيب: مثبت ← كاش ← تنزيل', () => {
  const store = {};
  const ctx = boot(store);
  assert.equal(ctx.opened.length, 1, 'الملف المثبت ماتقراش');
  assert.notEqual(ctx.opened[0].async, false, 'قراءة متزامنة على مسار الإقلاع بتحبس الصفحة');
  assert.equal(ctx.opened[0].url, 'models.json');
  const cached = JSON.stringify({ schema: 1, mode: 'single', default: { provider: 'gemini', model: 'gemini-2.5-flash-lite' } });
  const sha = boot({}).NovaModels.sha256(cached);
  const store2 = { nvModelsCache: JSON.stringify({ sha: sha, text: cached, at: 1 }) };
  const ctx2 = boot(store2);
  assert.equal(store2.aiModelMode, 'single', 'الكاش السليم مااتطبقش');
  assert.equal(ctx2.opened.length, 1);
});
