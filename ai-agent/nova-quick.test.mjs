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
  assert.deepEqual([...Q.intents()].sort(), ['date', 'day', 'time']);
});
