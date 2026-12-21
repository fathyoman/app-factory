// تغطية الخريطة: كل جسر مسجّل في التطبيق لازم يكون جوه الخريطة، وكل جسر له مرادفات مصرية.
//
// السبب: الخريطة كانت بتاخد الجسور اللي بتتعمل بـnew بس، فـNovaBrain (الموديل) وNovaVoice (الصوت)
// كانوا غايبين — وده معناه إن «عندك موديل؟» و«صوتك بتاع مين؟» مكانوش بيوصلوا للجسر الحقيقي.
//
// التشغيل: node --test ai-agent/selfmap-coverage.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const activity = readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', import.meta.url), 'utf8');
const map = JSON.parse(readFileSync(new URL('./selfmap.json', import.meta.url), 'utf8'));
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

/** كل اسم جسر مسجّل في النشاط، بأي شكل من الأشكال اللي بيسجّل بيها. */
const registered = [...activity.matchAll(/addJavascriptInterface\(([\s\S]{0,600}?)\);/g)]
  .map((m) => (m[1].match(/,\s*"([A-Za-z]+)"\s*$/) || [])[1])
  .filter(Boolean);

const inMap = new Set((map.bridges || []).map((b) => b.id));

test('the scan finds the bridges at all', () => {
  assert.ok(registered.length >= 8, 'only found ' + registered.length + ' bridges in the activity');
});

test('every bridge the app registers is in the map', () => {
  const missing = [...new Set(registered)].filter((id) => !inMap.has(id));
  assert.deepEqual(missing, [], 'bridges registered but not in the map: ' + missing.join(', '));
});

test('the two bridges that were missing are in, with their class named', () => {
  for (const [id, cls] of [
    ['NovaBrain', 'NovaBrain'],
    ['NovaVoice', ''],
  ]) {
    const b = (map.bridges || []).find((x) => x.id === id);
    assert.ok(b, id + ' is not in the map');
    if (cls) assert.ok((b.java || '').includes(cls), id + ' has no class: ' + b.java);
  }
});

test('every bridge carries Egyptian synonyms', () => {
  for (const b of map.bridges || []) {
    assert.ok((b.keys || []).length >= 2, 'no synonyms for bridge ' + b.id);
  }
});

test('the model and the voice answer in Egyptian words', () => {
  const brain = (map.bridges || []).find((b) => b.id === 'NovaBrain');
  assert.ok(brain.keys.includes('موديل'), 'NovaBrain has no "موديل" synonym');
  const voice = (map.bridges || []).find((b) => b.id === 'NovaVoice');
  assert.ok(voice.keys.includes('صوت'), 'NovaVoice has no "صوت" synonym');
});

/** الشاشات اللي بتتفتح بدالة openX: لازم تكون في الخريطة، وإلا «فين الإعدادات؟» مالوش جواب. */
const openFns = [...new Set([...page.matchAll(/function (open[A-Z][A-Za-z]*)\(/g)].map((m) => m[1]))];
const openIds = openFns
  .map((fn) => {
    const at = page.indexOf('function ' + fn + '(');
    const body = page.slice(at, at + 400);
    const id = (body.match(/getElementById\(['"]([\w-]+)['"]\)/) || [])[1];
    return id ? { fn, id } : null;
  })
  .filter(Boolean);

test('every screen an openX function shows is in the map', () => {
  const screens = new Set((map.screens || []).map((s) => s.id));
  const missing = openIds.filter((x) => !screens.has(x.id)).map((x) => x.fn + '→' + x.id);
  assert.deepEqual(missing, [], 'screens opened by a function but missing from the map: ' + missing.join(', '));
  assert.ok(openIds.length >= 5, 'the scan only found ' + openIds.length + ' openX functions');
});

test('the three screens that were missing are in, with an Arabic label', () => {
  for (const [id, label] of [['settings', 'الإعدادات'], ['live', 'الشاشة الحية'], ['drawer', 'القائمة الجانبية']]) {
    const sc = (map.screens || []).find((x) => x.id === id);
    assert.ok(sc, id + ' is not in the map');
    assert.equal(sc.label, label, id + ' has the wrong label: ' + sc.label);
    assert.ok((sc.keys || []).length >= 2, id + ' has no synonyms');
  }
});

test('the settings people ask about carry an Arabic name, not just the raw key', () => {
  const labelled = (map.settings || []).filter((x) => /\([a-zA-Z]/.test(x.label || ''));
  assert.ok(labelled.length >= 25, 'only ' + labelled.length + ' settings have an Arabic name');
  for (const [id, label] of [
    ['aiBrainTier', 'حجم الموديل'],
    ['novaOffline', 'بدون نت'],
    ['aiProvider', 'مزود الذكاء'],
    ['aiPray', 'الصلاة'],
  ]) {
    const sc = (map.settings || []).find((x) => x.id === id);
    assert.ok(sc, id + ' is not in the map');
    assert.ok(sc.label.includes(label), id + ' has no Arabic name: ' + sc.label);
    assert.ok(sc.label.includes(id), id + ' lost its raw key');
  }
});

test('الويدجت جوه الخريطة بملفاته، وبيقول حالة بس', () => {
  const parts = map.parts || [];
  const w = parts.find((p) => p.id === 'NovaWidget');
  assert.ok(w, 'the widget is not in the map');
  assert.ok(/حالة بس/.test(w.label), 'the widget line does not say it shows a state only: ' + w.label);
  assert.ok(!/آخر رد|نص الرد/.test(w.label), 'the widget line promises reply text');
  assert.ok(readFileSync(new URL('../' + w.where, import.meta.url), 'utf8').length > 0, 'the widget file is gone: ' + w.where);
});
