// Red is a real fault in the code. A test that could not measure because something outside the app is
// missing is "blocked", and says what is missing. A switch with no button behind it is a real fault.
//
// Run: node --test ai-agent/nova-diag-classify.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function runBody(name) {
  const i = page.indexOf("run('" + name + "'");
  assert.ok(i >= 0, 'the test ' + name + ' is missing');
  return page.slice(i, page.indexOf('\n  });', i));
}

test('the guard switch has a button behind it', () => {
  assert.ok(page.includes('<button id="guardBtn"'), 'the switch points at an element that does not exist');
  assert.ok(/data-for="guardBtn"/.test(page), 'the switch itself went missing');
});

test('a model that was never downloaded is blocked, not red', () => {
  const b = runBody('الموديل');
  assert.ok(b.includes("cannot:true,needs:'download'"), 'the absent model is still a red');
  const absent = b.indexOf('Number(sj.fileBytes||0)===0');
  const last = b.lastIndexOf('return {ok:false,why:_why};');
  assert.ok(absent >= 0 && absent < last, 'the download check runs after the verdict is decided');
});

test('a voice pack that was never downloaded is blocked too', () => {
  const b = runBody('صوت نيتف');
  assert.ok(b.includes("cannot:true,needs:'download'"), 'a missing voice pack is still a red');
});

test('the measured-voice test does not call a missing pack a fault', () => {
  const b = runBody('صوت مقاس');
  assert.ok(b.includes("cannot:true,needs:'download'"), 'a missing pack is still a red');
  assert.ok(b.includes('useNative'), 'the native path is not looked at');
});

test('wireless debugging and the accessibility switches are the owner side', () => {
  assert.ok(runBody('الإقران').includes("cannot:true,needs:'user'"), 'his own setting is reported as a fault');
  assert.ok(runBody('الصلاحيات العالية').includes("cannot:true,needs:'user'"), 'his own switches are reported as a fault');
});

test('a pairing that actually failed is still red', () => {
  const b = runBody('الصلاحيات العالية');
  const fail = b.indexOf('آخر إقران فشل');
  const user = b.indexOf("cannot:true,needs:'user'");
  assert.ok(fail >= 0 && fail < user, 'a recorded pairing failure would be reported as his setting');
});

test('a microphone another app holds is named, not blamed on the code', () => {
  const b = runBody('الميك');
  assert.ok(b.includes('Android.micOwners'), 'a failed open does not ask who holds the microphone');
  assert.ok(b.includes("if(!own&&o.active>0){out.cannot=true;out.needs='mic-busy'"), 'another app holding the mic would still be a red');
  const native = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', import.meta.url), 'utf8');
  assert.ok(native.includes('public String micOwners()'), 'the bridge has no micOwners');
  assert.ok(native.includes('getActiveRecordingConfigurations'), 'the holders are not read from the system');
  assert.ok(native.includes('getClientAudioSource'), 'the capture source is not read');
  assert.ok(!native.includes('getClientPackageName'), 'that call does not exist on the recording configuration');
});
