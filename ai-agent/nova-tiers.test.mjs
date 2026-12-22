// The tier list: the running one first, then what is already on the phone, and nothing hidden.
//
// Run: node --test ai-agent/nova-tiers.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const src = fs.readFileSync(new URL('./nova-tiers.js', import.meta.url), 'utf8');
const ctx = vm.createContext({});
vm.runInContext(src + '\n;globalThis.__t=NovaTiers;', ctx);
const T = ctx.__t;

const TIERS = [
  { tier: '4b', label: 'قوي', installed: false, sizeLabel: '2.50 جيجا' },
  { tier: '1.7b', label: 'متوسط', installed: true, sizeLabel: '1.11 جيجا' },
  { tier: '0.6b', label: 'خفيف', installed: false, sizeLabel: '397 ميجا' },
];

test('the running tier comes first', () => {
  const out = T.sort(TIERS, '0.6b');
  assert.equal(out[0].tier, '0.6b');
});

test('then what is already on the phone, then the rest, in their own order', () => {
  const out = T.sort(TIERS, '4b');
  assert.deepEqual(Array.from(out.map((t) => t.tier)), ['4b', '1.7b', '0.6b']);
  const noChosen = T.sort(TIERS, '');
  assert.deepEqual(Array.from(noChosen.map((t) => t.tier)), ['1.7b', '4b', '0.6b']);
});

test('nothing is hidden and nothing is duplicated', () => {
  const out = T.sort(TIERS, '4b');
  assert.equal(out.length, TIERS.length);
  assert.deepEqual(Array.from(new Set(out.map((t) => t.tier))).sort(), ['0.6b', '1.7b', '4b']);
});

test('a broken tier entry does not break the list', () => {
  const out = T.sort([null, { label: 'بلا معرف' }, { tier: 'x', installed: true }], 'x');
  assert.deepEqual(Array.from(out.map((t) => t.tier)), ['x']);
  assert.deepEqual(Array.from(T.sort(null, 'x')), []);
});

test('the badge says downloaded, or how big the download is', () => {
  assert.equal(T.badge({ installed: true }), 'متزّل');
  assert.equal(T.badge({ installed: false, sizeLabel: '397 ميجا' }), 'مش متزّل · 397 ميجا');
  assert.equal(T.badge(null), '');
});

// The page has to use the order and the badge, not just own the module.
test('the brain screen sorts the tiers and marks what is on the phone', () => {
  const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  assert.ok(page.includes('<script src="nova-tiers.js"></script>'), 'the module is not loaded');
  /* الترتيب بقى على الاختيار المحفوظ (brainSelTier) مش على الحجم اللي المحرك قدر يشغّله —
     ده قرار فتحي ٢٢ ديسمبر: «متختار» حاجة و«متشغّل» حاجة. */
  assert.ok(/NovaTiers\.sort\(j\.tiers,_sel\)/.test(page), 'the screen does not sort the tiers by the saved choice');
  assert.ok(page.includes('NovaTiers.badge(t)'), 'the row does not say whether the file is on the phone');
});
