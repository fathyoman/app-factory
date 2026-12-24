// مثبّت الأدوات المحلي: مفيش تثبيت من غير موافقة، ومفيش أداة توصل لبره التطبيق.
//
// التشغيل: node --test ai-agent/nova-install-approval.test.mjs
//
// اللي بيتأكد منه:
//  - الأداة بتتصمّم (draft) وبتتخزن في مكانها، بس مابتتحفظش في سجل الأدوات قبل الموافقة،
//    فمفيش تعريف للموديل ومفيش تشغيل (ده معنى «مفيش تشغيل أول مرة من غير موافقة»).
//  - الموافقة بتثبّتها فعلًا، والرفض بيمسح التصميم وما بيسيبش أثر.
//  - الصفحة بتعرض كارت واحد فيه اسم الأداة وإيه اللي هتعمله، والكارت هو اللي بينادي الموافقة.
//  - أي طلب محتاج شبكة/ملفات/إرسال بيترفض بالسبب، ومابيتحوّلش لأداة.
//  - التثبيت بيفضل بعد «قفل التطبيق» (نفس المخزن بيرجّع الأداة).
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const SRC = fs.readFileSync(new URL('./nova-forge.js', import.meta.url), 'utf8');
const PAGE = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function fresh() {
  const store = new Map();
  const ctx = vm.createContext({ console });
  ctx.__novaForgeStore = {
    getItem: (k) => (store.has(k) ? store.get(k) : null),
    setItem: (k, v) => store.set(k, String(v)),
    removeItem: (k) => store.delete(k)
  };
  vm.runInContext(SRC + '\n;globalThis.__F=NovaForge;', ctx);
  return { F: ctx.__F, store };
}

test('التصميم بيتخزن، والأداة مش بتتثبّت قبل الموافقة', () => {
  const { F } = fresh();
  const r = F.turn('عايز حاجة أعدّ بيها القهوة اللي بشربها');
  assert.equal(r.action, 'install-ask', 'the request did not go through the approval step');
  assert.equal(F.list().length, 0, 'the tool was installed before approval');
  assert.equal(F.declarations().length, 0, 'the model could see a tool that is not approved yet');
  assert.ok(F.installGet(), 'the draft was not kept');
});

test('الموافقة بتثبّتها وبتخليها تشتغل', () => {
  const { F } = fresh();
  const r = F.turn('عايز حاجة أعدّ بيها القهوة اللي بشربها');
  const made = F.approveInstall();
  assert.ok(made && made.ok, 'approval did not install');
  assert.equal(F.list().length, 1);
  assert.equal(F.installGet(), null, 'the draft was left behind after installing');
  const decl = F.declarations()[0];
  assert.ok(decl && decl.name, 'the installed tool is not declared to the model');
  assert.match(String(F.run(decl.name, { action: 'get' })), /عدّاد|قهوة/);
});

test('الرفض بيمسح التصميم وما بيسيبش أداة', () => {
  const { F } = fresh();
  F.turn('اعملي عدّاد للقهوة');
  assert.ok(F.rejectInstall().ok);
  assert.equal(F.installGet(), null);
  assert.equal(F.list().length, 0);
  assert.equal(F.approveInstall().ok, false, 'approving after a rejection installed something');
});

test('الكارت بيقول اسم الأداة وإيه اللي هتعمله وإنها محلية', () => {
  const { F } = fresh();
  const r = F.turn('عايز مؤقت ١٠ دقايق');
  const card = F.cardFor(r.draft);
  assert.match(card, /مؤقت/);
  assert.match(card, /محلية بالكامل/);
  assert.match(card, /مفيش نت/);
  assert.match(card, /بتفضل بعد ما تقفل التطبيق/);
});

test('الصفحة بتعرض الكارت وبتنادي الموافقة من نفس المكان', () => {
  const a = PAGE.indexOf("if(_fg.action==='install-ask'");
  assert.ok(a > 0, 'the page has no install-ask branch');
  const block = PAGE.slice(a, a + 1400);
  assert.match(block, /confirmCard\(/, 'the card is not shown');
  assert.match(block, /NovaForge\.cardFor\(/, 'the card does not carry the tool name and what it does');
  assert.match(block, /NovaForge\.approveInstall\(/, 'the approval button does not install');
  assert.match(block, /NovaForge\.rejectInstall\(/, 'rejecting does not clear the draft');
  assert.match(block, /renderForge\(\)|forgeSync\(\)/, 'the library is not refreshed after installing');
});

test('أي حاجة بره التطبيق بتترفض وبنتقول السبب', () => {
  const { F } = fresh();
  const net = F.turn('اعملي أداة تفتح النت وتجيب الأخبار');
  assert.equal(net.action, 'refused');
  assert.match(net.reply, /شبكة/);
  assert.match(net.reply, /مفيش استثناءات/);

  const files = F.turn('اعملي أداة تقرا الملفات اللي على الموبايل');
  assert.equal(files.action, 'refused');
  assert.match(files.reply, /ملفات/);

  const send = F.turn('اعملي أداة تبعت رسالة على واتساب');
  assert.equal(send.action, 'refused');
  assert.match(send.reply, /إرسال/);

  assert.equal(F.list().length, 0, 'a refused request installed something');
  assert.equal(F.installGet(), null, 'a refused request left a draft behind');
});

test('التثبيت بيفضل بعد قفل التطبيق', () => {
  const { F, store } = fresh();
  F.turn('اعملي عدّاد للقهوة');
  F.approveInstall();
  const ctx2 = vm.createContext({ console });
  ctx2.__novaForgeStore = {
    getItem: (k) => (store.has(k) ? store.get(k) : null),
    setItem: (k, v) => store.set(k, String(v)),
    removeItem: (k) => store.delete(k)
  };
  vm.runInContext(SRC + '\n;globalThis.__F=NovaForge;', ctx2);
  const F2 = ctx2.__F;
  assert.equal(F2.list().length, 1, 'the installed tool did not survive a restart');
  assert.equal(F2.declarations().length, 1);
});

test('السؤال الغامض بيسأل قبل ما يجهّز، والجواب بيدخل على الكارت', () => {
  const { F } = fresh();
  const q = F.turn('اعملي قايمة أو متتبع');
  assert.equal(q.action, 'ask');
  assert.equal(F.installGet(), null, 'an ambiguous request staged a draft');
  const staged = F.turn('متتبع');
  assert.equal(staged.action, 'install-ask');
  assert.equal(staged.draft.template, 'tracker');
  assert.equal(F.list().length, 0);
});

test('الباب مفتوح: القوالب السبعة أمثلة مش قايمة مسموحة', () => {
  const { F } = fresh();
  /* طلب أداة مالوش قالب: مابقاش يتقفل بسؤال «واحدة من السبعة»، بيسيب الباب للموديل
     يجهّز تصميم حر ويمشي على نفس مسار الموافقة. */
  assert.equal(F.turn('عايز أداة تفتح لي القفل بتاع الباب'), null);
  assert.equal(F.list().length, 0);
  /* ومفيش جملة في الكود بتقدّم السبعة كأنها المسموح. */
  assert.ok(!/عندي عدّاد، قايمة/.test(SRC), 'لسه فيه نص بيحصر الأنواع في السبعة');
  /* والرفض الأمني لسه شغال في نفس المسار. */
  assert.equal(F.turn('عايز أداة تفتح النت').action, 'refused');
});

test('رسالة ملصوقة طويلة مابتتحولش لأمر أداة', () => {
  const { F } = fresh();
  /* ٢٤ ديسمبر: فتحي لصق تقرير فيه «احذف» و«أداة» وسأل سؤال، فردت «مفيش أداة بالاسم ده عندي».
     الأوامر الحتمية بقت للرسايل القصيرة بس. */
  const pasted = 'تقرير تطوير نوفا — الفحص: النظام مستقر. فكرة اليوم: تفعيل المساعد. '
    + 'الأزرار: احذف / سيبها / ثبّت على كل حال. الملفات: ai-agent/index.html وأداة define_tool. '
    + 'عايز أعرف الكلام ده عندك ولا لأ؟';
  assert.equal(F.turn(pasted), null, 'الرسالة الملصوقة اتعاملت كأمر أداة');
  /* الأمر القصير الحقيقي لسه بيرد «مفيش أداة بالاسم ده» — ده صح، المشكلة كانت في اللصق. */
  assert.equal(F.turn('امسح أداة القهوة').action, 'delete-miss');
  assert.equal(F.list().length, 0);
  /* والأمر القصير لسه شغال. */
  assert.equal(F.turn('أدواتي ايه؟').action, 'list');
});
