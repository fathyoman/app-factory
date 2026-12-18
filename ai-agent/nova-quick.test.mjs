// Egyptian quick commands are answered from the phone, before any model. These tests pin the two
// rules that matter: a command is the whole question, and nothing here has a side effect.
//
// Run: node --test ai-agent/nova-quick.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const src = fs.readFileSync(path.join(HERE, 'nova-quick.js'), 'utf8');
const ctx = vm.createContext({});
vm.runInContext(src + '\n;globalThis.__q=NovaQuick;', ctx);
const Q = ctx.__q;

const NOW = Date.UTC(2026, 11, 18, 13, 41); // 15:41 in Cairo (UTC+2)
const CAIRO = 120;
const says = (s) => { const r = Q.match(s, NOW, CAIRO); return r ? r.intent : null; };

test('the clock question is answered locally, in Egyptian spellings', () => {
  for (const s of ['الساعة كام', 'الساعه كام', 'الوقت كام', 'الساعة كام دلوقتي', 'كام الساعة؟', 'قولي الساعة']) {
    assert.equal(says(s), 'time', 'not recognised: ' + s);
  }
  const r = Q.match('الساعة كام', NOW, CAIRO);
  assert.match(r.answer, /^الساعة 3:41/, 'expected 15:41 Cairo as 3:41: ' + r.answer);
});

test('the date and the day come from his own clock, not the server time', () => {
  assert.equal(says('النهاردة كام'), 'date');
  assert.equal(says('التاريخ كام'), 'date');
  assert.equal(says('النهاردة يوم ايه'), 'day');
  const d = Q.match('النهاردة كام', NOW, CAIRO);
  assert.match(d.answer, /الجمعة 18 ديسمبر 2026/, 'wrong date: ' + d.answer);
});

test('a question that merely contains the words goes to the model', () => {
  for (const s of [
    'فاتح الساعة كام في الفيديو',
    'الساعة اللي في الصورة شكلها غريبة',
    'انت شايف الساعة دي فين',
    'النهاردة كان يوم طويل وعايز أرتاح',
    'ممكن تقولي إزاي أعمل ريمندر',
  ]) {
    assert.equal(says(s), null, 'wrongly taken as a command: ' + s);
  }
});

test('an empty or blank message matches nothing', () => {
  assert.equal(says(''), null);
  assert.equal(says('   '), null);
});

test('spelling drift does not change the intent', () => {
  assert.equal(Q.norm('السَّاعَةُ كَام'), Q.norm('الساعة كام'));
  assert.equal(says('الوقت ايه'), 'time');
});

test('no command carries a side effect', () => {
  assert.deepEqual([...Q.intents()].sort(), ['alarm', 'battery', 'date', 'day', 'device', 'flashlight', 'network', 'storage', 'time', 'volume']);
});

// --- read-only device facts and arithmetic ---
const FACTS = { battery: 63.4, charging: false, network: 'wifi', wifiName: 'WE_5G', freeGB: 41.26, totalGB: 128, device: 'Pixel 8 / Android 15', alarm: '٧:٣٠ ص' };
const saysWith = (s, f) => { const r = Q.match(s, NOW, CAIRO, f); return r ? r.intent : null; };

test('the battery, the network, the storage and the device are answered from the phone', () => {
  assert.equal(saysWith('البطارية كام', FACTS), 'battery');
  assert.match(Q.match('البطارية كام', NOW, CAIRO, FACTS).answer, /63 في المية/);
  assert.equal(saysWith('النت شغال', FACTS), 'network');
  assert.match(Q.match('الواي فاي', NOW, CAIRO, FACTS).answer, /WE_5G/);
  assert.equal(saysWith('المساحة', FACTS), 'storage');
  assert.match(Q.match('المساحة', NOW, CAIRO, FACTS).answer, /41\.3 جيجا من 128/);
  assert.equal(saysWith('نوع الموبايل', FACTS), 'device');
  assert.equal(saysWith('المنبه', FACTS), 'alarm');
  assert.match(Q.match('المنبه', NOW, CAIRO, { alarm: '' }).answer, /مفيش منبه/);
});

test('a device question with no data on the phone is not answered with a guess', () => {
  assert.equal(saysWith('البطارية كام', {}), null);
  assert.equal(saysWith('المساحة', {}), null);
  assert.equal(saysWith('البطارية كام', null), null);
});

test('an action command is returned as an action, never executed by the matcher', () => {
  const on = Q.match('الفلاش', NOW, CAIRO, {});
  assert.equal(on.intent, 'flashlight');
  assert.deepEqual(JSON.parse(JSON.stringify(on.action)), { name: 'flashlight', arg: 'on' });
  const off = Q.match('طفي الفلاش', NOW, CAIRO, {});
  assert.equal(off.action.arg, 'off');
  const up = Q.match('علي الصوت', NOW, CAIRO, {});
  assert.deepEqual(JSON.parse(JSON.stringify(up.action)), { name: 'volume', arg: 'up' });
  const down = Q.match('وطي الصوت', NOW, CAIRO, {});
  assert.equal(down.action.arg, 'down');
});

test('arithmetic is not a local command any more', () => {
  assert.equal(Q.arith, undefined, 'Fathy asked Nova to stay away from calculations');
  assert.equal(saysWith('كام 12 في 7', FACTS), null, 'a sum must go to the model, not be answered here');
});
