import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const html = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

test('loads the speech stream helper before the chat logic uses it', () => {
  const helper = html.indexOf('<script src="speech-stream.js"></script>');
  const firstInline = html.indexOf('<script id="nvThemeJs">');
  assert.ok(helper >= 0 && firstInline > helper);
  assert.match(html, /NovaSpeechStream\.push\(sqBuf,txt,min,96\)/);
});

test('skill suggestions require the owner confirmation surface before becoming active', () => {
  const start = html.indexOf("if(name==='save_skill')");
  const end = html.indexOf('var nvx=novaX', start);
  assert.ok(start >= 0 && end > start);
  const handler = html.slice(start, end);
  assert.ok(handler.indexOf('saveApproved') >= 0);
  assert.ok(handler.indexOf('confirmCard(') > handler.indexOf('saveApproved'));
  assert.ok(handler.indexOf('CSK.push(') > handler.indexOf('confirmCard('));
});

test('self diagnosis records speech timing without saving spoken text', () => {
  assert.match(html, /nvLog\('speech_timeline'/);
  assert.match(html, /x\.k==='speech_timeline'/);
  assert.match(html, /visibleToAudioMs/);
  const start = html.indexOf('function sqLogTimeline()');
  const end = html.indexOf('\nwindow.__onSpeakStart=', start);
  assert.ok(start >= 0 && end > start);
  assert.doesNotMatch(html.slice(start, end), /\b(?:text|reply|transcript)\b/i);
});
