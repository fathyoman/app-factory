// A 1.7B model on a phone that does not have the RAM for it must not leave the screen saying
// "بيفكر" for ever. Fathy asked on 23 December: is there a limit that answers instead of waiting,
// does the app say the tier is too big before the wait, and does it speak up when the engine takes
// longer than N seconds. What is held here is those three answers, as the page really runs them.
//
// Run: node --test ai-agent/nova-slow-model.test.mjs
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

function harness(brain) {
  const ctx = { window: { __nvLastBrain: brain }, console, JSON, String, Date, Math };
  vm.createContext(ctx);
  vm.runInContext(src('nvTierVerdict') + '\n' + src('nvSlowNote') + '\n' + src('nvThinkNote'), ctx);
  return ctx;
}

const SHORT = { ramVerdict: 'short', tierLabel: '1.7B', runTierLabel: '1.7B', needRamLabel: '3 جيجا', availRamMb: 2200 };
const NEVER = { ramVerdict: 'never', tierLabel: '1.7B', runTierLabel: '1.7B', needRamLabel: '8 جيجا', availRamMb: 2200 };
const FITS = { ramVerdict: 'fits', tierLabel: '0.6B', runTierLabel: '0.6B', needRamLabel: '1.5 جيجا', availRamMb: 2200 };

test('a tier that does not fit is named before the wait, with the numbers', () => {
  const h = harness(SHORT);
  const v = h.nvTierVerdict(SHORT);
  assert.ok(v.includes('1.7B'), 'the tier is named: ' + v);
  assert.ok(v.includes('3 جيجا'), 'what it needs is named: ' + v);
  assert.ok(v.includes('2200'), 'what is free is named: ' + v);
  assert.ok(/بطيء|مش هيرد/.test(v), 'the consequence is said plainly: ' + v);
  assert.ok(v.includes('أصغر'), 'it says what to do instead: ' + v);
});

test('a tier bigger than the whole phone says it will never answer', () => {
  const h = harness(NEVER);
  const v = h.nvTierVerdict(NEVER);
  assert.ok(v.includes('مش هيرد'), v);
});

test('a tier that fits says nothing at all', () => {
  const h = harness(FITS);
  assert.equal(h.nvTierVerdict(FITS), '', 'no warning when there is nothing to warn about');
  assert.equal(h.nvTierVerdict({}), '', 'no state, no invented warning');
  assert.equal(h.nvTierVerdict(null), '');
});

test('the note under the bubble changes as the wait gets long', () => {
  const h = harness(SHORT);
  const at20 = h.nvSlowNote(20);
  const at60 = h.nvSlowNote(60);
  assert.ok(at20.includes('لسه بيحسب'), at20);
  assert.ok(at20.includes('1.7B'), 'the running tier is named: ' + at20);
  assert.ok(at60.includes('60'), at60);
  assert.ok(/افحص المحرك|مفيش ولا توكن/.test(at60), 'after a minute it reports and points at the probe: ' + at60);
  assert.notEqual(at20, at60);
});

test('the note survives the bubble being updated every half second', () => {
  // the dots live in their own span, so the note is not wiped by the counter
  const made = [];
  const noteEl = { className: '', style: { cssText: '' }, textContent: '' };
  const bubble = {
    children: [],
    querySelector(sel) { return sel === '.nvThinkNote' ? (made.length ? noteEl : null) : null; },
    appendChild(el) { made.push(el); this.children.push(el); return el; },
  };
  const h = harness(SHORT);
  h.document = { createElement: () => noteEl };
  h.nvThinkNote(bubble, 'first line');
  assert.equal(noteEl.textContent, 'first line');
  h.nvThinkNote(bubble, 'second line');
  assert.equal(noteEl.textContent, 'second line', 'one note, updated in place');
  assert.equal(made.length, 1, 'the note is created once, not every tick');
});

test('the send path uses them: state read once, note on the bubble, timeout carries the verdict', () => {
  assert.ok(/nvTierVerdict\(_bj\)/.test(page), 'the verdict is worked out from the state before the wait');
  assert.ok(/__nvLastBrain\s*=\s*_bj/.test(page), 'the same numbers are kept for the note during the wait');
  assert.ok(/_sec===20\|\|_sec===60/.test(page), 'the bubble speaks at 20s and 60s');
  assert.ok(/nvThinkDots/.test(page), 'the counter writes to its own span, not over the whole bubble');
  const to = page.slice(page.indexOf("kind==='TIMEOUT'"), page.indexOf("kind==='TIMEOUT'") + 400);
  assert.ok(to.includes('nvTierVerdict'), 'the timeout sentence carries the verdict: ' + to.slice(0, 160));
});

test('the wait itself is shortened when the tier cannot answer', () => {
  const make = (brain) => {
    const ctx = {
      window: {}, console, JSON, String, Date, Math,
      TEXTGEN_MS: 90000, BRAIN_LOAD_MS: 70000, NEVER_RAM_MS: 30000,
      brainB: () => ({ statusJson: () => JSON.stringify(brain) }),
    };
    vm.createContext(ctx);
    vm.runInContext(src('localBudget'), ctx);
    return ctx.localBudget();
  };
  assert.equal(make({ ramVerdict: 'never', engineReady: false }), 30000, 'a model bigger than the phone gets 30s, not 160');
  assert.equal(make({ ramVerdict: 'short', engineReady: false }), 90000, 'a short-RAM tier does not get the cold-load extension');
  assert.equal(make({ ramVerdict: 'fits', engineReady: false }), 160000, 'a tier that fits keeps the full budget');
  assert.equal(make({ ramVerdict: 'fits', engineReady: true }), 90000, 'a warm engine keeps the text budget');
});
