// طابور الكلام ونهاية الصوت: الرد الطويل بيتقسم مقاطع، وكل مقطع لازم ياخد دوره.
//
// العيب اللي التست ده بيثبته: `__onArzDone` (نهاية صوت tiny-voca) و`__onKemetoneDone` مابيرجّعوش
// `sqSpeaking` لـfalse ومابيشغّلوش المقطع اللي بعده، عكس `__onSpeakDone` (صوت الموبايل) اللي بيعمل
// الاتنين. النتيجة على التليفون: أول مقطع يتكلم، وباقي الرد يفضل ساكت — اللي فتحي سمعه بالحرف.
//
// اللي بيتقاس هنا: الطابور نفسه ودوال النهاية من index.html، بمحرك صوت مزيّف بينادي نفس الدالة اللي
// المحرك الحقيقي بيناديها. اللي مابيتقاسش: الصوت على تليفون حقيقي.
//
// التشغيل: node --test ai-agent/arz-queue.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const stream = readFileSync(new URL('./speech-stream.js', import.meta.url), 'utf8');

/* دالة من الصفحة بالاسم، بموازنة الأقواس. */
function fn(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, 'الدالة ' + name + ' مش موجودة');
  let depth = 0;
  for (let j = page.indexOf('{', at); j < page.length; j++) {
    if (page[j] === '{') depth++;
    else if (page[j] === '}') { depth--; if (!depth) return page.slice(at, j + 1); }
  }
  throw new Error('قوس مش مقفول في ' + name);
}

/* إسناد `window.X=function(){...}` من الصفحة، بموازنة الأقواس. */
/* كل الإسنادات لنفس الاسم في الصفحة، وبنختار اللي فيه كود الطابور.
 * في أكتر من إسناد: أغلفة صغيرة بتنادي اللي بعدها، والطابور الحقيقي في واحد بس منهم — والقاعدة
 * اللي بتحدده هي إنه بيتكلم عن `sqSpeaking` (نفس درس tts-tail-hold: indexOf بيجيب الغلاف). */
function handler(name) {
  const head = 'window.' + name + '=function(';
  const bodies = [];
  for (let at = page.indexOf(head); at >= 0; at = page.indexOf(head, at + 1)) {
    let depth = 0;
    for (let j = page.indexOf('{', at); j < page.length; j++) {
      if (page[j] === '{') depth++;
      else if (page[j] === '}') { depth--; if (!depth) { bodies.push(page.slice(at, j + 1) + ';'); break; } }
    }
  }
  assert.ok(bodies.length, 'المعالج ' + name + ' مش موجود');
  const withQueue = bodies.filter((b) => /sqSpeaking|sqAfterSegment/.test(b));
  assert.equal(withQueue.length, 1, 'معالج ' + name + ': ' + bodies.length + ' إسناد، ومنهم ' + withQueue.length + ' بيفكّوا الطابور');
  return withQueue[0];
}

/* صندوق: الطابور من الصفحة، والمحرك مزيّف بيسجّل اللي اتكلم وبينادي دالة نهاية المحرك. */
function world(engineDone) {
  const said = [];
  const ctx = {
    console: { log() {} },
    setTimeout: () => 0,
    clearTimeout: () => {},
    liveOn: false,
    liveState: 'idle',
    wakeOn: false,
    wakeResume() {},
    liveListen() {},
    speakWatch: null,
    ttsOn: true,
    TAILR: { voice: 0, voiceSec: 0, voiceAt: 0 },
    DG: { add() {} },
    addStep() {},
    nvLog() {},
    voicePlayed: () => 0,
    dbg() {},
    spokeThisReply: false,
    tmDisp: 0,
    tmAudio: 0,
    Voice: { isSpeaking: () => false, release() {}, hold() {} },
    window: null
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(stream + '\n;globalThis.NovaSpeechStream=NovaSpeechStream;', ctx);
  vm.runInContext(
    'var sq=[],sqBuf="",sqActive=false,sqSpeaking=false,sqDone=false,sqStarted=false,tmSend=0,tmChunk=0,tmText=0,tmDisp=0,tmAudio=0,sqSegments=0,sqChars=0,sqTimingLogged=false;',
    ctx
  );
  ['sqReset', 'sqBegin', 'sqPump', 'sqPush', 'sqFeed', 'sqFinish', 'sqLogTimeline', 'sqAfterSegment'].forEach((n) => {
    vm.runInContext(fn(n), ctx);
  });
  vm.runInContext(handler('__onArzDone'), ctx);
  vm.runInContext(handler('__onKemetoneDone'), ctx);
  vm.runInContext(handler('__onSpeakDone'), ctx);
  /* المحرك المزيّف: كل مقطع بيتكلم، ولما يخلص بينادي دالة نهاية المحرك — بالظبط زي الجسر. */
  vm.runInContext('function speakReply(t){ __said.push(String(t)); __engineDone(); }', Object.assign(ctx, { __said: said, __engineDone: engineDone }));
  return { ctx, said };
}

const SENTENCES = ['تم التغيير لمحرك tiny-voca الخفيف. ', 'أنا دلوقتي جاهز لأي سؤال أو كلمة. ', 'وهتسمع الإجابة كاملة من غير ما تتقطع.'];

test('رد جايّ على تلات مقاطع: التلاتة بيتكلموا مع tiny-voca', () => {
  const w = world(() => w.ctx.__onArzDone());
  vm.runInContext('sqBegin();', w.ctx);
  for (const s of SENTENCES) { vm.runInContext('sqFeed(' + JSON.stringify(s) + ');', w.ctx); }
  vm.runInContext('sqFinish();', w.ctx);
  assert.equal(w.said.length, 3, 'اتكلم ' + w.said.length + ' مقطع من 3: ' + JSON.stringify(w.said));
  assert.match(w.said[2], /كاملة/, 'آخر مقطع مالوش صوت');
});

test('نفس الرد مع صوت الموبايل بيتكلم كله (المرجع اللي tiny-voca لازم يطابقه)', () => {
  const w = world(() => w.ctx.__onSpeakDone());
  vm.runInContext('sqBegin();', w.ctx);
  for (const s of SENTENCES) { vm.runInContext('sqFeed(' + JSON.stringify(s) + ');', w.ctx); }
  vm.runInContext('sqFinish();', w.ctx);
  assert.equal(w.said.length, 3, 'صوت الموبايل نفسه اتقطع: ' + JSON.stringify(w.said));
});

test('نهاية tiny-voca بتفك الطابور زي نهاية صوت الموبايل بالظبط', () => {
  const a = world(() => {});
  const b = world(() => {});
  vm.runInContext(handler('__onArzDone'), a.ctx);
  vm.runInContext(handler('__onSpeakDone'), b.ctx);
  /* الطابور مشغول بمقطع في الحالتين. */
  for (const w of [a, b]) {
    vm.runInContext('sqBegin(); sqPush("مقطع أول طويل شوية");', w.ctx);
    assert.equal(vm.runInContext('sqSpeaking', w.ctx), true);
  }
  vm.runInContext('__onArzDone();', a.ctx);
  vm.runInContext('__onSpeakDone();', b.ctx);
  assert.equal(vm.runInContext('sqSpeaking', a.ctx), false, 'نهاية tiny-voca مافكّتش الطابور');
  assert.equal(vm.runInContext('sqSpeaking', b.ctx), false);
});
