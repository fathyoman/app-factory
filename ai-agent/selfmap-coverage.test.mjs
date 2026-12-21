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
