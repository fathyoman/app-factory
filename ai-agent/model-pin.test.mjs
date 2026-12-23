// تثبيت الموديل: مين بيرد، وإزاي فتحي يشوف ده قبل الإرسال وبعده.
//
// Run: node --test ai-agent/model-pin.test.mjs
//
// اللي بيتأكد منه فعليًا: قراءة/كتابة المفتاح، إن الترتيب بيتغيّر بالمثبّت، سطر الوجهة اللي بيظهر
// قبل الإرسال، وإن شارة الرد فيها اسم الموديل وبيفتح منها الاختيار. اللي مابيتأكدش منه: إن السطر
// نفسه ظاهر على شاشة موبايل — ده محتاج جهاز.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const page = fs.readFileSync(path.join(HERE, 'index.html'), 'utf8');
const modesSrc = fs.readFileSync(path.join(HERE, 'nova-modes.js'), 'utf8');
const pinSrc = fs.readFileSync(path.join(HERE, 'nova-pin.js'), 'utf8');

/* ===== world =====
 * A fake phone: one provider with a key (Gemini), one without (Groq has a key too here), and a brain
 * that is installed or not. Nothing is invented about the real services: the names come from the same
 * config the page uses (provCfg is copied below, minus the parts that touch the network).
 */
function world(opts) {
  opts = opts || {};
  const store = Object.assign({}, opts.store || {});
  const ctx = {
    console: { log() {} },
    setTimeout: (fn) => 0,
    clearTimeout: () => {},
    nvLog: () => {},
    addStep: () => {},
    nvSay: () => {},
    document: { getElementById: () => null, querySelector: () => null, createElement: () => ({ style: {}, appendChild() {}, setAttribute() {} }), body: { appendChild() {} } },
    localStorage: {
      _d: store,
      getItem(k) { return Object.prototype.hasOwnProperty.call(this._d, k) ? this._d[k] : null; },
      setItem(k, v) { this._d[k] = String(v); },
      removeItem(k) { delete this._d[k]; },
    },
    GMODELS: ['gemini-flash-latest', 'gemini-2.5-pro'],
    OFF: { on: !!opts.offline },
    provCfg(p) {
      const c = {
        gemini: { name: 'Gemini', model: '' },
        groq: { name: 'Groq', model: 'openai/gpt-oss-120b' },
        openrouter: { name: 'OpenRouter', model: 'google/gemma-4-31b-it:free' },
      };
      return c[p];
    },
    usable(p) { return (opts.usable || ['gemini', 'groq']).indexOf(p) >= 0; },
    buildOrder() { return (opts.order || ['gemini', 'groq']).slice(); },
    nvMode() { return opts.mode || 'auto'; },
    nvSetMode(m) { store.aiModelMode = m; return m; },
    NovaBrain: opts.brain === null ? undefined : {
      statusJson() {
        return JSON.stringify({
          ready: !!opts.brainReady,
          fileBytes: opts.brainReady ? 1234 : 0,
          state: opts.brainReady ? 'READY' : 'ABSENT',
          tier: '1.7b',
          tiers: [{ tier: '0.6b', installed: false }, { tier: '1.7b', installed: !!opts.brainReady }],
        });
      }
    }
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  vm.runInContext(modesSrc, ctx);
  vm.runInContext(pinSrc, ctx);
  return ctx;
}

/* ===== اللي بيتخزن ===== */
test('a pin is a provider, or a provider and a model, and nothing else', () => {
  const w = world();
  assert.deepEqual(w.NovaPin.get(), null, 'no key means no pin');
  w.localStorage.setItem('aiModelPin', 'local:1.7b');
  assert.equal(w.NovaPin.get().provider, 'local');
  assert.equal(w.NovaPin.get().model, '1.7b');
  w.localStorage.setItem('aiModelPin', 'gemini:gemini-flash-latest');
  assert.equal(w.NovaPin.get().provider, 'gemini');
  assert.equal(w.NovaPin.get().model, 'gemini-flash-latest');
  w.localStorage.setItem('aiModelPin', 'openai-legacy');
  assert.equal(w.NovaPin.get(), null, 'a provider this build does not know is not a pin');
});

test('a pinned Gemini model that Google no longer lists falls back to the provider, not to a dead name', () => {
  const w = world();
  w.localStorage.setItem('aiModelPin', 'gemini:gemini-1.0-retired');
  assert.equal(w.NovaPin.get().provider, 'gemini');
  assert.equal(w.NovaPin.get().model, '', 'a retired model name survived as the pin');
});

test('setting a pin saves it and switching it off clears the key', () => {
  const w = world();
  w.NovaPin.set('groq', 'openai/gpt-oss-120b');
  assert.equal(w.localStorage.getItem('aiModelPin'), 'groq:openai/gpt-oss-120b');
  w.NovaPin.clear();
  assert.equal(w.localStorage.getItem('aiModelPin'), null);
});

test('the pin is the first provider in the order, in every mode', () => {
  const w = world({ store: { aiModelPin: 'groq' } });
  const order = ['gemini', 'groq'];
  const pin = w.NovaPin.get().provider;
  const pinned = [pin].concat(order.filter((p) => p !== pin));
  assert.deepEqual([...w.NovaModes.plan('single', pinned)], ['groq']);
  assert.deepEqual([...w.NovaModes.plan('auto', pinned)], ['groq', 'gemini']);
  assert.deepEqual([...w.NovaModes.plan('group', pinned)], ['groq', 'gemini']);
});

/* ===== سطر الوجهة: قبل الإرسال ===== */
test('a cloud destination is named, with the model, before the message is sent', () => {
  const w = world();
  const t = w.NovaPin.dest();
  assert.match(t, /Gemini · gemini-flash-latest/, 'the destination does not name the model: ' + t);
  assert.match(t, /سحابي/, 'a cloud send is not marked as one: ' + t);
  assert.match(t, /ولو فشل: Groq/, 'the fallback is not named: ' + t);
});

test('a pinned phone model with no cloud fallback promises that nothing leaves the phone', () => {
  const w = world({ store: { aiModelPin: 'local:1.7b' }, brainReady: true, mode: 'single', order: [] });
  const t = w.NovaPin.dest();
  assert.match(t, /الموبايل/, t);
  assert.match(t, /مفيش حاجة بتطلع من التليفون/, t);
  assert.doesNotMatch(t, /سحابي/, 'a local turn must not read as a cloud send: ' + t);
});

test('a pinned phone model that has a cloud fallback names it instead of promising silence', () => {
  const w = world({ store: { aiModelPin: 'local:1.7b' }, brainReady: true, mode: 'single' });
  const t = w.NovaPin.dest();
  assert.match(t, /لو وقع/, t);
  assert.match(t, /Gemini/, t);
  assert.match(t, /سحابي/, 'the fallback is a cloud send and has to say so: ' + t);
  assert.doesNotMatch(t, /مفيش حاجة بتطلع من التليفون/, 'the line promised silence it cannot keep: ' + t);
});

test('a pinned phone model that is not installed says so, and names who gets the message instead', () => {
  const w = world({ store: { aiModelPin: 'local' }, brainReady: false });
  const t = w.NovaPin.dest();
  assert.match(t, /مش منزّل/, t);
  assert.match(t, /Gemini/, t);
});

test('group says both names and that the first answer wins', () => {
  const w = world({ mode: 'group' });
  const t = w.NovaPin.dest();
  assert.match(t, /Gemini/, t);
  assert.match(t, /Groq/, t);
  assert.match(t, /أول رد بيفوز/, t);
});

test('offline promises nothing leaves the phone', () => {
  const w = world({ offline: true });
  assert.match(w.NovaPin.dest(), /بدون نت/);
  assert.doesNotMatch(w.NovaPin.dest(), /سحابي/);
});

test('no usable provider is said plainly instead of promising a send that cannot happen', () => {
  const w = world({ order: [] });
  assert.match(w.NovaPin.dest(), /مش هتتبعت/);
});

/* ===== القايمة ===== */
test('the picker offers the phone model and the configured cloud models, and marks the current one', () => {
  const w = world({ brainReady: true, store: { aiModelPin: 'gemini:gemini-flash-latest' } });
  const list = w.NovaPin.entries();
  const keys = list.map((e) => e.key);
  assert.ok(keys.indexOf('local:1.7b') >= 0, 'the installed phone tier is missing: ' + keys);
  assert.ok(keys.indexOf('local:0.6b') < 0, 'a tier that is not installed is offered as if it were');
  assert.ok(keys.indexOf('gemini:gemini-flash-latest') >= 0, 'the Gemini models are missing: ' + keys);
  assert.ok(keys.indexOf('gemini:gemini-2.5-pro') >= 0, 'only one Gemini model is offered: ' + keys);
  assert.ok(keys.indexOf('groq') >= 0, 'Groq is missing: ' + keys);
  assert.ok(keys.indexOf('openrouter') < 0, 'a provider with no key is offered');
  const on = list.filter((e) => e.on).map((e) => e.key);
  assert.equal(on.join(','), 'gemini:gemini-flash-latest', 'the current pin is not marked');
});

test('pinning a phone tier changes the brain tier, not just a label on the screen', () => {
  const w = world({ brainReady: true });
  let asked = '';
  w.NovaBrain.setTier = (t) => { asked = t; };
  w.NovaPin.pick({ provider: 'local', model: '1.7b' });
  assert.equal(asked, '1.7b', 'the brain was not asked to switch tier');
  assert.equal(w.localStorage.getItem('aiBrainTier'), '1.7b');
  assert.equal(w.localStorage.getItem('aiModelPin'), 'local:1.7b');
  assert.equal(w.localStorage.getItem('aiModelMode'), 'single', 'picking a model did not pin the mode');
});

test('the picker never invents a model name: every cloud row comes from the live list or the settings', () => {
  const w = world();
  const cloud = w.NovaPin.entries().filter((e) => e.key.indexOf('local') !== 0);
  cloud.forEach((e) => {
    const model = String(e.key).split(':')[1] || '';
    if (model) {
      assert.ok(w.GMODELS.indexOf(model) >= 0, 'a Gemini model not in the live list: ' + model);
    }
  });
});

/* ===== الربط في الصفحة ===== */
test('the turn reorders the providers by the pin before it plans anything', () => {
  assert.match(page, /var nvPinNow=window\.NovaPin\?NovaPin\.get\(\):null;/, 'the turn does not read the pin');
  assert.match(page, /order=\[nvPinProv\]\.concat\(order\.filter\(function\(p\)\{return p!==nvPinProv;\}\)\)/, 'the pin does not go first');
});

test('a pinned phone model answers first, and a failure is announced before the fallback answers', () => {
  /* التثبيت على الموديل المحلي اختيار صريح من فتحي، فالمحلي بيبدأ حتى لو فيه مفتاح — عكس
     السؤال العادي اللي بقى سحابة-الأول. الشرط اللي بيتقيس هو ده بالظبط، مش نص تعليق. */
  assert.match(page, /if\(nvPinLocal&&reply===null&&!offlineTextTurn\(\)\)\{/, 'the pinned phone is not asked first');
  assert.match(page, /if\(nvPinLocal&&reply===null&&!offlineTextTurn\(\)\)\{/, 'a pinned local failure is silent');
  assert.match(page, /_whyLocal/, 'the reason is not distinguished (not installed vs did not answer)');
});

test('the pinned model is what the provider is asked for, on both transports', () => {
  /* التوقيع بقى فيه إشارة الإلغاء (وضع «اتنين مع بعض» بيلغي الخاسر)، والبصمة لسه بتتبعت. */
  assert.match(page, /async function chatGemini\(sys,msgs,key,pinModel,sig\)/, 'Gemini takes no pin');
  assert.match(page, /var ix=GMODELS\.indexOf\(pm\);if\(ix>=0\)\{gmIdx=ix;\}/, 'the Gemini pin does not select the model');
  assert.match(page, /async function chatOAI\(p,sys,msgs,key,pinModel,sig\)/, 'the OpenAI-compatible path takes no pin');
  assert.match(page, /model:\(String\(pinModel\|\|''\)\|\|P\.model\)/, 'the OpenAI-compatible path ignores the pin');
  assert.match(page, /res\.model=\(pv==='gemini'\)\?\(GMODELS\[gmIdx\]\|\|''\):\(String\(_pinM\|\|''\)\|\|P\.model\|\|''\)/, 'the answering model is not recorded');
});

test('the settings row hooks openSettings lazily, because the module loads before it exists', () => {
  assert.match(page, /<script src="nova-pin\.js"><\/script>\n<script src="nova-quick\.js">/, 'the pin module loads after openSettings is defined');
  const src = fs.readFileSync(path.join(HERE, 'nova-pin.js'), 'utf8');
  assert.match(src, /function hook\(\)/, 'the hook is not deferred');
  assert.match(src, /try \{ hook\(\); \} catch \(e\) \{\}/, 'paint never installs the hook');
  assert.doesNotMatch(src, /^  if \(typeof root\.openSettings === 'function'/m, 'the hook still runs once at load time');
});

test('a group race never runs over an answer that already exists', () => {
  assert.match(page, /if\(window\.__nvGroupTurn&&reply===null\)\{/, 'a group race would overwrite the books or the phone');
});

test('the reply names the model that answered, and the tag opens the picker', () => {
  assert.match(page, /var srcTag='من السحابة';var srcModel='';/, 'the reply has no model name of its own');
  assert.match(page, /var _tagTxt=srcTag\+\(srcModel\?\(' · '\+srcModel\):''\)/, 'the tag does not show the model');
  assert.match(page, /_tg\.onclick=function\(\)\{try\{NovaPin\.sheet\(\);\}catch\(e\)\{\}\};/, 'the tag does not open the picker');
  assert.match(page, /_tagTxt\+=' · بديل عن '\+nvPinModel;/, 'a fallback is not marked as one');
});

test('the destination line is in the page, above the composer, and the pin module is loaded', () => {
  assert.ok(page.indexOf('<div id="nvDest"></div>\n<div id="inputRow">') > 0, 'the line is not above the composer');
  assert.ok(page.indexOf('<script src="nova-pin.js"></script>') > 0, 'the pin module is not loaded');
  assert.match(page, /if\(!liveOn&&reply\)\{try\{\n      var _tg=document\.createElement\('div'\)/, 'the tag block moved');
});

test('a pin this build cannot use is dropped by the old-state cleanup', () => {
  const i = page.indexOf('/* ===== تنضيف حالة قديمة =====');
  const start = page.lastIndexOf('<script>', i);
  const end = page.indexOf('</script>', i);
  const src = page.slice(page.indexOf('>', start) + 1, end);
  const ctx = {
    console: { log() {} }, nvLog: () => {}, setTimeout: () => {},
    localStorage: {
      _d: { aiModelPin: 'openai-legacy:gpt-4' },
      getItem(k) { return Object.prototype.hasOwnProperty.call(this._d, k) ? this._d[k] : null; },
      setItem(k, v) { this._d[k] = String(v); },
      removeItem(k) { delete this._d[k]; }
    },
    window: {}
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  vm.runInContext(src, ctx);
  ctx.nvStateClean();
  assert.equal('aiModelPin' in ctx.localStorage._d, false, 'an unusable pin survived');
});
