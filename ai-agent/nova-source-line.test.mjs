// An answer that came from the books must say which book, on the answer itself. Fathy asked for it
// on 23 December (Salma's item 2): the book and the page when it is known, or the passage.
//
// The bridge's citation objects carry book / heading / text / how / via / coverage and no page
// number, so the line never invents one: heading when there is one, the opening of the passage
// when there is not.
//
// Run: node --test ai-agent/nova-source-line.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function src(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at >= 0, name + ' is in the page');
  let depth = 0, i = page.indexOf('{', at);
  for (; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { break; } }
  }
  return page.slice(at, i + 1);
}

function harness() {
  const ctx = { console, JSON, String };
  vm.createContext(ctx);
  vm.runInContext(src('nvSourceLine'), ctx);
  return ctx;
}

test('the book and its heading are what the reader sees', () => {
  const h = harness();
  const line = h.nvSourceLine([{ book: 'إحياء علوم الدين', heading: 'باب العلم' }]);
  assert.equal(line, 'المصدر: إحياء علوم الدين — باب العلم');
});

test('without a heading the opening of the passage is shown', () => {
  const h = harness();
  const line = h.nvSourceLine([{ book: 'الأربعين النووية', heading: '', text: 'إنما الأعمال بالنيات وإنما لكل امرئ ما نوى' }]);
  assert.ok(line.includes('الأربعين النووية'), line);
  assert.ok(line.includes('إنما الأعمال'), line);
  assert.ok(!/صفحة/.test(line), 'no page number is invented: ' + line);
});

test('more than one passage is counted, not hidden', () => {
  const h = harness();
  const line = h.nvSourceLine([{ book: 'أ', heading: 'ب' }, { book: 'ج' }, { book: 'د' }]);
  assert.ok(line.includes('2'), 'it says how many more there are: ' + line);
});

test('no citations, no line', () => {
  const h = harness();
  assert.equal(h.nvSourceLine(null), '');
  assert.equal(h.nvSourceLine([]), '');
});

test('the line is drawn on the answer itself', () => {
  assert.ok(/nvSourceShow\(thinking,nvSourceLine\(bookCites\)\)/.test(page), 'the send path draws it under the reply');
  assert.ok(/nvSrcLine/.test(page), 'it has its own element so a re-render does not stack copies');
});
