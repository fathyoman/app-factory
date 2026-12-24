// نوفا بتصنع أدواتها: التصنيف الحتمي، الخانات، الأمان، والسجل.
//
// التشغيل: node --test ai-agent/nova-forge.test.mjs
//
// اللي بيتأكد منه: ١٥ وصف بالعامية المصرية كل واحد بيطلع القالب الصح (والتست بيفشل فعلًا لو
// اختار غلط — فيه تست بيثبت كده)، والخانات بتتفلتر، وصفحة الأداة من غير شبكة ومن غير eval،
// والأداة بتتحفظ وبتتشال، والسؤال بيتسأل مرة واحدة بس.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const SRC = fs.readFileSync(new URL('./nova-forge.js', import.meta.url), 'utf8');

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

/* ١٥ وصف مختلف بالعامية المصرية — وكل واحد متوقع له قالب واحد بس. */
const CASES = [
  ['عايز حاجة أعدّ بيها القهوة اللي بشربها', 'counter'],
  ['اعملي عدّاد للسجاير اللي بشربها في اليوم', 'counter'],
  ['عايز أعد مرات التمرين بتاعي', 'counter'],
  ['اعملي قايمة مشتريات للسوق', 'checklist'],
  ['عايز لستة الحاجات اللي هجيبها من السوق', 'checklist'],
  ['اعملي تشيك ليست لمهام البيت', 'checklist'],
  ['عايز مؤقت ١٠ دقايق', 'timer'],
  ['اعملي تايمر للعجين ربع ساعة', 'timer'],
  ['عايز حاجة تعد تنازلي من ٥ دقايق', 'timer'],
  ['اعملي حاسبة بسيطة أحسب بيها الفلوس', 'calc'],
  ['عايز آلة حاسبة للجمع والطرح', 'calc'],
  ['اعملي لوحة ملاحظات أكتب فيها أفكاري', 'notes'],
  ['عايز دفتر صغير أسجل فيه ملاحظات سريعة', 'notes'],
  ['اعملي متتبع لوزني كل أسبوع', 'tracker'],
  ['عايز أتبع عدد الصفحات اللي بقراها', 'tracker'],
  ['اعملي تذكير متكرر كل ساعتين أشرب مياه', 'reminder']
];

function failures(classify) {
  const bad = [];
  CASES.forEach(([text, want]) => {
    const got = classify(text);
    if (got !== want) { bad.push(want + ' ≠ ' + got + ' ← ' + text); }
  });
  return bad;
}

test('١٥ وصف بالعامية: كل واحد بيختار القالب الصح', () => {
  const { F } = fresh();
  assert.ok(CASES.length >= 15, 'the table has fewer than 15 descriptions');
  const bad = failures((t) => F.pick(t).id);
  assert.deepEqual(bad, [], 'wrong template picked for: ' + bad.join(' | '));
});

test('التست مش فاضي: تصنيف غلط بيفشل', () => {
  // لو الحكم كان «أي قالب» أو «أول قالب»، التست اللي فوق كان هينجح وهو مش بيتحقق من حاجة.
  const alwaysCounter = failures(() => 'counter');
  assert.ok(alwaysCounter.length >= 3, 'a classifier that always answers counter must fail the table');
  const alwaysTimer = failures(() => 'timer');
  assert.ok(alwaysTimer.length >= 3, 'a classifier that always answers timer must fail the table');
});

test('القوالب السبعة موجودة، وكل قالب ليه خانات وأيقونة وكلام مصري', () => {
  const { F } = fresh();
  const ids = F.TEMPLATES.map((t) => t.id);
  assert.equal(ids.join(','), 'counter,checklist,timer,calc,notes,tracker,reminder');
  for (const t of F.TEMPLATES) {
    assert.ok(t.name && t.icon && t.blurb, t.id + ' is missing a name, icon or blurb');
    assert.ok(t.slots.length >= 2, t.id + ' has no slots');
    assert.ok(Object.keys(t.cues).length >= 4, t.id + ' has too few Egyptian cues');
    const d = t.defaults();
    for (const s of t.slots) { assert.ok(s in d, t.id + ' slot ' + s + ' has no default'); }
  }
});

test('الخانات بتتملا من الكلام: الوحدة والأيقونة والرقم', () => {
  const { F } = fresh();
  const a = F.slotsFor('counter', 'عايز حاجة أعدّ بيها القهوة اللي بشربها');
  assert.equal(a.unit, 'كوباية');
  assert.equal(a.icon, '☕');
  assert.equal(a.initial, 0);
  assert.equal(a.step, 1);
  assert.match(a.name, /عدّاد/);
  assert.match(a.name, /القهوة/);

  const b = F.slotsFor('timer', 'عايز مؤقت ١٠ دقايق');
  assert.equal(b.minutes, 10);
  const c = F.slotsFor('timer', 'اعملي تايمر للعجين ربع ساعة');
  assert.equal(c.minutes, 15);
  const d = F.slotsFor('timer', 'عايز مؤقت نص ساعة');
  assert.equal(d.minutes, 30);

  const e = F.slotsFor('reminder', 'اعملي تذكير متكرر كل ساعتين أشرب مياه');
  assert.equal(e.every, 120);
});

test('الخانات بتتفلتر: مفيش وسوم ولا ألوان من بره ولا أرقام مفتوحة', () => {
  const { F } = fresh();
  const s = F.slotsFor('counter', 'اعملي عدّاد <script>alert(1)</script>', {
    name: '<img src=x onerror=alert(1)>', icon: '</b>', color: 'javascript:alert(1)', initial: 1e9, step: -5
  });
  assert.ok(!/[<>]/.test(s.name), 'a tag survived in the name: ' + s.name);
  assert.ok(!/[<>&]/.test(s.icon), 'a tag survived in the icon: ' + s.icon);
  assert.ok(F.COLORS.includes(s.color), 'the color is not from the palette: ' + s.color);
  assert.equal(s.initial, 1000000, 'the initial value was not clamped');
  assert.equal(s.step, 1, 'the step was not clamped');
  assert.ok(s.name.length <= 32, 'the name is not capped');
});

test('صفحة الأداة: CSP بتمنع الشبكة، ومفيش eval ولا رابط بره', () => {
  const { F } = fresh();
  for (const t of F.TEMPLATES) {
    const made = F.create({ template: t.id, description: 'اعملي ' + t.name, now: 1 });
    assert.ok(made.ok, t.id + ' could not be created: ' + made.reason);
    const doc = F.docFor(made.tool);
    assert.match(doc, /Content-Security-Policy/);
    assert.match(doc, /default-src 'none'/);
    assert.ok(!/https?:\/\//.test(doc), t.id + ' page carries an external URL');
    assert.ok(!/\beval\s*\(/.test(doc), t.id + ' page uses eval');
    assert.ok(!/new\s+Function/.test(doc), t.id + ' page uses new Function');
    assert.ok(!/\bfetch\s*\(|XMLHttpRequest|WebSocket/.test(doc), t.id + ' page can reach the network');
    assert.match(doc, /sandbox|postMessage/, t.id + ' page does not talk to the parent');
  }
});

test('نص المستخدم ما بيقدرش يقفل الـscript جوه صفحة الأداة', () => {
  const { F } = fresh();
  const made = F.create({ template: 'notes', description: 'اعملي دفتر', slots: { name: 'x</script><script>alert(1)</script>' }, now: 2 });
  assert.ok(made.ok);
  const doc = F.docFor(made.tool);
  const between = doc.slice(doc.indexOf('var CFG='), doc.indexOf('var ST={}'));
  assert.ok(between.indexOf('</script') < 0, 'the config closed the script tag: ' + between);
});

test('الموديل ما بيكتبش كود: الملف فيه قوالب بس، ومفيش تنفيذ نص', () => {
  const code = SRC.replace(/\/\*[\s\S]*?\*\//g, ' ');
  assert.ok(!/\beval\s*\(/.test(code), 'nova-forge.js uses eval');
  assert.ok(!/new\s+Function/.test(code), 'nova-forge.js uses new Function');
  assert.ok(!/document\.write/.test(code), 'nova-forge.js writes markup at runtime');
});

test('السجل: إنشاء، تعريف للموديل، تشغيل، حفظ الحالة، ومسح', () => {
  const { F } = fresh();
  const made = F.create({ template: 'counter', description: 'عايز حاجة أعدّ بيها القهوة', now: 1000 });
  assert.ok(made.ok);
  const rec = made.tool;
  assert.equal(rec.madeBy, 'نوفا');
  assert.equal(rec.madeAt, 1000);

  const decls = F.declarations();
  assert.equal(decls.length, 1);
  assert.match(decls[0].name, /^forge_counter_[a-z0-9]{1,6}$/);
  assert.equal(decls[0].parameters.required[0], 'action');

  const name = F.declName(rec);
  assert.match(F.run(name, { action: 'get' }), /0/);
  assert.match(F.run(name, { action: 'add', value: 1 }), /1/);
  assert.match(F.run(name, { action: 'add', value: 2 }), /3/);
  assert.equal(F.stateOf(rec.id).value, 3);
  assert.match(F.run(name, { action: 'reset' }), /من الأول/);
  assert.equal(F.stateOf(rec.id).value, undefined);

  const gone = F.remove(rec.id);
  assert.ok(gone.ok);
  assert.equal(F.list().length, 0);
  assert.equal(F.run(name, { action: 'get' }), undefined);
});

test('الحد الأقصى ٢٠ أداة، والزيادة بتترفض بكلام مش بمسح', () => {
  const { F } = fresh();
  for (let i = 0; i < F.MAX_TOOLS; i += 1) {
    assert.ok(F.create({ template: 'counter', description: 'اعملي عدّاد', now: i + 1 }).ok);
  }
  const over = F.create({ template: 'counter', description: 'اعملي عدّاد', now: 999 });
  assert.equal(over.ok, false);
  assert.equal(over.reason, 'too_many');
  assert.equal(F.list().length, F.MAX_TOOLS);
});

test('الطلب الغامض: سؤال واحد بس، وبعد الجواب بتتصنع', () => {
  const { F } = fresh();
  const q = F.turn('اعملي قايمة أو متتبع');
  assert.ok(q && q.action === 'ask', 'an ambiguous request did not ask');
  assert.equal((q.reply.match(/؟/g) || []).length, 1, 'more than one question was asked');
  assert.match(q.reply, /قايمة/);
  assert.match(q.reply, /متتبّع/);
  assert.ok(F.pending(), 'the pending question was not stored');
  assert.equal(F.list().length, 0, 'something was created before the answer');

  /* ٢٤ ديسمبر: الجواب مابيثبّتش الأداة، بيجهّزها ويسأل الكارت. التركيب بعد الموافقة بس. */
  const staged = F.turn('متتبع');
  assert.ok(staged && staged.action === 'install-ask', 'the answer did not stage a tool');
  assert.equal(staged.draft.template, 'tracker');
  assert.equal(F.pending(), null, 'the pending question was not cleared');
  assert.equal(F.list().length, 0, 'the tool was installed before approval');
  const made = F.approveInstall();
  assert.ok(made && made.ok, 'approval did not install the tool');
  assert.equal(F.list().length, 1);
});

test('سؤال واحد، وكلام مالوش علاقة بيشيل السؤال وما بيعملش أداة', () => {
  const { F } = fresh();
  /* ٢٤ ديسمبر (فتحي): الطلب اللي مالوش قالب مابقاش يتقفل بسؤال عن السبعة — بيسيب الباب
     للموديل يجهّز تصميم حر، والرفض الأمني بس هو اللي بيقفل. */
  assert.equal(F.turn('عايز حاجة أسجل بيها حاجة'), null);
  assert.equal(F.turn('ايه الطقس النهارده'), null);
  assert.equal(F.pending(), null);
  assert.equal(F.list().length, 0);
});

test('الجملة العادية بتصنع أداة، والرد بيقول إنها محفوظة', () => {
  const { F } = fresh();
  const r = F.turn('عايز حاجة أعدّ بيها القهوة اللي بشربها', 5000);
  assert.ok(r && r.action === 'install-ask');
  assert.equal(r.draft.template, 'counter');
  assert.match(r.reply, /محتاجة موافقتك/);
  assert.equal(F.list().length, 0, 'the tool was installed before approval');
  assert.match(F.cardFor(r.draft), /بتفضل بعد ما تقفل التطبيق/);
  const made = F.approveInstall();
  assert.ok(made && made.ok);
  assert.equal(made.tool.template, 'counter');
  assert.equal(F.list().length, 1);
});

test('طلب التذكير الحقيقي ما بيتحولش لأداة', () => {
  const { F } = fresh();
  assert.equal(F.turn('فكرني بعد ساعة أروح الدكتور'), null);
  assert.equal(F.turn('نبهني الساعة ٧'), null);
  assert.equal(F.list().length, 0);
});

test('عرض الأدوات ومسحها بالكلام', () => {
  const { F } = fresh();
  F.turn('اعملي عدّاد للقهوة'); F.approveInstall();
  F.turn('اعملي قايمة مشتريات'); F.approveInstall();
  const list = F.turn('أدواتي ايه؟');
  assert.ok(list && list.action === 'list');
  assert.match(list.reply, /عدّاد/);
  assert.match(list.reply, /قايمة/);
  assert.match(list.reply, /صنعتهم بنفسي/);

  const del = F.turn('امسح أداة القهوة');
  assert.ok(del && del.action === 'delete', 'the delete sentence did not match a tool');
  assert.equal(F.list().length, 1);
  assert.equal(F.list()[0].template, 'checklist');
});

test('الأداة عارفة إنها هي اللي صنعتها، والتوجيه بيلقطها', () => {
  const { F } = fresh();
  F.turn('اعملي عدّاد للقهوة'); F.approveInstall();
  const self = F.selfAnswer('عندك أداة القهوة؟');
  assert.match(self, /عدّاد القهوة/);
  assert.match(self, /صنعتها بنفسي/);
  assert.equal(F.selfAnswer('عندك كاميرا؟'), '');
  assert.equal(F.routeHits('هات أداة القهوة').join(','), F.declarations().map((d) => d.name).join(','));
  assert.equal(F.routeHits('ابعت رسالة لماما').join(','), '');
  assert.match(F.capLine(), /عدّاد القهوة/);
});

test('الحالة بتفضل بعد «إعادة الفتح»: نفس المخزن بيرجّع نفس الأداة والقيمة', () => {
  const store = new Map();
  const ctx = vm.createContext({ console });
  ctx.__novaForgeStore = {
    getItem: (k) => (store.has(k) ? store.get(k) : null),
    setItem: (k, v) => store.set(k, String(v)),
    removeItem: (k) => store.delete(k)
  };
  vm.runInContext(SRC + '\n;globalThis.__F=NovaForge;', ctx);
  const F1 = ctx.__F;
  const made = F1.create({ template: 'counter', description: 'اعملي عدّاد للقهوة', now: 7 });
  F1.run(F1.declName(made.tool), { action: 'add', value: 4 });

  const ctx2 = vm.createContext({ console });
  ctx2.__novaForgeStore = ctx.__novaForgeStore;
  vm.runInContext(SRC + '\n;globalThis.__F=NovaForge;', ctx2);
  const F2 = ctx2.__F;
  assert.equal(F2.list().length, 1);
  assert.equal(F2.stateOf(made.tool.id).value, 4);
  assert.equal(F2.declarations().length, 1);
});

test('التاريخ والمصنوعية بيتقالوا بالمصري', () => {
  const { F } = fresh();
  const made = F.create({ template: 'counter', description: 'اعملي عدّاد', now: Date.now() - 3 * 60000 });
  const label = F.madeLabel(made.tool);
  assert.match(label, /صنعتها نوفا/);
  assert.match(label, /\d{2}\/\d{2}\/\d{4}/);
});
