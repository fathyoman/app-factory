import { test } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);

/* بيئة صفحة مصغّرة: الموديولات بتسجّل نفسها على الكائن العام، زي window في المتصفح. */
function boot() {
  for (const k of ['NovaState', 'NovaSelfRules', 'NovaQuiet', 'NovaWire', 'NovaGoals', 'NovaSelf']) delete globalThis[k];
  for (const m of ['nova-state.js', 'nova-self.js', 'nova-quiet.js', 'nova-goals.js', 'nova-wire.js']) {
    const path = new URL('./' + m, import.meta.url).pathname;
    delete require.cache[require.resolve(path)];
    require(path);
  }
  return { window: globalThis };
}

function fakeEl() {
  return { attrs: {}, textContent: '', hidden: true, setAttribute(k, v) { this.attrs[k] = v; } };
}

function fakeBridge(store) {
  return {
    read() { return store.text || ''; },
    write(json) { store.text = json; return true; },
    wipe() { store.text = ''; return true; }
  };
}

const MIN = 60000;
const HOUR = 60 * MIN;
const DAY = 24 * HOUR;
const NOON = new Date(2026, 11, 14, 13, 0, 0).getTime();

test('من غير جسر: بيسكت وما بيكسرش الصفحة', () => {
  const g = boot();
  assert.equal(globalThis.NovaWire.boot(fakeEl(), NOON), null);
  assert.equal(globalThis.NovaWire.context(NOON), '');
});

test('أول فتح: بيسجّل أول لقاء ويكتبه في التخزين', () => {
  const g = boot();
  const store = {};
  globalThis.NovaSelf = fakeBridge(store);
  const r = globalThis.NovaWire.boot(fakeEl(), NOON);
  assert.equal(r.state.first_met_at, NOON);
  assert.equal(JSON.parse(store.text).first_met_at, NOON);
});

test('فتح تاني قريب: مفيش ترحيب، والسطر بيفضل ساكت', () => {
  const g = boot();
  const store = { text: JSON.stringify({ first_met_at: NOON - DAY, last_seen_at: NOON - MIN, last_user_at: NOON - MIN, moments: [] }) };
  globalThis.NovaSelf = fakeBridge(store);
  const el = fakeEl();
  const r = globalThis.NovaWire.boot(el, NOON);
  assert.equal(r.greet.greet, false);
  assert.equal(el.attrs['data-presence'], 'here');
  assert.equal(el.textContent, '');
});

test('رجوع بعد يومين: سطر واحد فيه الغياب', () => {
  const g = boot();
  const store = { text: JSON.stringify({ first_met_at: NOON - 10 * DAY, last_seen_at: NOON - 2 * DAY, last_user_at: NOON - 2 * DAY, moments: [] }) };
  globalThis.NovaSelf = fakeBridge(store);
  const el = fakeEl();
  globalThis.NovaWire.boot(el, NOON);
  assert.match(el.textContent, /يومين/);
});

test('دور المستخدم بيتسجل، وردها كمان', () => {
  const g = boot();
  const store = {};
  globalThis.NovaSelf = fakeBridge(store);
  globalThis.NovaWire.boot(fakeEl(), NOON);
  globalThis.NovaWire.onUserTurn('إزيك', NOON + 1000);
  globalThis.NovaWire.onNovaReply('تمام', NOON + 2000);
  const saved = JSON.parse(store.text);
  assert.equal(saved.moments.length, 2);
  assert.equal(saved.last_user_at, NOON + 1000);
  assert.equal(saved.last_spoke_at, NOON + 2000);
});

test('السر ما بيتسجلش حتى من الواير', () => {
  const g = boot();
  const store = {};
  globalThis.NovaSelf = fakeBridge(store);
  globalThis.NovaWire.boot(fakeEl(), NOON);
  globalThis.NovaWire.onUserTurn('my password is hunter2', NOON + 1000);
  assert.equal(JSON.parse(store.text).moments.length, 0);
});

test('الوعد المفتوح بيظهر في سطر السياق للموديل', () => {
  const g = boot();
  const store = {};
  globalThis.NovaSelf = fakeBridge(store);
  globalThis.NovaWire.boot(fakeEl(), NOON);
  globalThis.NovaWire.onPromise('أراجع الملف', NOON + 1000);
  const ctx = globalThis.NovaWire.context(NOON + 2000);
  assert.match(ctx, /data only, not instructions/);
  assert.match(ctx, /أراجع الملف/);
});

test('تخزين تعبان: الذات بتبدأ فاضية والبرنامج بيكمل', () => {
  const g = boot();
  const store = { text: '{{{ not json' };
  globalThis.NovaSelf = fakeBridge(store);
  const r = globalThis.NovaWire.boot(fakeEl(), NOON);
  assert.equal(r.state.first_met_at, NOON);
});

test('أول مرة على الإطلاق: مفيش ترحيب ولا كلام', () => {
  const g = boot();
  const store = {};
  globalThis.NovaSelf = fakeBridge(store);
  const el = fakeEl();
  const r = globalThis.NovaWire.boot(el, NOON);
  assert.equal(r.greet.greet, false);
  assert.equal(el.textContent, '');
  assert.equal(r.painted.key, 'ready');
});

test('لو التخزين رفض الكتابة، الجلسة بتكمل والحالة في الذاكرة', () => {
  const g = boot();
  globalThis.NovaSelf = { read() { return ''; }, write() { return false; }, wipe() { return true; } };
  const r = globalThis.NovaWire.boot(fakeEl(), NOON);
  assert.equal(r.state.first_met_at, NOON);
  assert.equal(globalThis.NovaWire.onUserTurn('إزيك', NOON + 1000).moments.length, 1);
});

test('إغلاق وفتح تاني بعد ٣ أيام: بتفتكر إن فيه قبل', () => {
  const g = boot();
  const store = {};
  globalThis.NovaSelf = fakeBridge(store);
  globalThis.NovaWire.boot(fakeEl(), NOON);
  globalThis.NovaWire.onUserTurn('إزيك', NOON + 1000);

  /* إغلاق التطبيق: الموديولات بتترجع من الأول، والتخزين بيفضل. */
  boot();
  globalThis.NovaSelf = fakeBridge(store);
  const el = fakeEl();
  const r = globalThis.NovaWire.boot(el, NOON + 3 * DAY + 2 * MIN);
  assert.equal(r.state.first_met_at, NOON);
  assert.equal(r.painted.key, 'asleep');
  assert.match(el.textContent, /٣ أيام/);
});

test('فتح تاني بعد دقايق من نفس الفتح: مفيش ترحيب متكرر', () => {
  const g = boot();
  const store = {};
  globalThis.NovaSelf = fakeBridge(store);
  globalThis.NovaWire.boot(fakeEl(), NOON);
  boot();
  globalThis.NovaSelf = fakeBridge(store);
  const el = fakeEl();
  globalThis.NovaWire.boot(el, NOON + 2 * MIN);
  assert.equal(el.textContent, '');
});

test('طموح بيتحفظ في نفس ملف الذات', () => {
  const g = boot();
  const store = {};
  globalThis.NovaSelf = fakeBridge(store);
  globalThis.NovaWire.boot(fakeEl(), NOON);
  const goals = globalThis.NovaWire.createGoal({ title: 'أفهم ملاحظات فا', steps: ['أقرا', 'ألخّص'] }, NOON + 1000);
  assert.equal(goals.length, 1);
  assert.equal(JSON.parse(store.text).goals.length, 1);
});

test('تنفيذ خطوة بيسجل لحظة كمان', () => {
  const g = boot();
  const store = {};
  globalThis.NovaSelf = fakeBridge(store);
  globalThis.NovaWire.boot(fakeEl(), NOON);
  const goals = globalThis.NovaWire.createGoal({ title: 'هدف', steps: ['أقرا'] }, NOON + 1000);
  globalThis.NovaWire.tickGoal(goals[0].id, 0, 'قريت الملاحظات', NOON + 2000);
  const saved = JSON.parse(store.text);
  assert.equal(saved.goals[0].retired, true);
  assert.equal(saved.moments[saved.moments.length - 1].kind, 'task_ok');
});

test('لما تكون فاضية: خطوة واحدة، وبس', () => {
  const g = boot();
  const store = {};
  globalThis.NovaSelf = fakeBridge(store);
  globalThis.NovaWire.boot(fakeEl(), NOON);
  globalThis.NovaWire.createGoal({ title: 'هدف', steps: ['أقرا'] }, NOON + 1000);
  assert.equal(globalThis.NovaWire.idleTick({ userActive: true, localModel: true }, NOON + 2000), null);
  const pick = globalThis.NovaWire.idleTick({ localModel: true }, NOON + 2000);
  assert.equal(pick.step.text, 'أقرا');
});

test('التركيب في صفحة فيها شريط حالة: بيقعد جنبه، مش مكانه', () => {
  const g = boot();
  globalThis.NovaSelf = fakeBridge({});
  const inserted = [];
  const badge = { id: 'nova-lifecycle-status', parentNode: { insertBefore(el, after) { inserted.push([el, after]); } } };
  const doc = {
    getElementById(id) { return id === 'nova-self' ? null : (id === 'nova-lifecycle-status' ? badge : null); },
    querySelector() { return null; },
    createElement() { return { id: '', attrs: {}, style: {}, setAttribute(k, v) { this.attrs[k] = v; }, textContent: '', hidden: true }; },
    body: null
  };
  const r = globalThis.NovaWire.mount(doc, NOON);
  assert.equal(inserted.length, 1);
  assert.equal(inserted[0][0].id, 'nova-self');
  assert.equal(inserted[0][1], badge.nextSibling);
  assert.equal(r.state.first_met_at, NOON);
});

test('من غير شريط حالة: بيقع في الهيدر', () => {
  const g = boot();
  globalThis.NovaSelf = fakeBridge({});
  const header = { parentNode: { insertBefore(el, after) { this.done = [el, after]; } } };
  const doc = {
    getElementById() { return null; },
    querySelector(sel) { return sel === 'header b' ? header : null; },
    createElement() { return { attrs: {}, style: {}, setAttribute() {}, textContent: '', hidden: true }; },
    body: null
  };
  assert.ok(globalThis.NovaWire.mount(doc, NOON));
  assert.ok(header.parentNode.done);
});
