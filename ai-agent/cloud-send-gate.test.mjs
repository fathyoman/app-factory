/* The gate that decides, at the moment of sending, whether anything remembered may leave the phone.
 * What it proves: the policy itself, that every provider entry point asks it, that the background
 * summary asks it before it builds a request, and that every memory block raises the flag it reads.
 * What it does not prove: that a real provider request was blocked on a phone - that needs a device. */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const policy = readFileSync(new URL('./nova-core/memory-consent.js', import.meta.url), 'utf8');
const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const ctx = vm.createContext({});
vm.runInContext(policy, ctx);
const allows = ctx.NovaMemoryConsent.allowsCloudSend;

test('a request that carries nothing remembered needs no consent', () => {
  assert.equal(allows(false, false, false), true);
  assert.equal(allows(false, undefined, false), true);
});

test('a request that carries memory needs the owner explicit consent', () => {
  assert.equal(allows(false, false, true), false);
  assert.equal(allows(false, undefined, true), false);
  assert.equal(allows(false, '1', true), false);
  assert.equal(allows(false, true, true), true);
});

test('offline mode is never permission for a cloud request that carries memory', () => {
  assert.equal(allows(true, false, true), false);
  assert.equal(allows(true, true, true), false, 'offline means the phone answers; a cloud send is the contradiction');
});

test('the page decides through the one policy object, not with its own copy of the rule', () => {
  assert.match(page, /function nvCloudSendAllowed\(carriesMemory\)\{/);
  assert.equal((page.match(/NovaMemoryConsent\.allowsCloudSend\(/g) || []).length, 1, 'one call site, one policy');
});

test('both provider entry points ask the gate before they open a socket', () => {
  const gemini = page.slice(page.indexOf('async function chatGeminiInner('), page.indexOf('async function chatOAI('));
  assert.match(gemini, /if\(!nvCloudSendAllowed\(nvSendCarriesMemory\)\)\{return \{ok:false,err:'__nvConsent'\};\}/);
  const oai = page.slice(page.indexOf('async function chatOAI('), page.indexOf('/* ===== voice ===== */'));
  assert.match(oai, /if\(!nvCloudSendAllowed\(nvSendCarriesMemory\)\)\{return \{ok:false,err:'__nvConsent'\};\}/);
});

test('the fallback loop refuses before trying the next provider, and says why', () => {
  // The loop now walks the mode's own list (nvPlan) instead of the raw order; the gate still comes
  // before any provider is called, which is what this pins.
  const loop = page.slice(page.indexOf('for(var pi=0;pi<nvPlan.length;pi++){'), page.indexOf("if(reply===null&&lastErr==='__nvConsent'){"));
  assert.match(loop, /if\(!nvCloudSendAllowed\(nvSendCarriesMemory\)\)\{lastErr='__nvConsent';break;\}/);
  assert.ok(loop.indexOf('nvCloudSendAllowed') < loop.indexOf('nvAskProvider'), 'the gate runs before a provider is called');
  assert.match(page, /lastErr==='__nvConsent'/);
});

test('the background summary is gated too, and waits instead of sending', () => {
  const s = page.slice(page.indexOf('async function maybeSummarize(){'), page.indexOf('/* ===== AI providers ===== */'));
  assert.match(s, /if\(!nvCloudSendAllowed\(true\)\)\{return;\}/);
  const before = s.slice(0, s.indexOf('if(!nvCloudSendAllowed(true)){return;}'));
  assert.ok(before.indexOf('fetch(') < 0, 'the gate runs before the summary builds a request');
  assert.ok(!/sumCount\s*[+=]/.test(before), 'a deferred summary does not advance its counter');
});

test('every memory block that reaches the prompt raises the flag the gate reads', () => {
  const send = page.slice(page.indexOf('async function send(source)'), page.indexOf('\n(function(){var _as=window.addStep'));
  const flags = (send.match(/nvSendCarriesMemory=true;/g) || []).length;
  assert.ok(flags >= 4, 'saved notes, the profile, the summary and old messages each set the flag: ' + flags);
  assert.match(send, /nvSendCarriesMemory=false;/, 'the flag is reset at the start of every turn');
});

test('the live socket asks the same gate before it carries the saved profile', () => {
  const live = page.slice(page.indexOf('window.openLive=openLive=async function(){'), page.indexOf('window.endLive=endLive='));
  assert.ok(live.length > 0, 'openLive is missing');
  assert.ok(live.includes('nvCloudSendAllowed(true)'), 'the live session reads the profile without asking the gate');
  assert.ok(live.indexOf('nvCloudSendAllowed(true)') < live.indexOf("DB.getMeta('profile')"),
    'the gate has to run before the profile is read into the session');
  assert.match(live, /if\(_glProfOk\)\{GL\.prof=/, 'the profile is attached regardless of the answer');
});
