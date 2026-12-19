// The open-tasks reminder is read by a person. When the tool answers with JSON, the reminder used to
// paste the raw text; now it lists the titles.
//
// Run: node --test ai-agent/nova-reminder-format.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function fn(name) {
  const i = page.indexOf('function ' + name + '(');
  assert.ok(i >= 0, name + ' is missing');
  const j = page.indexOf('\n}', i);
  return page.slice(i, j + 2);
}

const proFormat = new Function(fn('proFormat') + '; return proFormat;')();

test('a JSON list of tasks becomes lines, not raw JSON', () => {
  const out = proFormat(JSON.stringify([{ title: 'ادفع فاتورة الكهرباء' }, { title: 'كلم الدكتور' }]));
  assert.equal(out, '• ادفع فاتورة الكهرباء\n• كلم الدكتور');
  assert.ok(!out.includes('{'), 'the JSON braces survived');
});

test('the same list under a tasks key is read too', () => {
  const out = proFormat(JSON.stringify({ tasks: [{ text: 'مهمة واحدة' }] }));
  assert.equal(out, '• مهمة واحدة');
});

test('a long list is cut at eight lines', () => {
  const many = Array.from({ length: 20 }, (_, i) => ({ title: 'مهمة ' + i }));
  const out = proFormat(JSON.stringify(many));
  assert.equal(out.split('\n').length, 8);
});

test('plain text is left as it was, only cut', () => {
  assert.equal(proFormat('مهمتين: واحدة وتانية'), 'مهمتين: واحدة وتانية');
  assert.equal(proFormat('x'.repeat(900)).length, 500);
});

test('nothing to say stays nothing', () => {
  assert.equal(proFormat(''), '');
  assert.equal(proFormat('[]'), '');
});

test('the reminder sends the formatted body', () => {
  const b = fn('proFire');
  assert.ok(b.includes('proFormat(t)'), 'the reminder still sends the raw text');
  assert.ok(b.includes("if(!body){return 'none';}"), 'an empty list still sends a message');
});
