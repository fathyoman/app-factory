// صوت واحد مختار: نفس الحقيقة في الإعدادات وفي المحرك.
//
// اللي بيتقاس: لما الاختيار يكون «مصري (tiny-voca)» والملف جاهز، سطر «اللي هيتكلم دلوقتي»
// يقول مصري، والمحرك ينطق بـNativeArz فعلًا (مش صوت الموبايل). ولما الملف مش جاهز، السطر يقول
// الحقيقة والمحرك يقع على صوت الموبايل زي ما هو مكتوب.
// اللي مابيتقاسش: الصوت نفسه مسموع (محتاج جهاز).
//
// التشغيل: node --test ai-agent/nova-voice-now.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function sliceFn(name) {
  let at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, 'مش لاقي الدالة ' + name);
  if (page.slice(at - 6, at) === 'async ') { at -= 6; }
  let i = page.indexOf('{', at);
  let depth = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return page.slice(at, i);
}

function world(opts) {
  opts = opts || {};
  const calls = [];
  const steps = [];
  const store = { aiVoicePick: 'ar' };
  const ctx = {
    console: { log() {} },
    Date, Math, JSON, clearTimeout, setTimeout, parseInt, parseFloat,
    localStorage: {
      getItem: (k) => (Object.prototype.hasOwnProperty.call(store, k) ? store[k] : null),
      setItem: (k, v) => { store[k] = String(v); },
      removeItem: (k) => { delete store[k]; }
    },
    addStep(t) { steps.push(String(t)); },
    gkey: () => 'K',
    cloudVoice: () => 'Sulafat',
    naturalOn: false,
    ktEnabled: () => false,
    nbEn: () => false,
    nnSt: () => ({ ready: false, have: false }),
    gSpeak: () => Promise.resolve(),
    voiceBudget: (text) => Math.max(15000, 3000 + String(text || '').length * 220),
    OFF: { on: false },
    Android: {
      speak(t) { calls.push('android:' + t); },
      speakNatural(t) { calls.push('androidNatural:' + t); }
    },
    DG: { add() {} },
    /* الفحص هنا مش محتاج الوقت يمشي: المؤقّتات بتتجمّع ومابتشتغلش، عشان الانتظار في
       nvArzLoadThenSpeak ما يخلّيش الشيل يفضل عايش ٤٥ ثانية. */
    setTimeout: () => 0,
    clearTimeout: () => {},
    nvVoiceStart() {}, stopSpeech() {}, speakDone() {}, sqReset() {}, sqFinish() {},
    sqActive: false, sqDone: true, sq: [], sqSegments: 0, sqChars: 0,
    sqTimingLogged: false, sqSpeaking: false, sqLogTimeline() {}, sqPump() {}
  };
  if (opts.nativeArz !== false) {
    ctx.NativeArz = {
      status() {
        return JSON.stringify({ shim: true, have: !!opts.have, ready: !!opts.ready, unpacking: false });
      },
      speak(t) { calls.push('arz:' + t); },
      ensure() { calls.push('ensure'); }
    };
  }
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(
    'var liveOn=false,ttsOn=false,ttsT=0,speakWatch=0,voiceOn=true,naturalOn=false,nbSkip=false,natFbOn=false,gtOff=false;\n'
      + sliceFn('vpk') + '\n' + sliceFn('arzSt') + '\n' + sliceFn('nvArzActive') + '\n'
      + sliceFn('vsEngine') + '\n' + sliceFn('engHold') + '\n'
      + sliceFn('nvArzWhy') + '\n' + sliceFn('nvArzLoadThenSpeak') + '\n' + sliceFn('speakReply'),
    ctx
  );
  return { ctx, calls, steps, store };
}

test('مختار مصري والملف جاهز: السطر يقول مصري، والمحرك ينطق بيه', () => {
  const w = world({ ready: true, have: true });
  assert.equal(vm.runInContext('nvArzActive()', w.ctx), true);
  assert.equal(vm.runInContext('vsEngine()', w.ctx), 'مصري (tiny-voca)');
  vm.runInContext('speakReply("أهلا يا فتحي")', w.ctx);
  assert.deepEqual(w.calls, ['arz:أهلا يا فتحي'], 'المحرك مانطقش بالصوت المصري المختار');
});

/* 1310: الصف كان بيقول «اتنزّل» والسطر «مش جاهز (بيتجهّز)» ومحدش كان بيحمّل المحرك. بقى:
   السطر بيقول الحالة الرابعة بكلامها، وspeakReply بيطلب التحميل بدل ما يسقط في صمت. */
test('مختار مصري والملف موجود والمحرك مش محمّل: السطر يقولها، والمحرك بيطلب التحميل', () => {
  const w = world({ ready: false, have: true });
  assert.equal(vm.runInContext('nvArzActive()', w.ctx), false);
  const label = vm.runInContext('vsEngine()', w.ctx);
  assert.match(label, /الملف موجود والمحرك مش محمّل/);
  assert.match(label, /صوت الموبايل/);
  vm.runInContext('speakReply("أهلا")', w.ctx);
  assert.ok(w.calls.indexOf('ensure') >= 0, 'ما طلبش تحميل المحرك وهو موجود');
  assert.ok(!w.calls.some((c) => c.indexOf('android:') === 0), 'سقط على صوت الموبايل قبل ما يحاول');
  assert.ok(!w.calls.some((c) => c.indexOf('arz:') === 0), 'نطق بالمصري وهو مش جاهز');
});

test('مختار مصري والجسر نفسه مش موجود: مفيش ادّعاء إنه بيتكلم مصري', () => {
  const w = world({ ready: true, have: true, nativeArz: false });
  assert.equal(vm.runInContext('nvArzActive()', w.ctx), false);
  assert.match(vm.runInContext('vsEngine()', w.ctx), /مش منزّل/);
});

test('السطر والمحرك بيقروا من نفس الشرط: مفيش حالة يقول مصري وينطق موبايل', () => {
  for (const ready of [true, false]) {
    const w = world({ ready, have: true });
    const active = vm.runInContext('nvArzActive()', w.ctx);
    const saysAr = vm.runInContext('vsEngine()', w.ctx) === 'مصري (tiny-voca)';
    assert.equal(saysAr, active, 'السطر والمحرك اختلفوا (ready=' + ready + ')');
  }
});
