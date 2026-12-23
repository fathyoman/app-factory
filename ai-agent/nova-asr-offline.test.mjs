/* The microphone transcribes on the phone, always: network or not, offline switch or not.
 *
 * Fathy, 23 December: «عايز التفريغ يشتغل من غير نت، سواء النت مفعّل أو مش مفعّل» and «مفيش سقوط
 * صامت للسحابة. لو المحدّد السمعي ناقص، رسالة صريحة.»
 *
 * What was wrong: the mic layer picks the first engine that says it is available, and the phone
 * recogniser (Google) always said yes, so a missing on-device model meant the voice quietly went to
 * Google. These checks hold the three cases Fathy named:
 *
 *   a) network on, offline switch off → on the device
 *   b) offline switch on              → on the device
 *   c) model missing                  → a plain message, no cloud
 *
 *   node --test ai-agent/nova-asr-offline.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

/* ---- the decision itself, run out of the page ---------------------------------------------- */
function pickWorld(store = {}) {
  const data = Object.assign({}, store);
  const ctx = {
    localStorage: {
      getItem: (k) => (Object.prototype.hasOwnProperty.call(data, k) ? data[k] : null),
      setItem: (k, v) => { data[k] = String(v); },
      removeItem: (k) => { delete data[k]; },
    },
    document: { getElementById: () => null },
    console,
  };
  ctx.window = ctx;
  vm.createContext(ctx);
  const from = page.indexOf('function nvAsrCloudOk(');
  const to = page.indexOf('function micEngines(');
  assert.ok(from > 0 && to > from, 'the mic gating block is missing from the page');
  vm.runInContext(page.slice(from, to), ctx);
  return { I: ctx, data };
}

test('the default is on the device: the cloud is not allowed until the owner says so', () => {
  const { I } = pickWorld();
  assert.equal(I.nvAsrCloudOk(), false, 'cloud transcription is allowed by default');
});

test('the engine pick: device when it is ready, cloud only when allowed, nothing otherwise', () => {
  const { I } = pickWorld();
  // (a) network on, offline switch off, model ready
  assert.equal(I.nvMicEnginePick(true, false), 'device');
  // (b) same, with the offline switch on: the pick does not look at the switch at all
  assert.equal(I.nvMicEnginePick(true, false), 'device');
  // (c) model missing, cloud not allowed: nothing opens, so the caller shows the message
  assert.equal(I.nvMicEnginePick(false, false), 'none');
  // the escape hatch, only when the owner turned it on
  assert.equal(I.nvMicEnginePick(false, true), 'phone');
  assert.equal(I.nvMicEnginePick(true, true), 'device', 'a ready on-device model still wins over the cloud');
});

test('the setting flips and persists', () => {
  const { I, data } = pickWorld();
  assert.equal(I.nvAsrCloudSet(true), true);
  assert.equal(data.aiAsrCloud, '1');
  assert.equal(I.nvAsrCloudOk(), true);
  assert.equal(I.nvAsrCloudSet(false), false);
  assert.equal(data.aiAsrCloud, '0');
});

test('the phone recogniser is only available when the cloud is allowed', () => {
  const phone = page.slice(page.indexOf("Mic.register({name:'phone'"), page.indexOf("Mic.register({name:'phone'") + 400);
  assert.match(phone, /available:function\(\)\{return !!\(nvAsrCloudOk\(\)/, 'the phone engine still offers itself unconditionally');
});

test('with no on-device model and no permission, the mic shows a message instead of the cloud', () => {
  const at = page.indexOf('function micOpen(preferred){');
  const body = page.slice(at, at + 900);
  assert.ok(body.indexOf("if(pick==='none')") > 0, 'micOpen has no "nothing to open" branch');
  const none = body.slice(body.indexOf("if(pick==='none')"), body.indexOf('if(window.Mic)'));
  assert.ok(none.indexOf('nvDictationCard') > 0, 'the message card is not shown');
  assert.ok(none.indexOf('startVoiceInput') < 0, 'the cloud recogniser is started on the silent path');
  assert.ok(/مش هبعت صوتك للسحابة/.test(none), 'the message does not say the voice is not being sent');
});

test('the fallback path (no mic layer) follows the same rule', () => {
  const at = page.indexOf('function mqStart(){');
  const body = page.slice(at, at + 1400);
  assert.ok(body.indexOf('nvMicEnginePick') > 0, 'mqStart does not consult the pick at all');
  const gated = body.indexOf("if(nvMicEnginePick(_rd,nvAsrCloudOk())==='none')");
  const cloud = body.indexOf('Android.startVoiceInput()');
  assert.ok(gated > 0, 'mqStart has no refusal branch');
  assert.ok(gated < cloud, 'the cloud call comes before the refusal branch');
});

test('none of this depends on the offline switch', () => {
  const from = page.indexOf('function nvAsrCloudOk(');
  const to = page.indexOf('function micEngines(');
  const gating = page.slice(from, to);
  assert.ok(gating.indexOf('OFF.on') < 0, 'the transcription choice reads the offline switch');
  assert.ok(gating.indexOf('offlineNow') < 0, 'the transcription choice reads the offline switch');
});
