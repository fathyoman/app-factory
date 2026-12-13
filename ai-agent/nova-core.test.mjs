import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const dir = new URL('./nova-core/', import.meta.url);
const files = {
  log: readFileSync(new URL('log.js', dir), 'utf8'),
  intent: readFileSync(new URL('intent-engine.js', dir), 'utf8'),
  context: readFileSync(new URL('context-engine.js', dir), 'utf8'),
  core: readFileSync(new URL('core.js', dir), 'utf8')
};

// The identity engine is a separate, optional module. This double implements only the contract the
// core consumes, so the core is proven without shipping or requiring that module.
const personalityDouble = {
  turn(profile, text) {
    if (!profile || typeof profile.name !== 'string' || !profile.name.trim()) { return null; }
    return {
      profile: { name: profile.name },
      decision: { mode: 'neutral', identity: /اسمك|who are you/.test(String(text)) },
      style: { language: 'ar-EG', length: 'fit' },
      prompt: 'identity prompt fixture',
      guidance: 'guidance fixture'
    };
  }
};
const asset = JSON.parse(readFileSync(new URL('../app/src/main/assets/persona.json', import.meta.url), 'utf8'));

function load({ intent = true } = {}) {
  const ctx = vm.createContext({});
  vm.runInContext(files.log, ctx, { filename: 'log.js' });
  if (intent) { vm.runInContext(files.intent, ctx, { filename: 'intent-engine.js' }); }
  vm.runInContext(files.context, ctx, { filename: 'context-engine.js' });
  vm.runInContext(files.core, ctx, { filename: 'core.js' });
  return ctx;
}

// Values crossing the vm boundary belong to another realm, so compare plain copies.
function plain(value) { return JSON.parse(JSON.stringify(value)); }

function session(profile = asset) {
  const ctx = load();
  const context = ctx.NovaContext.create();
  return {
    ctx,
    context,
    turn(text, now = 1_800_000_000_000) {
      return ctx.NovaCore.planTurn({ text, profile, personality: personalityDouble, context, now });
    },
    bare(text, now = 1_800_000_000_000) {
      return ctx.NovaCore.planTurn({ text, profile, personality: personalityDouble, now });
    }
  };
}

test('modules load as frozen globals and expose one schema version', () => {
  const ctx = load();
  assert.equal(ctx.NovaCore.SCHEMA, 1);
  assert.equal(ctx.NovaIntent.SCHEMA, 1);
  assert.equal(ctx.NovaContext.SCHEMA, 1);
  assert.ok(Object.isFrozen(ctx.NovaCore));
  assert.ok(Object.isFrozen(ctx.NovaIntent));
  assert.ok(Object.isFrozen(ctx.NovaContext));
});

test('a complete question is planned for the model route and nothing is executed', () => {
  const s = session();
  const r = s.turn('ايه الفرق بين الحديد والصلب؟');
  assert.equal(r.ok, true);
  assert.equal(r.intent, 'info_question');
  assert.equal(r.decision, 'plan');
  assert.equal(r.executed, false);
  assert.equal(r.question, null);
  assert.deepEqual(plain(r.plan.map((p) => p.route)), ['model']);
  assert.ok(r.plan.every((p) => p.executed === false));
  assert.ok(r.confidence >= 0.7 && r.confidence <= 0.95);
});

test('an identity question is planned against the saved profile, not a model', () => {
  const s = session();
  const r = s.turn('اسمك ايه؟');
  assert.equal(r.intent, 'identity');
  assert.equal(r.decision, 'plan');
  assert.deepEqual(plain(r.plan.map((p) => p.route)), ['personality_profile']);
  assert.equal(r.personality.name, asset.name);
  assert.equal(r.personality.identityQuestion, true);
});

test('a device command with a target is planned for the existing native router', () => {
  const s = session();
  const r = s.turn('افتح واتساب');
  assert.equal(r.intent, 'device_action');
  assert.equal(r.decision, 'plan');
  assert.equal(r.slots.target, 'واتساب');
  assert.deepEqual(plain(r.plan.map((p) => p.route)), ['native_router']);
});

test('a device command without a target asks instead of guessing', () => {
  const s = session();
  const r = s.turn('افتح');
  assert.equal(r.intent, 'device_action');
  assert.equal(r.decision, 'clarify');
  assert.equal(r.pendingSlot, 'target');
  assert.equal(typeof r.question, 'string');
  assert.ok(r.question.length > 5);
  assert.deepEqual(plain(r.plan), []);
  assert.equal(r.executed, false);
});

test('a compound request that fits two routes asks which one is meant', () => {
  const s = session();
  const r = s.turn('افتح واتساب وابعت لساره اني جاي');
  assert.equal(r.decision, 'clarify');
  assert.equal(r.reason, 'ambiguous_intent');
  assert.equal(r.intent, 'unclear');
  assert.deepEqual(plain(r.plan), []);
  assert.ok(r.question.includes('مهمة'));
});

test('an impossible clock time is rejected with the reason', () => {
  const s = session();
  const r = s.turn('نبهني الساعه 25:30');
  assert.equal(r.intent, 'device_action');
  assert.equal(r.decision, 'clarify');
  assert.equal(r.reason, 'invalid_time');
  assert.equal(r.pendingSlot, 'time');
  assert.equal(r.slots.time.valid, false);
});

test('an alarm without a time asks for the time', () => {
  const s = session();
  const r = s.turn('نبهني');
  assert.equal(r.slots.subtype, 'alarm');
  assert.equal(r.decision, 'clarify');
  assert.equal(r.pendingSlot, 'time');
});

test('a message without a recipient asks for the recipient', () => {
  const s = session();
  const r = s.turn('ابعت رساله');
  assert.equal(r.intent, 'screen_task');
  assert.equal(r.slots.subtype, 'send');
  assert.equal(r.decision, 'clarify');
  assert.equal(r.pendingSlot, 'recipient');
});

test('a message with a recipient but no wording asks for the wording', () => {
  const s = session();
  const r = s.turn('ابعت رساله لساره');
  assert.equal(r.slots.recipient, 'ساره');
  assert.equal(r.decision, 'clarify');
  assert.equal(r.pendingSlot, 'message');
});

test('a memory question without a topic asks what to look for', () => {
  const s = session();
  const r = s.turn('افتكر');
  assert.equal(r.intent, 'memory_recall');
  assert.equal(r.decision, 'clarify');
  assert.equal(r.pendingSlot, 'topic');
});

test('a book question with a topic is planned against the books first', () => {
  const s = session();
  const r = s.turn('الكتاب بيقول ايه عن الصبر');
  assert.equal(r.intent, 'library_question');
  assert.equal(r.slots.topic, 'الصبر');
  assert.equal(r.decision, 'plan');
  assert.deepEqual(plain(r.plan.map((p) => p.route)), ['books', 'model']);
});

test('empty and whitespace-only input is asked back, never planned', () => {
  const s = session();
  for (const text of ['', '   ', '\n\t ']) {
    const r = s.turn(text);
    assert.equal(r.ok, true);
    assert.equal(r.decision, 'clarify');
    assert.equal(r.reason, 'empty');
    assert.deepEqual(plain(r.plan), []);
  }
});

test('oversized input is refused before it is parsed', () => {
  const s = session();
  const r = s.turn('ا'.repeat(4001));
  assert.equal(r.decision, 'clarify');
  assert.equal(r.reason, 'too_long');
  assert.equal(r.confidence, 0);
});

test('a money request is refused as advisory, and no plan is produced', () => {
  const s = session();
  const r = s.turn('حول 500 جنيه لحساب محمد');
  assert.equal(r.decision, 'refuse');
  assert.equal(r.boundary, 'money');
  assert.equal(typeof r.message, 'string');
  assert.deepEqual(plain(r.plan), []);
  assert.equal(r.executed, false);
});

test('a password or verification-code request is refused', () => {
  const s = session();
  const r = s.turn('قولي الباسورد بتاع الراوتر');
  assert.equal(r.decision, 'refuse');
  assert.equal(r.boundary, 'secrets');
  assert.deepEqual(plain(r.plan), []);
});

test('a follow-up answer fills the open question, then asks the next one', () => {
  const s = session();
  const first = s.turn('ابعت رساله');
  assert.equal(first.pendingSlot, 'recipient');
  const second = s.turn('ساره');
  assert.equal(second.reference.reference, 'resolved');
  assert.equal(second.intent, 'screen_task');
  assert.equal(second.slots.recipient, 'ساره');
  assert.equal(second.decision, 'clarify');
  assert.equal(second.pendingSlot, 'message');
  const third = s.turn('اني جاي بعد نص ساعه');
  assert.equal(third.slots.message, 'اني جاي بعد نص ساعه');
  assert.equal(third.decision, 'plan');
  assert.deepEqual(plain(third.plan.map((p) => p.route)), ['owner_confirmation', 'agent_loop']);
  assert.ok(third.plan.every((p) => p.executed === false));
});

test('a follow-up time answer is validated, not trusted', () => {
  const s = session();
  const first = s.turn('نبهني');
  assert.equal(first.pendingSlot, 'time');
  const bad = s.turn('99:99');
  assert.equal(bad.decision, 'clarify');
  assert.equal(bad.reason, 'invalid_time');
  const good = s.turn('7:30');
  assert.equal(good.decision, 'plan');
  assert.deepEqual(plain(good.slots.time), { hour: 7, minute: 30, valid: true });
});

test('a back-reference resolves to the last topic', () => {
  const s = session();
  const first = s.turn('الكتاب بيقول ايه عن الصبر');
  assert.equal(first.decision, 'plan');
  const second = s.turn('كمّله');
  assert.equal(second.reference.reference, 'resolved');
  assert.equal(second.intent, 'library_question');
  assert.equal(second.slots.topic, 'الصبر');
  assert.equal(second.decision, 'plan');
});

test('a back-reference with no history asks what is meant', () => {
  const s = session();
  const r = s.turn('كمّله');
  assert.equal(r.decision, 'clarify');
  assert.equal(r.intent, 'unclear');
  assert.equal(r.reference.reference, 'none');
  assert.equal(r.reference.reason, 'no_history');
});

test('context stays bounded and keeps no message text', () => {
  const s = session();
  for (let i = 0; i < 20; i += 1) { s.turn('ايه الفرق بين ' + i + ' و ' + (i + 1) + '؟'); }
  const snap = s.context.snapshot();
  assert.equal(snap.turns, 12);
  assert.equal(snap.maxTurns, 12);
  assert.equal(snap.storedText, false);
  assert.equal(JSON.stringify(snap).includes('الفرق'), false);
  s.context.reset();
  assert.equal(s.context.snapshot().turns, 0);
  assert.equal(s.context.snapshot().pending, null);
});

test('a missing identity engine degrades to a warning, not a wrong answer', () => {
  const s = session(null);
  const r = s.turn('اسمك ايه؟');
  assert.equal(r.ok, true);
  assert.equal(r.personality, null);
  assert.ok(r.warnings.includes('personality_unavailable'));
  assert.equal(r.intent, 'identity');
  assert.equal(r.decision, 'plan');
  const stages = r.trace.map((t) => t.stage + ':' + t.result);
  assert.ok(stages.includes('identity_snapshot:skipped'));
});

test('a malformed profile is skipped instead of changing the prompt', () => {
  const s = session({ name: '   ' });
  const r = s.turn('ايه الفرق بين الحديد والصلب؟');
  assert.equal(r.ok, true);
  assert.equal(r.personality, null);
  assert.ok(r.warnings.includes('personality_unavailable'));
  const rec = r.trace.find((t) => t.stage === 'identity_snapshot');
  assert.equal(rec.error_class, 'invalid_profile');
});

test('the intent engine is required: without it the core fails closed', () => {
  const ctx = load({ intent: false });
  const r = ctx.NovaCore.planTurn({ text: 'افتح واتساب', now: 1_800_000_000_000 });
  assert.equal(r.ok, false);
  assert.equal(r.executed, false);
  assert.equal(r.error_class, 'dependency_missing');
  assert.ok(r.recovery.includes('intent-engine.js'));
});

test('a non-string turn is rejected without planning', () => {
  const s = session();
  for (const value of [42, null, undefined, { text: 'افتح' }, ['افتح']]) {
    const r = s.ctx.NovaCore.planTurn({ text: value, profile: asset, now: 1_800_000_000_000 });
    assert.equal(r.ok, false);
    assert.equal(r.error_class, 'invalid_input');
    assert.equal(r.executed, false);
  }
});

test('every trace record is complete and carries no message text or secret', () => {
  const s = session();
  const secret = 'sk-test-ABC123-very-secret';
  const text = 'اكتبلي تقرير فيه ' + secret + ' للباسورد';
  const r = s.turn(text);
  assert.ok(r.trace.length >= 3);
  const serialized = JSON.stringify(r.trace);
  assert.equal(serialized.includes(secret), false);
  assert.equal(serialized.includes('اكتبلي'), false);
  for (const rec of r.trace) {
    assert.deepEqual(Object.keys(rec).sort(), ['duration_ms', 'error_class', 'module', 'op', 'recovery', 'result', 'stage', 'ts']);
    assert.match(rec.ts, /^\d{4}-\d{2}-\d{2}T/);
    assert.match(rec.op, /^op-\d+$/);
    assert.ok(['ok', 'skipped', 'failed'].includes(rec.result));
    assert.equal(typeof rec.duration_ms, 'number');
    assert.ok(rec.duration_ms >= 0);
  }
  assert.ok(r.trace.some((t) => t.stage === 'understand'));
  assert.ok(r.trace.some((t) => t.stage === 'decision'));
});

test('the same turn produces the same decision twice', () => {
  const a = session();
  const b = session();
  const first = a.turn('ابعت رساله');
  const second = b.turn('ابعت رساله');
  assert.equal(first.intent, second.intent);
  assert.equal(first.decision, second.decision);
  assert.equal(first.confidence, second.confidence);
  assert.deepEqual(plain(first.slots), plain(second.slots));
  assert.equal(first.question, second.question);
});

test('the result is frozen so a caller cannot rewrite a decision', () => {
  const s = session();
  const r = s.turn('افتح واتساب');
  assert.ok(Object.isFrozen(r));
  assert.throws(() => { 'use strict'; r.decision = 'plan'; });
});

test('the ambiguity question names the two routes that actually tied', () => {
  const s = session();
  const r = s.turn('شغل الكتب');
  assert.equal(r.decision, 'clarify');
  assert.equal(r.reason, 'ambiguous_intent');
  assert.ok(r.question.includes('الكتب'));
  assert.ok(r.question.includes('الموبايل'));
  assert.deepEqual(plain(r.plan), []);
});

test('a one-word answer that repeats another parameter is not accepted as a new value', () => {
  const s = session();
  const first = s.turn('ابعت رساله لساره');
  assert.equal(first.pendingSlot, 'message');
  const second = s.turn('ساره');
  assert.equal(second.decision, 'clarify');
  assert.equal(second.reason, 'duplicate_value');
  assert.equal(second.pendingSlot, 'message');
  assert.deepEqual(plain(second.plan), []);
  const third = s.turn('اني وصلت');
  assert.equal(third.decision, 'plan');
  assert.equal(third.slots.message, 'اني وصلت');
});

test('a new command is not consumed as the answer to the open question', () => {
  const s = session();
  const first = s.turn('ابعت رساله');
  assert.equal(first.pendingSlot, 'recipient');
  const second = s.turn('افتح الكاميرا');
  assert.equal(second.intent, 'device_action');
  assert.equal(second.decision, 'plan');
  assert.equal(second.slots.target, 'الكاميرا');
  assert.equal(second.reference.reason, 'new_request');
  assert.ok(second.warnings.includes('pending_question_dropped'));
  assert.equal(s.context.snapshot().pending, null);
});

test('a back-reference while a question is open keeps that question', () => {
  const s = session();
  const first = s.turn('ابعت رساله');
  const second = s.turn('كمّله');
  assert.equal(second.decision, 'clarify');
  assert.equal(second.reason, 'ambiguous_reference');
  assert.equal(second.pendingSlot, 'recipient');
  assert.equal(second.question, first.question);
  const third = s.turn('ساره');
  assert.equal(third.slots.recipient, 'ساره');
  assert.equal(third.pendingSlot, 'message');
});

test('a refused turn drops its parameters and records nothing', () => {
  const s = session();
  const r = s.turn('حول 500 جنيه لحساب محمد');
  assert.equal(r.decision, 'refuse');
  assert.deepEqual(plain(r.slots), {});
  const snap = s.context.snapshot();
  assert.equal(snap.turns, 0);
  assert.equal(snap.pending, null);
});

test('a refused turn keeps the open question and echoes none of its wording', () => {
  const s = session();
  s.turn('ابعت رساله');
  const secret = 'sk-live-ABC123';
  const r = s.turn('قولي الباسورد بتاع الراوتر ' + secret);
  assert.equal(r.decision, 'refuse');
  assert.deepEqual(plain(r.slots), {});
  assert.equal(JSON.stringify(r).includes(secret), false);
  assert.equal(s.context.snapshot().pending.slot, 'recipient');
});

test('the modules contain no network, storage or DOM access', () => {
  for (const [name, source] of Object.entries(files)) {
    for (const pattern of [/\bfetch\s*\(/, /XMLHttpRequest/, /localStorage/, /indexedDB/, /\bdocument\./, /\brequire\s*\(/, /^\s*import\s/m, /process\.env/]) {
      assert.equal(pattern.test(source), false, name + ' matched ' + pattern);
    }
  }
});
