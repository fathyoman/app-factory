// A reply that stops mid-sentence must not be handed over as a finished one. A stream that closes
// with no finishReason means the connection dropped: the text is a fragment, and the person reading
// it has to be told. nvStreamState is the decision, kept pure so it can be tested here.
//
// Run: node --test ai-agent/stream-complete.test.mjs
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const html = fs.readFileSync(path.join(HERE, 'index.html'), 'utf8');
const i = html.indexOf('function nvStreamState(');
assert.ok(i > 0, 'nvStreamState is missing from index.html');
let j = html.indexOf('{', i), depth = 0;
for (; j < html.length; j++) {
  if (html[j] === '{') { depth++; } else if (html[j] === '}') { depth--; if (depth === 0) { j++; break; } }
}
const ctx = vm.createContext({});
vm.runInContext(html.slice(i, j) + '\n;globalThis.__s=nvStreamState;', ctx);
const state = ctx.__s;

test('a stream that ends with STOP is a complete reply', () => {
  assert.deepEqual(JSON.parse(JSON.stringify(state('STOP', true))), { incomplete: false, reason: '' });
});

test('a stream that closes with no finishReason is incomplete, not a success', () => {
  const r = state('', true);
  assert.equal(r.incomplete, true);
  assert.equal(r.reason, 'no-finish', 'a dropped connection is the case this exists for');
});

test('a reply cut at the length limit is incomplete and named', () => {
  assert.equal(state('MAX_TOKENS', true).incomplete, true);
  assert.equal(state('MAX_TOKENS', true).reason, 'MAX_TOKENS');
  assert.equal(state('SAFETY', true).reason, 'SAFETY');
});

test('no text at all is never a complete reply', () => {
  assert.equal(state('STOP', false).incomplete, true);
  assert.equal(state('', false).reason, 'empty');
});

// The ordinary chat speaks as the text arrives, not after the last token. readSSE2 is the stream the
// ordinary chat uses; it used to hand back the whole reply before anything was spoken.
const sse2Start = html.indexOf('async function readSSE2(');
const sse2End = html.indexOf('async function chatGemini(', sse2Start);
assert.ok(sse2Start > 0 && sse2End > sse2Start, 'readSSE2 is missing from index.html');
const sse2 = html.slice(sse2Start, sse2End);

test('the ordinary chat feeds the speech queue while the text is still arriving', () => {
  assert.ok(sse2.includes('if(window.__nvSpeakStream){sqBegin();}'), 'readSSE2 no longer opens the speech queue');
  assert.ok(sse2.includes('sqFeed(p.text)'), 'the stream loop no longer feeds the speech queue');
  assert.ok(sse2.includes('sqFeed(p2.text)'), 'the leftover-buffer pass no longer feeds the speech queue');
});

test('only a turn that would be spoken at the end streams its speech', () => {
  assert.ok(html.includes('window.__nvSpeakStream=!textOnly&&(voiceOn||liveOn)&&!!window.Android;'),
    'the streaming-speech rule is gone from the turn');
  // the same rule the finished reply is spoken under, minus "it has not been spoken yet"
  assert.ok(html.includes('if(reply&&!spokeThisReply&&!textOnly&&(voiceOn||liveOn)&&window.Android){speakReply(reply);}'),
    'the end-of-turn speak rule changed; the streaming rule has to match it');
});

test('a turn that is not a speaking turn cannot leave the flag on', () => {
  assert.ok(/sqReset\(\);window\.__nvSpeakStream=false;/.test(html), 'the flag is not cleared at the start of a turn');
  assert.ok(html.includes('window.__nvStream=null;window.__nvSpeakStream=false;'), 'the flag is not cleared after the provider loop');
});

test('a failure reason from an older turn cannot be printed on a later one', () => {
  assert.ok(html.includes("window.__nvLastFailed='';"), 'the provider failure reason is never cleared');
  assert.ok(/sqReset\(\);window\.__nvSpeakStream=false;window\.__nvReqId=\(window\.__nvReqId\|\|0\)\+1;window\.__nvGroupTurn=false;window\.__nvLastFailed='';/.test(html),
    'the reason is not cleared at the start of the turn');
});
