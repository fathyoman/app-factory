// The approval question can be answered from outside the page. A page that runs code cannot forge
// that answer: it comes back as an Intent with the token, and the gate checks it like any other.
//
// Run: node --test ai-agent/nova-gate-outside.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const here = new URL('.', import.meta.url);
const notifier = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/GateNotifier.java', here), 'utf8');
const main = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', here), 'utf8');
const dialog = fs.readFileSync(new URL('./gate-dialog.js', here), 'utf8');

test('the question is shown with two buttons and the token', () => {
  assert.ok(notifier.includes('"موافق"'), 'there is no approve button');
  assert.ok(notifier.includes('"رفض"'), 'there is no reject button');
  assert.ok(notifier.includes('putExtra(EXTRA_TOKEN, token)'), 'the answer would not carry the token');
  assert.ok(notifier.includes('putExtra(EXTRA_ID, id)'), 'the answer would not carry the question id');
});

test('the notification is raised whenever the gate asks', () => {
  assert.ok(main.includes('GateNotifier.show(this, ask.getId(), ask.getToken(), q.text())'),
    'the question stays inside the page');
});

test('an answer from outside goes through the same gate, with the token', () => {
  const b = main.slice(main.indexOf('private void applyGateAnswer(Intent in)'));
  const body = b.slice(0, b.indexOf('\n    }'));
  assert.ok(body.includes('NovaGate.answer(gid, gtok == null ? "" : gtok, a)'), 'the outside answer skips the gate');
  assert.ok(body.includes('GateNotifier.cancel(MainActivity.this)'), 'the notification stays after answering');
  assert.ok(body.includes('__novaGateClose'), 'the page keeps showing a question that was answered');
});

test('both entry points deliver the answer', () => {
  assert.ok(/onNewIntent\(Intent in\)[\s\S]{0,220}applyGateAnswer\(in\)/.test(main), 'a running app ignores the answer');
  assert.ok(main.includes('applyGateAnswer(getIntent())'), 'a cold start ignores the answer');
});

test('the page closes its own dialog when the answer came from outside', () => {
  assert.ok(dialog.includes('window.__novaGateClose = function (id, retry)'), 'nothing closes the dialog');
  assert.ok(dialog.includes('if (!q || q.id !== id) { return; }'), 'it closes a different question');
});

test('a text tool is re-run by the page after an answer from outside', () => {
  const b = main.slice(main.indexOf('private void applyGateAnswer(Intent in)'));
  const body = b.slice(0, b.indexOf('\n    }'));
  assert.ok(body.includes('NovaOutcome.Granted'), 'the outside answer does not notice a one-shot grant');
  assert.ok(body.includes('(granted ? "true" : "false")'), 'the page is not told to retry');
  assert.ok(dialog.includes('if (retry === true) { runAgain(q); }'), 'the page ignores the retry');
});
