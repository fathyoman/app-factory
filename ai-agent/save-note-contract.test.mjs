/* Contract tests for real save_note storage behavior.
 * Run: node --test ai-agent/save-note-contract.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function branch(startMarker) {
  const at = page.indexOf(startMarker);
  assert.ok(at >= 0, 'save_note branch exists');
  let depth = 0, opened = false;
  for (let i = page.indexOf('{', at); i < page.length; i++) {
    if (page[i] === '{') { depth++; opened = true; }
    else if (page[i] === '}') {
      depth--;
      if (opened && depth === 0) return page.slice(at, i + 1);
    }
  }
  throw new Error('save_note branch is not balanced');
}

const saveBranch = branch("if(name==='save_note'){");

function run(args, initialRaw, behavior = {}) {
  const store = {};
  if (initialRaw !== undefined) store.aiNotes = initialRaw;
  let writes = 0;
  const localStorage = {
    getItem(key) {
      if (behavior.readAfterWrite !== undefined && writes > 0) return behavior.readAfterWrite;
      return Object.prototype.hasOwnProperty.call(store, key) ? store[key] : null;
    },
    setItem(key, value) {
      writes++;
      if (behavior.failWrite) {
        const error = new Error('storage full');
        error.name = 'QuotaExceededError';
        throw error;
      }
      store[key] = value;
    },
  };
  const context = {
    localStorage,
    Date: { now: () => 123456 },
    JSON,
    String,
    Array,
    nvToolOk: text => ({ ok: true, code: 'ok', text }),
    nvToolFail: (code, text) => ({ ok: false, code, text }),
  };
  const fn = (awaitless => awaitless); // keeps the test harness free of browser globals
  void fn;
  const vm = requireVm();
  const sandbox = vm.createContext(context);
  const execute = vm.runInContext('(function(args){var name="save_note";' + saveBranch + '})', sandbox);
  return { result: execute(args), store, writes };
}

function requireVm() {
  return vmModule;
}
import vmModule from 'node:vm';

test('empty input is rejected and storage is untouched', () => {
  const r = run({ text: '   ' });
  assert.equal(r.result.ok, false);
  assert.equal(r.result.code, 'bad_args');
  assert.equal(r.writes, 0);
});

test('success is returned only after exact read-back verification', () => {
  const r = run({ text: 'موعد مراجعة المصنع' });
  assert.equal(r.result.ok, true);
  assert.equal(r.result.code, 'ok');
  assert.match(r.result.text, /تم التحقق/);
  const notes = JSON.parse(r.store.aiNotes);
  assert.deepEqual(notes, [{ ts: 123456, text: 'موعد مراجعة المصنع' }]);
});

test('malformed existing data is preserved and reported as failure', () => {
  const original = '{broken json';
  const r = run({ text: 'ملاحظة جديدة' }, original);
  assert.equal(r.result.ok, false);
  assert.equal(r.result.code, 'tool_error');
  assert.equal(r.store.aiNotes, original);
  assert.equal(r.writes, 0);
});

test('an invalid existing note shape is preserved', () => {
  const original = JSON.stringify([{ ts: 1 }]);
  const r = run({ text: 'ملاحظة جديدة' }, original);
  assert.equal(r.result.ok, false);
  assert.equal(r.store.aiNotes, original);
  assert.equal(r.writes, 0);
});

test('storage write errors are not reported as success', () => {
  const r = run({ text: 'ملاحظة جديدة' }, '[]', { failWrite: true });
  assert.equal(r.result.ok, false);
  assert.equal(r.result.code, 'tool_error');
});

test('a mismatched read-back is not reported as success', () => {
  const r = run({ text: 'ملاحظة جديدة' }, '[]', { readAfterWrite: '[]' });
  assert.equal(r.result.ok, false);
  assert.equal(r.result.code, 'tool_error');
});

test('the 200-note cap is retained', () => {
  const prior = Array.from({ length: 200 }, (_, i) => ({ ts: i, text: 'old ' + i }));
  const r = run({ text: 'latest' }, JSON.stringify(prior));
  assert.equal(r.result.ok, true);
  const notes = JSON.parse(r.store.aiNotes);
  assert.equal(notes.length, 200);
  assert.equal(notes[0].text, 'old 1');
  assert.equal(notes[199].text, 'latest');
});
