// An approval has to be about the question that was asked, in time. The token travels from the
// native side, through the dialog, back with the answer; the answer path refuses anything else.
//
// Run: node --test ai-agent/nova-gate-ticket.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const here = new URL('.', import.meta.url);
const main = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', here), 'utf8');
const dialog = fs.readFileSync(new URL('./gate-dialog.js', here), 'utf8');
const actions = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/engine/NovaActions.kt', here), 'utf8');
const ticket = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/engine/GateTicket.kt', here), 'utf8');

test('the question carries a token and an end time', () => {
  assert.ok(main.includes('o.put("token", ask.getToken())'), 'the page is not told the token');
  assert.ok(main.includes('o.put("expiresAt", ask.getExpiresAt())'), 'the page is not told when it ends');
});

test('the answer goes back with the token, not with the number alone', () => {
  assert.ok(dialog.includes('A.gateAnswer(q.id, how, q.token'), 'the dialog answers without the token');
  assert.ok(/gateAnswer\(String id, String answer, String token\)/.test(main), 'the bridge still takes two arguments');
  assert.ok(main.includes('NovaGate.answer(id, token == null ? "" : token, a)'), 'the bridge drops the token');
});

test('the native side refuses a token that is not this question, or one that came too late', () => {
  assert.ok(actions.includes('GateTicket.accepts(p.ticket, token, now())'), 'the answer is not checked against the ticket');
  assert.ok(ticket.includes('const val TTL_MS'), 'there is no expiry');
  assert.ok(actions.includes('fun pruneExpired()'), 'expired questions are never dropped');
});

test('the hash is over the action the user was shown', () => {
  assert.ok(ticket.includes('GateTicket.hash(action.id, resource, args)') || ticket.includes('fun hash(id: String, resource: String, args: Map<String, String>)'),
    'the hash does not cover the action');
});
