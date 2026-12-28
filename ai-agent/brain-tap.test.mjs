// The model switch: a tap must end in one of two things and nothing else. Either the download
// starts, or a line says why it cannot. A switch that slides back with no word is a failure.
//
// The functions are lifted out of the page and run against a small DOM, so what is tested is the
// real tap handler, not a copy of it.
//
// Run: node --test ai-agent/brain-tap.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

/* Function bodies from the page, brace-matched so a nested block cannot cut them short. */
function src(name) {
  const at = page.indexOf('function ' + name + '(');
  if (at < 0) { return ''; } // a missing helper must show up as behaviour, not as a parse error
  let depth = 0, i = page.indexOf('{', at);
  const start = i;
  for (; i < page.length; i++) {
    const c = page[i];
    if (c === '{') depth++;
    else if (c === '}') { depth--; if (depth === 0) break; }
  }
  return page.slice(at, i + 1);
}

function tiers() {
  return [
    { tier: '0.6b', label: 'الأصغر', model: 'Qwen3 0.6B', sizeLabel: '350 ميجا', ramLabel: '1.5 جيجا', diskLabel: '350 ميجا', installed: false, diskFits: true, ramVerdict: 'fits' },
    { tier: '1.7b', label: 'المتوسط', model: 'Qwen3 1.7B', sizeLabel: '1.1 جيجا', ramLabel: '3 جيجا', diskLabel: '1.1 جيجا', installed: false, diskFits: true, ramVerdict: 'short' }
  ];
}

/* A tap harness: the real brainPick/brainRefresh/brainDl, a stub document and a fake bridge. */
function harness(bridge, opts = {}) {
  const said = [];
  const els = {};
  const el = (id) => {
    if (!els[id]) els[id] = { id, innerHTML: '', textContent: '', style: {}, disabled: false, click() {} };
    return els[id];
  };
  const timers = [];
  const ctx = {
    nvWarmSelectedModel: () => {},
    document: { getElementById: (id) => el(id) },
    localStorage: { store: {}, setItem(k, v) { this.store[k] = String(v); }, getItem(k) { return this.store[k] ?? null; }, removeItem(k) { delete this.store[k]; } },
    window: {},
    JSON,
    console,
    setTimeout: (fn) => { timers.push(fn); return timers.length; },
    clearTimeout: () => {},
    Date,
    String,
    Number,
    isFinite,
    nvSay: (m) => { said.push(String(m)); },
    dbgFacts: null,
    DG: { add() {} },
    NovaTiers: undefined,
    brainLast: null
  };
  /* brainOrder و brainNowLine اتضافوا للصفحة مع إصلاح السويتش، فالهارنس بياخدهم زي الباقي. */
  const code = [src('brainB'), src('brainClean'), src('brainHuman'), src('nvBrainSel'), src('nvBrainSetSel'), src('nvBrainRevert'), src('nvBrainSelName'), src('nvCatSelName'), src('brainSelTier'), src('brainOrder'), src('brainNowLine'), src('brainSmallestFit'), src('brainTierInfo'), src('brainPick'), src('brainTierRow'), src('brainStuck'), src('nvBridgeChosen'), src('nvTierReconcile'), src('nvSelRollback'), src('brainRefresh'), src('brainDl')].join('\n');
  vm.createContext(ctx);
  ctx.window = ctx;
  ctx.globalThis = ctx;
  ctx.NovaBrain = bridge;
  vm.runInContext(code, ctx);
  if (opts.status) bridge.statusJson = opts.status;
  ctx.brainRefresh();
  return {
    ctx,
    said,
    els,
    tap(tier) { ctx.brainPick(tier); while (timers.length) timers.shift()(); },
    refresh() { ctx.brainRefresh(); }
  };
}

/* A bridge that behaves: it saves the tier and reports it back. */
function goodBridge() {
  const state = { tier: '1.7b', downloads: 0, setTier(t) { state.tier = t; } };
  return {
    state,
    setTier: (t) => state.setTier(t),
    download: () => { state.downloads++; },
    statusJson: () => JSON.stringify({
      tier: state.tier, tiers: tiers(), state: 'ABSENT', fileBytes: 0, ready: false,
      engineReady: false, diskFits: true, freeDiskMb: 9000, availRamMb: 3000, totalMemMb: 6000
    })
  };
}

test('a tap on a tier that is not on the phone starts its download', () => {
  const b = goodBridge();
  const h = harness(b);
  h.tap('0.6b');
  assert.equal(b.state.downloads, 1, 'the download never started');
  assert.equal(b.state.tier, '0.6b', 'the pick never reached the engine');
});

test('a tap on a tier that is already on the phone does not download it again', () => {
  const b = goodBridge();
  const list = tiers();
  list[0].installed = true;
  b.statusJson = () => JSON.stringify({ tier: '1.7b', tiers: list, state: 'READY', fileBytes: 900, ready: true, engineReady: true, diskFits: true, freeDiskMb: 9000, availRamMb: 3000, totalMemMb: 6000 });
  const h = harness(b);
  h.tap('0.6b');
  assert.equal(b.state.downloads, 0, 'an installed tier was downloaded again');
  assert.equal(b.state.tier, '0.6b');
});

test('no bridge: the tap says why instead of doing nothing', () => {
  const h = harness({ statusJson: () => JSON.stringify({ tier: '1.7b', tiers: tiers() }) });
  h.tap('0.6b');
  assert.equal(h.said.length, 1, 'a tap with no bridge said nothing');
  assert.match(h.said[0], /مش موجود في النسخة/, 'the line does not say the part is missing: ' + h.said[0]);
});

test('the engine throws: the tap says what it said', () => {
  const b = goodBridge();
  b.setTier = () => { throw new Error('boom'); };
  const h = harness(b);
  h.tap('0.6b');
  assert.equal(h.said.length, 1, 'a throwing bridge said nothing');
  assert.match(h.said[0], /boom/, 'the line does not carry the reason: ' + h.said[0]);
});

test('the engine ignores the pick: the switch keeps the choice and the line says what runs', () => {
  /* العقد اتغيّر بقرار فتحي (٢٢ ديسمبر): «متختار» و«متشغّل» حاجتين. الاختيار بيتحفظ ويفضل ظاهر
     حتى لو المحرك مارضيش يشغّله، والرسالة بتقول السبب والبديل — مش «الموديل ماتغيّرش». */
  const b = goodBridge();
  b.setTier = () => {}; // accepts the call and changes nothing
  const h = harness(b);
  h.tap('0.6b');
  assert.equal(h.said.length, 1, 'the pick was dropped and nothing was said');
  assert.match(h.said[0], /اختيارك اتحفظ: 0\.6b/, 'the line does not say the choice was kept: ' + h.said[0]);
  assert.match(h.said[0], /اللي بيرد فعلاً/, 'the line does not say what is running: ' + h.said[0]);
  assert.ok(!/ماتغيّرش/.test(h.said[0]), 'the line still says the pick did not land: ' + h.said[0]);
});

test('a half-built status says why instead of drawing a list with no tier', () => {
  /* تعليم الأب (٢٦ ديسمبر): الشاشة بتقول السبب بالعربي — مش اسم الاستثناء الخام. */
  const h = harness({ statusJson: () => JSON.stringify({ error: 'IllegalStateException: no pin' }) });
  const stat = h.els['brainStat'];
  const txt = (stat && stat.textContent) || '';
  assert.match(txt, /حالة الموديل رجعت ناقصة/, 'الشاشة مش بتقول إن الحالة ناقصة: ' + txt);
  assert.doesNotMatch(txt, /IllegalStateException|no pin/, 'الشاشة لسه بتعرض نص تقني خام: ' + txt);
});

test('every tap ends in a download or a line: no third state', () => {
  const cases = [
    goodBridge(),
    { statusJson: () => JSON.stringify({ tier: '1.7b', tiers: tiers() }) },
    (() => { const b = goodBridge(); b.setTier = () => { throw new Error('x'); }; return b; })(),
    (() => { const b = goodBridge(); b.setTier = () => {}; return b; })()
  ];
  for (const b of cases) {
    const h = harness(b);
    h.tap('0.6b');
    const downloaded = (b.state && b.state.downloads) || 0;
    assert.ok(downloaded > 0 || h.said.length > 0, 'a tap did nothing and said nothing');
  }
});
