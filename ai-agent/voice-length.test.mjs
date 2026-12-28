// سطر «طول الصوت اللي اتشغّل» لصوت الموبايل: بنقيس اللي بنشوفه، وبنسّميه باسمه.
//
// صوت جوجل اللي من الصفحة عنده ساعة صوت (TAILR.last.played/total). صوت الموبايل (محرك النظام) مفيش
// له ساعة، فالسطر بيقول الزمن من لحظة الطلب لحد ما المحرك قال خلص — وبيقول إنه زمن تشغيل مش طول ملف.
//
// التشغيل: node --test ai-agent/voice-length.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function fnSource(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, name + ' is gone from the page');
  let depth = 0;
  const start = page.indexOf('{', at);
  for (let i = start; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(at, i + 1); }
  }
  assert.fail(name + ' has no closing brace');
}

function load(TAILR) {
  const source = 'var TAILR=' + JSON.stringify(TAILR) + ';\n' + fnSource('tailRow') + '\n' +
    'return {tailRow};';
  return new Function(source)();
}

test('a phone voice that spoke for three seconds says three seconds', () => {
  const row = load({ n: 0, cut: 0, last: null, voice: 1, voiceSec: 3, voiceAt: 0 }).tailRow();
  assert.match(row[1], /3\.0 ثانية/);
  assert.match(row[3], /مش طول ملف الصوت/, 'the row has to say what the number is not');
});

test('a phone voice with no measured time does not invent one', () => {
  const row = load({ n: 0, cut: 0, last: null, voice: 2, voiceSec: 0, voiceAt: 0 }).tailRow();
  assert.match(row[1], /من غير مدة/);
  assert.doesNotMatch(row[1], /[0-9]+\.[0-9] ثانية/);
});

test('the measured time is wall clock from the ask to the engine saying done', () => {
  const src = fnSource('voicePlayed');
  const f = new Function(src + '\nreturn voicePlayed;')();
  assert.equal(f(1000, 4000), 3);
  assert.equal(f(1000, 1000), 0);
  assert.equal(f(0, 5000), 0, 'no start time is not a duration');
  assert.equal(f(5000, 1000), 0, 'a clock that went backwards is not a duration');
});

test('the page starts the clock where it asks the phone to speak', () => {
  assert.ok(page.includes('nvVoiceStart();Android.speak'), 'Android.speak is called without starting the clock');
  assert.ok(page.includes('nvVoiceStart();Android.speakNatural'), 'speakNatural is called without starting the clock');
  assert.match(page, /TAILR\.voiceSec=_vs/, 'the done handler does not keep the measured seconds');
});


test('speakReply uses the text budget instead of a fixed 90-second speaking cutoff', () => {
  const at = page.indexOf('function speakReply(');
  const end = page.indexOf('\n}', at);
  const speak = page.slice(at, end + 2);
  assert.ok(at >= 0 && end > at, 'speakReply exists');
  assert.doesNotMatch(speak, /90000/);
  assert.match(speak, /voiceBudget\(text\)/);
});

test('the startup watchdog uses the same official voiceBudget calculation', () => {
  const at = page.indexOf('function speakReply(');
  const end = page.indexOf('\n}', at);
  const speak = page.slice(at, end + 2);
  assert.match(speak, /speakWatch\s*=\s*setTimeout\([\s\S]*?voiceBudget\(text\)/);
  assert.equal(speak.includes('30000+String(text'), false);
  assert.equal(speak.includes('length*150'), false);
  assert.equal(speak.includes('length*120'), false);
  assert.match(page, /function voiceBudget\(text\)[\s\S]*?3000\s*\+\s*n\s*\*\s*220/);
});


test('actual speech completion closes the speaking state and cancels its fallback timer', () => {
  const at = page.indexOf('window.__onSpeakDone=function(){/* A reply spoken');
  const end = page.indexOf('\n/* ===== الإصلاح الذاتي', at);
  const done = page.slice(at, end);
  assert.ok(at >= 0 && end > at, '__onSpeakDone exists');
  assert.match(done, /ttsOn=false/);
  assert.match(done, /clearTimeout\(ttsT\)/);
});
