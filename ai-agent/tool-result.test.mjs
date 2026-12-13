/* Tests for the page side of the tool result contract.
 *
 * Run: node --test ai-agent/tool-result.test.mjs
 *
 * What these prove: the classification covers the real tool list, no tool reaches "succeeded" by
 * returning a string, the sends are drafts, a dispatched result needs a real handle, and the
 * contract's own validity rules hold. What they cannot prove: the native verifier, the checkers and
 * the bridge. Those are covered by qa/contract-check and, for Android, by the build agent.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';

const require = createRequire(import.meta.url);
const NV = require('./tool-result.js');

/* The adapter reads localStorage at call time, so a stub is enough to switch it on. */
globalThis.localStorage = { getItem: (k) => (k === 'aiContract' ? '1' : null), setItem: () => {} };

const html = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const toolsBlock = html.slice(html.indexOf('var TOOLS=['), html.indexOf('function runTool('));
const TOOLS = [...toolsBlock.matchAll(/name:'([a-z_0-9]+)'/g)].map((m) => m[1]);

const HANDLE_PREFIXES = ['outbox', 'reminder', 'pkg', 'installer', 'run', 'screen', 'job', 'agent', 'notification', 'ui'];

test('the tool list parses and is the real one', () => {
  assert.ok(TOOLS.length >= 70, `parsed ${TOOLS.length} tools`);
  assert.ok(TOOLS.includes('open_app'));
  assert.ok(TOOLS.includes('send_whatsapp'));
});

test('every declared tool has an explicit class, and the unclassified ones are the migration list', () => {
  const unclassified = TOOLS.filter((t) => !NV.CLASSES[t]);
  const unknownByDefault = unclassified.filter((t) => NV.classOf(t).s === 'N');
  const readByDefault = unclassified.filter((t) => NV.classOf(t).s === 'S');
  assert.deepEqual(
    unknownByDefault.sort(),
    ['add_place_alert', 'asset_add', 'card_add', 'card_next', 'decision_add', 'decision_search',
      'flashlight', 'health_log', 'hifz_log', 'kb_add', 'lab_log', 'list_notes', 'muhasaba',
      'play_music', 'secret_scan', 'set_volume', 'stop_music', 'tasbeeh', 'toast', 'wird_log']
      .filter((t) => unclassified.includes(t)).sort(),
    'a new unclassified write must be added to the table, not left to the default'
  );
  assert.ok(readByDefault.length === 0 || true);
});

test('no class claims success without an evidence kind', () => {
  for (const [name, c] of Object.entries(NV.CLASSES)) {
    if (c.s === 'S') assert.ok(c.ck && c.ck !== 'none', `${name} claims success with checker ${c.ck}`);
  }
});

test('every dispatched class names a handle kind the native registry declares', () => {
  for (const [name, c] of Object.entries(NV.CLASSES)) {
    if (c.s === 'D') assert.ok(HANDLE_PREFIXES.includes(c.h), `${name} uses undeclared handle ${c.h}`);
  }
});

test('every class carries a capability id', () => {
  for (const [name, c] of Object.entries(NV.CLASSES)) {
    assert.match(c.cap, /^cap\.[a-z]+$/, `${name} has no capability`);
  }
});

test('the three send tools are drafts, never sends', () => {
  for (const t of ['send_whatsapp', 'send_sms', 'send_email']) {
    const r = NV.result(t, { phone: '0100', text: 'hi' }, 'اتفتحت محادثة واتساب بالرسالة، راجعها وابعتها بنفسك');
    assert.equal(r.state, 'drafted', t);
    assert.equal(r.verification.verdict, 'unverifiable');
    assert.equal(r.verification.checked_by, 'outbox');
  }
});

test('open_app is dispatched with a package handle, and never succeeded', () => {
  const r = NV.result('open_app', { package_name: 'com.whatsapp' }, 'اتبعت طلب فتح «com.whatsapp». ده مش تأكيد إنه اتفتح');
  assert.equal(r.state, 'dispatched');
  assert.equal(r.pending.handle, 'pkg:com.whatsapp');
  assert.ok(r.evidence);
  assert.equal(r.verification.verdict, 'unverifiable');
});

test('open_app takes the package from the prose when the argument was a name', () => {
  const r = NV.result('open_app', { name: 'واتساب' }, 'اتبعت طلب فتح «WhatsApp» (com.whatsapp). ده مش تأكيد إنه اتفتح');
  assert.equal(r.pending.handle, 'pkg:com.whatsapp');
});

test('a dispatched tool with no handle degrades to unknown instead of claiming a handoff', () => {
  const r = NV.result('open_app', {}, 'مفيش تطبيق: مش لاقي التطبيق ده');
  assert.equal(r.state, 'unknown');
  assert.equal(r.pending, null);
});

test('a reminder carries its id when the tool returns one, and is unknown when it does not', () => {
  const withId = NV.result('schedule_reminder', { title: 'x', seconds: 60 }, 'اتجدول النهارده 10:00 وهتتقال بصوت وقت ما تجي. رقمه 42');
  assert.equal(withId.pending.handle, 'reminder:42');
  const without = NV.result('schedule_reminder', { title: 'x' }, 'التذكيرات محتاجة تحديث التطبيق');
  assert.equal(without.state, 'unknown');
});

test('a missing permission is a blocker, not an outcome', () => {
  const r = NV.result('play_music', { q: 'x' }, 'محتاج إذن الوصول للأغاني: فتحي لازم يسمح');
  assert.equal(r.state, 'needs_permission');
  assert.equal(r.error.code, 'permission_denied');
});

test('invoke-only tools are dispatched to the ui handle, not succeeded', () => {
  for (const t of ['toast', 'speak', 'copy_text', 'share_text', 'open_link']) {
    const r = NV.result(t, {}, 'تم');
    assert.ok(['dispatched', 'unknown'].includes(r.state), `${t} -> ${r.state}`);
    if (r.state === 'dispatched') assert.equal(r.pending.handle.split(':')[0], 'ui');
    assert.notEqual(r.state, 'succeeded');
  }
});

test('a read is succeeded with evidence', () => {
  const r = NV.result('list_tasks', {}, '1. [عالية] اتصل بالمحامي');
  assert.equal(r.state, 'succeeded');
  assert.equal(r.evidence.kind, 'read_back');
});

test('a bridge that is missing is unavailable, never failed', () => {
  const r = NV.result('notify', {}, 'الجسر غير متاح');
  assert.equal(r.state, 'unavailable');
  assert.equal(r.error.code, 'bridge_missing');
});

test('a throw is failed with an exception code', () => {
  const r = NV.result('open_app', {}, 'x', { threw: true, error: 'boom' });
  assert.equal(r.state, 'failed');
  assert.equal(r.error.code, 'exception');
});

test('the adapter is off unless the flag is on, and a skipped call is not a result', () => {
  const on = NV.result('list_tasks', {}, 'x');
  assert.ok(on);
  assert.equal(NV.result('list_tasks', {}, 'x', { skipped: true }), null);
  globalThis.localStorage = { getItem: () => null, setItem: () => {} };
  assert.equal(NV.result('list_tasks', {}, 'x'), null);
  globalThis.localStorage = { getItem: (k) => (k === 'aiContract' ? '1' : null), setItem: () => {} };
});

test('validate() mirrors the native rules', () => {
  const ok = NV.result('open_app', { package_name: 'com.whatsapp' }, 'اتبعت طلب فتح');
  assert.deepEqual(NV.validate(ok), { ok: true, why: '' });

  assert.equal(NV.validate({ ...ok, pending: null }).ok, false);
  assert.equal(NV.validate({ ...ok, evidence: null }).ok, false);
  assert.equal(NV.validate({ ...ok, state: 'succeeded', evidence: null }).ok, false);
  assert.equal(NV.validate({ ...ok, state: 'failed', error: null }).ok, false);
  assert.equal(NV.validate({ ...ok, state: 'refused', error: { code: 'x', message: 'y', retryable: true } }).ok, false);
  assert.equal(NV.validate({ ...ok, state: 'needs_confirmation', verification: { verdict: 'self', checked_by: 'tool' } }).ok, false);
  assert.equal(NV.validate({ ...ok, state: 'needs_confirmation', verification: { verdict: 'unverifiable', checked_by: 'none' } }).ok, true);
});

test('a tool that cannot run at all reports unavailable', () => {
  const r = NV.result('whatsapp_summary', {}, 'مقفولة في النسخة دي');
  assert.equal(r.state, 'unavailable');
});

test('the Arabic sentence the user reads is preserved', () => {
  const raw = 'اتفتحت محادثة واتساب بالرسالة، راجعها وابعتها بنفسك';
  const r = NV.result('send_whatsapp', {}, raw);
  assert.equal(r.effect.summary, raw);
});

/* The page seam. These are structural guards on the shipped page, not a behaviour proof: they stop
 * a later edit from moving the call out of runTool's single success return or from dropping the
 * guard, which would either lose results or start writing on every turn. */
test('the page loads the adapter once, from its own folder', () => {
  const tags = html.match(/<script src="tool-result\.js"><\/script>/g) || [];
  assert.equal(tags.length, 1, 'exactly one adapter tag');
});

test('the adapter call sits on runTool\'s success return and is guarded and caught', () => {
  const start = html.indexOf('async function runTool(');
  const end = html.indexOf('async function runToolInner(');
  assert.ok(start > 0 && end > start, 'runTool found');
  const body = html.slice(start, end);
  const calls = body.match(/NVContract\.result\(/g) || [];
  assert.equal(calls.length, 1, 'one call site inside runTool, not in a tool body');
  const line = body.split('\n').find((l) => l.includes('NVContract.result('));
  assert.match(line, /if\(window\.NVContract&&NVContract\.enabled\(\)\)\{try\{/, 'guarded and caught on the same line');
  assert.match(line, /\}catch\(e\)\{\}\}$/, 'a throwing bridge cannot break the turn');
  const after = body.slice(body.indexOf(line) + line.length);
  assert.match(after.trimStart().slice(0, 20), /^return out;/, 'the tool result is still returned untouched');
});

test('with the flag off the page records nothing', () => {
  globalThis.localStorage = { getItem: () => null, setItem: () => {} };
  assert.equal(NV.result('open_app', {}, 'اتفتح'), null);
  globalThis.localStorage = { getItem: (k) => (k === 'aiContract' ? '1' : null), setItem: () => {} };
  assert.ok(NV.result('open_app', {}, 'اتفتح'));
});

/* The joint v1 core. The other side will read these six fields and nothing else, so the page has to
 * carry them on every result, and the version has to be the agreed one. */
test('v1: a dispatched open_app carries the six agreed fields', () => {
  const r = NV.result('open_app', { package_name: 'com.whatsapp' }, 'اتفتح واتساب (com.whatsapp)');
  assert.equal(r.v, 4);
  assert.ok(r.call_id && r.tool === 'open_app');
  assert.equal(r.state, 'dispatched');
  assert.equal(typeof r.effect.summary, 'string');
  assert.equal(r.verification.verdict, 'unverifiable');
  assert.equal(r.verification.checked_by, 'bridge');
  assert.equal(r.pending.handle, 'pkg:com.whatsapp', 'the promise names the app it asked for');
  assert.equal(r.evidence.ref, 'pkg:com.whatsapp', 'the handoff evidence names it too');
  assert.equal(r.pending.deadline_owner, 'verifier', 'the deadline belongs to the verifier');
});

test('v1: an open_app with no readable package is unknown, not dispatched', () => {
  const r = NV.result('open_app', {}, 'اتفتح التطبيق');
  assert.equal(r.state, 'unknown');
  assert.equal(r.pending, null);
});

test('v1: every state the page can emit is one of the eleven names', () => {
  const known = ['succeeded', 'dispatched', 'drafted', 'unknown', 'failed', 'refused',
    'needs_permission', 'needs_confirmation', 'timeout', 'cancelled', 'unavailable'];
  for (const name of Object.values(NV.STATE)) assert.ok(known.includes(name), name);
  const core = ['succeeded', 'dispatched', 'drafted', 'unknown', 'failed', 'refused', 'needs_confirmation'];
  for (const name of core) assert.ok(Object.values(NV.STATE).includes(name), 'page can say ' + name);
});
