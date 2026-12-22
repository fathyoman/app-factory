// المرحلة الأولى من «كمّلي مشروعنا»: resolver حتمي + دليل لكل خطوة + النسخة الاحتياطية.
//
// اللي بيتقاس: الاختيار (اسم مطابق/احتواء/الأحدث)، والتعادل بيتسأل مش بيتخمّن، والرد بيتبني من
// السجل بعد إعادة تحميل الصفحة، و**عدّاد نداءات المزوّد = 0 وعدّاد runTool = 0** في نفس اللحظة.
// اللي مابيتقاسش: شكل الرد على شاشة تليفون (محتاج جهاز).
//
// التشغيل: node --test ai-agent/nova-resume.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

/* المقطع بيبدأ وينتهي بعلامتين مكتوبين في الصفحة، فالتست بيقرا نفس الكود اللي بيتشحن. */
const START = '/* ===== «كمّلي مشروعنا»';
const END = '/* ===== نهاية «كمّلي مشروعنا» ===== */';
function section() {
  const a = page.indexOf(START);
  const b = page.indexOf(END);
  assert.ok(a > 0 && b > a, 'مقطع «كمّلي مشروعنا» مش موجود في الصفحة');
  return page.slice(a, b);
}

/* الصندوق: localStorage حقيقي بالشكل اللي الصفحة بتستخدمه، وعدّادات للمزوّد والأداة. */
function world(store) {
  const data = Object.assign({}, store || {});
  const counters = { provider: 0, tool: 0 };
  const ctx = {
    console: { log() {} },
    Date,
    Math,
    JSON,
    counters,
    /* أي حاجة في المقطع بتحاول تنادي مزوّد أو أداة بتتعد هنا — ولازم تفضل صفر. */
    chatGemini() { counters.provider++; throw new Error('provider called'); },
    chatOAI() { counters.provider++; throw new Error('provider called'); },
    runTool() { counters.tool++; throw new Error('tool called'); },
    day() { return '2026-12-22'; },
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
  return { R: ctx.NovaResume, ctx, data, counters };
}

const project = (name, extra) => Object.assign({ name, goal: '', tasks: [], log: [], created: 1 }, extra || {});

test('مشروع واحد مطابق: بيرد باسمه وبالمهمة المفتوحة، ونداءات المزوّد = 0 وrunTool = 0', () => {
  const p = project('نوفا', { created: 100 });
  p.tasks = [
    { t: 'تجهيز واجهة الشات', done: true, ev: [{ at: 1766400000000, what: 'خلصت', src: 'أمر المستخدم' }] },
    { t: 'كتابة resolver المشروع', done: false, ev: [{ at: 1766400100000, what: 'اتسجلت', src: 'أمر المستخدم' }] }
  ];
  const w = world({ aiProjects: JSON.stringify([p]) });
  const r = w.R.reply(JSON.parse(w.data.aiProjects), 'كملي مشروعنا');
  assert.equal(r.action, 'resume');
  assert.equal(r.project, 'نوفا');
  assert.equal(r.task, 'كتابة resolver المشروع');
  assert.match(r.reply, /نوفا/);
  assert.match(r.reply, /كتابة resolver المشروع/);
  assert.equal(w.counters.provider, 0, 'الرد نادى مزوّد');
  assert.equal(w.counters.tool, 0, 'الرد شغّل أداة');
});

test('مشروعين بنفس الدرجة: سؤال واحد بقايمة 2، ومفيش اختيار', () => {
  const w = world();
  const list = [project('نوفا', { created: 1 }), project('نور', { created: 2 })];
  const r = w.R.reply(list, 'كملي مشروعنا');
  assert.equal(r.action, 'ask');
  assert.equal(r.options.length, 2);
  assert.equal(r.project, undefined, 'اختارت لوحدها من غير ما تسأل');
  assert.match(r.reply, /1\. /);
  assert.equal(w.counters.provider, 0);
});

test('اسم صريح بيكسب حتى لو مش الأحدث', () => {
  const w = world();
  const list = [project('نوفا', { created: 1 }), project('المذاكرة', { created: 9 })];
  const r = w.R.resolve(list, 'كملي مشروع المذاكرة');
  assert.equal(r.id, 'المذاكرة');
  assert.equal(r.tie, false);
  assert.ok(r.score > 0);
});

test('صفر مشاريع: «مفيش مشروع مسجّل» + عرض إنشاء واحد', () => {
  const w = world();
  const r = w.R.reply([], 'كملي مشروعنا');
  assert.equal(r.action, 'create');
  assert.match(r.reply, /مفيش مشروع مسجّل/);
  assert.match(r.reply, /مشروع جديد/);
  assert.equal(w.counters.provider, 0);
  assert.equal(w.counters.tool, 0);
});

test('بعد إعادة تحميل الصفحة: المهمة والدليل لسه موجودين في السجل', () => {
  /* الجلسة الأولى: مهمة اتسجلت وواحدة خلصت، والدليل بيتبني من دوال المشروع نفسها. */
  const first = world();
  const p = project('نوفا');
  first.R.addTask(p, 'خطوة أولى', 'أمر المستخدم');
  first.R.addTask(p, 'خطوة تانية', 'أمر المستخدم');
  first.R.doneTask(p, 1, 'أمر المستخدم');
  first.data.aiProjects = JSON.stringify([p]);

  /* إعادة تحميل: صندوق جديد، نفس المخزن. */
  const second = world(first.data);
  const list = JSON.parse(second.data.aiProjects);
  const r = second.R.reply(list, 'كملي مشروعنا');
  assert.equal(r.project, 'نوفا');
  assert.equal(r.task, 'خطوة تانية', 'المهمة المفتوحة ضاعت بعد إعادة التحميل');
  assert.match(r.reply, /✓ خطوة أولى — \d{4}-\d{2}-\d{2} · أمر المستخدم/, 'دليل الخطوة الخلصت مش في الرد');
  assert.equal(second.counters.provider, 0);
  assert.equal(second.counters.tool, 0);
});

test('النسخة الاحتياطية فيها aiProjects، والاسترجاع بيرجّعها', () => {
  const prefs = page.slice(page.indexOf('var BACKUP_PREFS='), page.indexOf('];', page.indexOf('var BACKUP_PREFS=')) + 2);
  assert.match(prefs, /'aiProjects'/, 'aiProjects مش في BACKUP_PREFS — الاسترجاع هيمسح المشاريع');
});

test('البوابة حتمية وموصولة في send() قبل أي مزوّد', () => {
  const at = page.indexOf('nvResumeCue(_t)');
  assert.ok(at > 0, 'البوابة مش موصولة في send()');
  const before = page.slice(Math.max(0, at - 1500), at);
  assert.match(before, /pendingAttach/, 'البوابة مش بتتشيك على المرفقات');
  /* أول نداء مزوّد في send() لازم يبقى بعد البوابة. */
  const providerAt = page.indexOf('chatGemini(', at);
  assert.ok(providerAt > at, 'البوابة بعد نداء المزوّد');
  assert.match(page, /if\(_rs&&_rs\.reply\)\{/, 'البوابة مش بترد وترجع');
});
