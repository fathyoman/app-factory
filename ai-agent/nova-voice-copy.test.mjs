// The copy button must never look dead: with no report yet it says what to do first.
//
// Run: node --test ai-agent/nova-voice-copy.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function extract(name) {
  const re = new RegExp('(?:^|\\n)function ' + name + '\\s*\\(', 'g');
  const m = re.exec(page);
  assert.ok(m, 'not found: ' + name);
  let i = page.indexOf('{', m.index + m[0].length - 1);
  let depth = 0;
  for (; i < page.length; i++) {
    const c = page[i];
    if (c === '{') { depth++; } else if (c === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return page.slice(m.index + 1, i);
}

function run(text) {
  const copied = [];
  const msg = { style: {}, textContent: '' };
  const toast = [];
  const rep = { textContent: text };
  const ctx = {
    vsRep: () => rep,
    document: { getElementById: (id) => (id === 'vlMsg' ? msg : null) },
    navigator: { clipboard: { writeText: (t) => { copied.push(t); return Promise.resolve(); } } },
    window: { Android: { toast: (t) => toast.push(t) } },
    Android: { toast: (t) => toast.push(t) },
    console: { log() {} },
  };
  vm.createContext(ctx);
  vm.runInContext(extract('vsCopy'), ctx);
  ctx.vsCopy();
  return { copied, msg, toast };
}

test('with no report yet it says what to press, and copies nothing', () => {
  const r = run('');
  assert.equal(r.copied.length, 0);
  assert.match(r.msg.textContent, /فحص الأصوات/);
  assert.equal(r.msg.style.display, 'block');
  assert.equal(r.toast.length, 1);
});

test('with a report it copies the report and leaves the note alone', () => {
  const r = run('سطر تقرير');
  assert.equal(r.copied.length, 1);
  assert.equal(r.copied[0], 'سطر تقرير');
  assert.equal(r.toast.length, 0);
});

test('when the clipboard refuses, the report is shown so it can be copied by hand', () => {
  const msg = { style: {}, textContent: '' };
  const rep = { textContent: 'سطر تقرير', style: {} };
  const toasts = [];
  const ctx = {
    vsRep: () => rep,
    document: { getElementById: (id) => (id === 'vlMsg' ? msg : null), execCommand: () => false, createRange: () => ({ selectNodeContents() {} }), getSelection: () => ({ removeAllRanges() {}, addRange() {} }) },
    navigator: { clipboard: { writeText: () => Promise.reject(new Error('denied')) } },
    window: { Android: { toast: (t) => toasts.push(t) } },
    Android: { toast: (t) => toasts.push(t) },
    console: { log() {} },
  };
  vm.createContext(ctx);
  vm.runInContext(extract('vsCopy'), ctx);
  ctx.vsCopy();
  return Promise.resolve().then(() => Promise.resolve()).then(() => {
    assert.equal(rep.style.display, 'block', 'the report stayed hidden');
    assert.match(msg.textContent, /اختاره بإيدك/);
  });
});
