// نوفا تبدأ الكلام: سبب مكتوب، سقف، ساعات هدوء، مفتاح إيقاف، و«مش دلوقتي» بتطوّل.
//
// اللي بيتقاس: القرار نفسه (نقي ومخزّن)، إن كل بداية ليها سبب من فعل مخزّن، إن السقف والهدوء
// والإيقاف بيتحكموا قبل أي كلام، إن التأجيل بيطوّل، وإن الدرس بيقفل السؤال اللي اتصحّح.
// اللي مابيتقاسش: الإشعار بره التطبيق على جهاز حقيقي (محتاج تليفون).
//
// التشغيل: node --test ai-agent/nova-init.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const START = '/* ===== نوفا تبدأ الكلام';
const END = '/* ===== نهاية «نوفا تبدأ الكلام» ===== */';

function section() {
  const a = page.indexOf(START);
  const b = page.indexOf(END);
  assert.ok(a > 0 && b > a, 'مقطع «نوفا تبدأ الكلام» مش موجود في الصفحة');
  return page.slice(a, b);
}

/* الصندوق: المخزن اللي الصفحة بتستخدمه، والدوال المساعدة اللي المقطع بيعتمد عليها. */
function world(store, now) {
  const data = Object.assign({}, store || {});
  const said = [];
  const notes = [];
  const ctx = {
    console: { log() {} },
    Date,
    Math,
    JSON,
    said,
    notes,
    addMsg: (who, text) => { said.push({ who, text }); },
    speakReply: (t) => { said.push({ who: 'voice', text: t }); },
    Android: { notify: (t, b) => { notes.push({ t, b }); } },
    voiceOn: true,
    liveOn: false,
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
  return { I: ctx.NovaInit, ctx, data, said, notes };
}

/* ساعة ثابتة: ٢٢ ديسمبر ١٢:٠٠ الظهر بتوقيت القاهرة (الساعات اللي المقطع بيقراها محلية). */
const NOON = new Date(2026, 11, 22, 12, 0, 0).getTime();
const NIGHT = new Date(2026, 11, 22, 23, 30, 0).getTime();
const DAY = 86400000;

const stalledProject = (daysAgo) => JSON.stringify([{
  name: 'نوفا', goal: '', created: NOON - daysAgo * DAY, log: [{ d: '2026-12-01', e: 'بداية' }],
  tasks: [{ t: 'كتابة resolver المشروع', done: false, ev: [] }]
}]);

test('سبب مخزّن من فعل: مشروع واقف بيطلع سبب بنص بيقول اللي شايفاه', () => {
  const w = world({ aiProjects: stalledProject(5) });
  const reasons = w.I.reasons(NOON);
  assert.ok(reasons.length >= 1, 'مفيش سبب رغم إن المشروع واقف ٥ أيام');
  const r = reasons[0];
  assert.equal(r.kind, 'stalled');
  assert.match(r.text, /نوفا/);
  assert.match(r.text, /واقف من 5 يوم/);
  assert.doesNotMatch(r.text, /زعلانة|مبسوطة|حاسة|قلقانة|فرحانة/, 'النص بيقول إحساس مش مقاس');
});

test('السقف: مرتين في اليوم، والتالتة لأ', () => {
  const w = world({ aiProjects: stalledProject(5) });
  const d1 = w.I.decide(NOON);
  assert.equal(d1.fire, true, d1.why);
  w.I.mark(NOON, d1.reason, 'open');
  /* بعد ما اتقالت، نفس السبب مابيتكررش — فبنحط سبب تاني عشان نقيس السقف نفسه. */
  const w2 = world({
    aiProjects: stalledProject(5),
    aiReminders: JSON.stringify([{ id: 1, title: 'مكالمة', at: NOON - 3600000, done: false }])
  });
  w2.I.mark(NOON, { key: 'مشروع:نوفا', why: 'x' }, 'open');
  w2.I.mark(NOON, { key: 'تذكير:مكالمة', why: 'y' }, 'open');
  const d3 = w2.I.decide(NOON);
  assert.equal(d3.fire, false);
  assert.match(d3.why, /السقف/);
});

test('ساعات الهدوء: ١١:٣٠ بالليل مفيش كلام، والنهار عادي', () => {
  const night = world({ aiProjects: stalledProject(5) });
  assert.equal(night.I.quiet(NIGHT), true);
  const dn = night.I.decide(NIGHT);
  assert.equal(dn.fire, false);
  assert.match(dn.why, /هدوء/);
  const noon = world({ aiProjects: stalledProject(5) });
  assert.equal(noon.I.decide(NOON).fire, true);
});

test('مفتاح إيقاف واحد بيقفل كل حاجة', () => {
  const w = world({ aiProjects: stalledProject(5) });
  w.I.mute(true);
  const d = w.I.decide(NOON);
  assert.equal(d.fire, false);
  assert.match(d.why, /مقفولة/);
  w.I.mute(false);
  assert.equal(w.I.decide(NOON).fire, true);
});

test('«مش دلوقتي» بتطوّل ٣ أيام، ومابتسألش تاني بعد ساعة', () => {
  const w = world({ aiProjects: stalledProject(5) });
  const until = w.I.snooze(NOON, 'مشروع:نوفا');
  assert.equal(until, NOON + 3 * DAY);
  const soon = w.I.decide(NOON + 3600000);
  assert.equal(soon.fire, false, 'سألت تاني بعد ساعة');
  assert.match(soon.why, /مؤجلة/);
  /* بعد الأجل، وبعد ما المشروع فضل واقف: بترجع. */
  const later = world({ aiProjects: stalledProject(9), aiInit: JSON.stringify({ nextAt: NOON + 3 * DAY - 1 }) });
  assert.equal(later.I.decide(NOON + 3 * DAY).fire, true);
});

test('كل بداية بتتسجل بسببها ونصّها ووقتها', () => {
  const w = world({ aiProjects: stalledProject(5) });
  const d = w.I.decide(NOON);
  w.I.mark(NOON, d.reason, 'open');
  const st = JSON.parse(w.data.aiInit);
  assert.equal(st.count, 1);
  assert.equal(st.log.length, 1);
  assert.equal(st.log[0].key, 'مشروع:نوفا');
  assert.match(st.log[0].why, /واقف/);
  assert.equal(st.log[0].how, 'open');
  assert.ok(st.log[0].at > 0);
});

test('التصحيح بيتخزن كدرس، والسؤال اللي اتصحّح مابيتسألش تاني', () => {
  const w = world({ aiProjects: stalledProject(5) });
  w.I.lessonAdd('مشروع:نوفا', 'متسألنيش عن المشروع ده تاني من نفسك');
  const d = w.I.decide(NOON);
  assert.equal(d.fire, false, 'سألت عن حاجة اتصحّحت');
  assert.match(d.why, /مفيش سبب جديد/);
  assert.equal(w.I.lessonFor('مشروع:نوفا').what, 'متسألنيش عن المشروع ده تاني من نفسك');
});

test('أوامر الإيقاف والتأجيل حتمية وموصولة قبل أي مزوّد', () => {
  const w = world({ aiProjects: stalledProject(5) });
  assert.equal(w.I.command('مش دلوقتي').action, 'snooze');
  assert.equal(w.I.command('اقفل البدايات').action, 'mute');
  assert.equal(w.I.command('شغّل البدايات').action, 'unmute');
  assert.equal(w.I.command('عاملة ايه النهارده'), null);
  const at = page.indexOf('nvInitCommand(_t)');
  assert.ok(at > 0, 'أوامر البدايات مش موصولة في send()');
  assert.ok(page.indexOf('chatGemini(', at) > at, 'الأوامر بعد نداء المزوّد');
});

test('البداية بتروح للشات وللإشعار، وبتتسجل بعد الكلام', () => {
  const w = world({ aiProjects: stalledProject(5) });
  const fired = w.I.onOpen(NOON);
  assert.equal(fired, true);
  assert.equal(w.said.filter((x) => x.who === 'bot').length, 1, 'مفيش كلام في الشات');
  assert.equal(w.notes.length, 1, 'مفيش إشعار بره التطبيق');
  assert.equal(JSON.parse(w.data.aiInit).count, 1);
});

test('القرار بيقرا الوقت اللي بيتدّى له، مش ساعة الجهاز', () => {
  // اللي بيحصل من غير كده (٢٣ ديسمبر، ١:٢٠ الصبح): نفس التست اللي فوق بيعدّي الظهر وبيقع بالليل،
  // لأن nvInitOnOpen كانت بتاخد Date.now() وبتتجاهل الوقت اللي التست بيديه — وساعات الهدوء
  // من ١٠ بالليل لـ٨ الصبح، فالبوابة بتطلع حمرا بالليل وبس.
  const noon = world({ aiProjects: stalledProject(5) });
  assert.equal(noon.I.onOpen(NOON), true, 'النهار: البداية ماطلعتش');
  const night = world({ aiProjects: stalledProject(5) });
  assert.equal(night.I.onOpen(NIGHT), false, 'بالليل: البداية طلعت في ساعات الهدوء');
  assert.equal(night.said.length, 0, 'بالليل: اتكلمت');
});

test('البدايات متجدولة عند فتح التطبيق', () => {
  assert.match(page, /setTimeout\(function\(\)\{try\{if\(window\.NovaInit\)\{NovaInit\.onOpen\(\);\}\}catch\(e\)\{\}\},5000\)/,
    'onOpen مش متجدول عند الفتح');
});
