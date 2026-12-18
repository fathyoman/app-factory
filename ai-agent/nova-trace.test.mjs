// One trace per request, from the mic to the last letter. These tests pin the rules the file
// exists for: no text in a trace, bounded size, one id per request, and the voice tail counter
// landing on the same trace as the stages before it.
//
// Run: node --test ai-agent/nova-trace.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const src = fs.readFileSync(path.join(HERE, 'nova-trace.js'), 'utf8');

function load() {
  let clock = 0;
  const ctx = vm.createContext({});
  vm.runInContext(src + '\n;globalThis.__t=NovaTrace;', ctx);
  const T = ctx.__t;
  T.setClock(() => clock);
  return { T, tick: (ms) => { clock += ms; }, set: (v) => { clock = v; } };
}

test('a trace carries the stages in order, timed from the request start', () => {
  const { T, tick } = load();
  const t = T.start('voice');
  tick(120); T.mark(t, 'heard');
  tick(800); T.mark(t, 'model');
  tick(300); T.mark(t, 'first-word');
  T.end(t, 'answered');
  assert.deepEqual(JSON.parse(JSON.stringify(t.stages.map((s) => [s.name, s.ms]))),
    [['heard', 120], ['model', 920], ['first-word', 1220]]);
  assert.equal(t.outcome, 'answered');
  assert.equal(t.totalMs, 1220);
  assert.match(T.line(t), /^t1 voice → answered: heard 120ms ← model 920ms ← first-word 1220ms \| 1220ms$/);
});

test('the voice tail counter is a stage of the same trace, not a separate number', () => {
  const { T } = load();
  const t = T.start('voice');
  T.mark(t, 'first-word');
  T.tail(t, 4.0, 4.2);
  T.end(t, 'spoken');
  const sp = t.stages.find((s) => s.name === 'spoken');
  assert.ok(sp, 'the spoken stage is missing');
  assert.equal(sp.cut, true, '200ms short must be marked as cut');
  assert.match(T.line(t), /spoken .* \(اتقطع\)/);
});

test('a reply that played to its end is marked complete', () => {
  const { T } = load();
  const t = T.start('voice');
  T.tail(t, 4.2, 4.2);
  assert.equal(t.stages[0].cut, false);
  assert.match(T.line(t), /\(كامل\)/);
});

test('no text, no urls, no keys in a trace', () => {
  const { T } = load();
  const t = T.start('typed', { note: 'شوف https://example.com/x?y=1' });
  T.mark(t, 'tool', { arg: 'Bearer abcdefghijklmnopqrstuvwxyz012345' });
  const dump = T.dump();
  assert.ok(!/example\.com/.test(dump), 'a url leaked into the trace');
  assert.ok(!/abcdefghijklmnopqrstuvwxyz012345/.test(dump), 'something key-shaped leaked into the trace');
});

test('the log is bounded', () => {
  const { T } = load();
  for (let i = 0; i < 60; i++) { T.start('typed'); }
  assert.equal(T.list().length, T.limits().traces);
  assert.equal(T.list()[0].id, 't21', 'the oldest traces fell off');
});

test('a stage that arrives after the end is dropped, not appended', () => {
  const { T } = load();
  const t = T.start('voice');
  T.end(t, 'done');
  assert.equal(T.mark(t, 'late'), false);
  assert.equal(t.stages.length, 0);
});

test('a request with no trace never gets one invented for it', () => {
  const { T } = load();
  assert.equal(T.mark(null, 'heard'), false);
  assert.equal(T.tail(null, 1, 1), false);
  assert.equal(T.list().length, 0);
});
