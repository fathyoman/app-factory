/* أمر السماع من الشات: الصفحة الحقيقية، والفرع اللي بيتنفّذ قبل أي موديل.
 *
 * السبب: على 1360 الصفحة مكانش فيها ولا نداء لـ`VoiceMode`، ففتحي يكتب «شغّلي السماع» ومفيش
 * حاجة بتحصل. التست ده بيشغّل `nvVoiceCommand` من `index.html` نفسه بجسر مزيّف، وبيتأكد من:
 *   • إن «شغّلي السماع» بتنادي start() وبتقول «السماع شغال»
 *   • إن «اقفلي السماع» بتنادي stop() وبتقول «السماع وقف»
 *   • إن الإذن الناقص بيتطلب ويتقال، وإن الرفض بيتقال بسببه — مفيش فشل صامت
 *   • إن الجسر الغايب (APK قديم مع صفحة أحدث) مابيبلعش الرسالة: بترجع null وتكمل للموديل
 *
 * التشغيل: node --test ai-agent/voice-command-chat.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

/* الدالة من الصفحة زي ما هي — مفيش نسخة تانية هنا. */
function load() {
  const at = page.indexOf('function nvVoiceCommand(');
  assert.ok(at >= 0, 'nvVoiceCommand مش موجودة في الصفحة');
  const end = page.indexOf('\n}\n', at);
  assert.ok(end > at, 'قوس nvVoiceCommand مش مقفول');
  const src = page.slice(at, end + 3);
  /* في الـWebView اسم الجسر بيبقى global (زي Android) — هنا بنمرّره بنفس الشكل. */
  return new Function('window', 'VoiceMode', src + '\nreturn nvVoiceCommand;');
}

/* جسر مزيّف بيسجّل النداءات، وبيرجّع اللي التست عايزه. */
function bridge(opts) {
  const o = opts || {};
  const calls = [];
  const vm = {
    command: (t) => { calls.push(['command', t]); return o.action || 'none'; },
    start: () => { calls.push(['start']); if (o.startThrows) { throw new Error('boom'); } return !!o.startOk; },
    stop: () => { calls.push(['stop']); },
    status: () => { calls.push(['status']); return JSON.stringify({ on: false, permission: !!o.perm }); },
    requestMic: () => { calls.push(['requestMic']); return false; }
  };
  return { vm, calls };
}

function run(opts, text) {
  const { vm, calls } = bridge(opts);
  const fn = load()({ VoiceMode: vm }, vm);
  const out = fn(text);
  return { out, calls };
}

test('«شغّلي السماع» بتشغّل وبتقول «السماع شغال»', () => {
  const { out, calls } = run({ action: 'start', startOk: true, perm: true }, 'شغّلي السماع');
  assert.deepEqual(calls[0], ['command', 'شغّلي السماع'], 'التصنيف بيتبعت للجسر زي ما هو');
  assert.deepEqual(calls[1], ['start'], 'الصفحة لازم تنادي start()');
  assert.equal(out.action, 'start');
  assert.equal(out.say, 'السماع شغال');
});

test('«اقفلي السماع» بتقفل وبتقول «السماع وقف»', () => {
  const { out, calls } = run({ action: 'stop' }, 'اقفلي السماع');
  assert.ok(calls.some((c) => c[0] === 'stop'), 'الصفحة لازم تنادي stop()');
  assert.equal(out.say, 'السماع وقف');
});

test('إذن المايك ناقص: بيتطلب وبيتقال — مش فشل صامت', () => {
  const { out, calls } = run({ action: 'start', startOk: false, perm: false }, 'شغّلي السماع');
  assert.ok(calls.some((c) => c[0] === 'requestMic'), 'الطلب لازم يتبعت');
  assert.equal(out.needPermission, true);
  assert.match(out.say, /إذن المايك/);
  assert.notEqual(out.say, 'السماع شغال', 'مينفعش تقول شغال وهو مش شغال');
});

test('الخدمة اترفضت والإذن موجود: بتقول السبب ومابتطلبش إذن', () => {
  const { out, calls } = run({ action: 'start', startOk: false, perm: true }, 'شغّلي السماع');
  assert.ok(!calls.some((c) => c[0] === 'requestMic'), 'الإذن موجود، مفيش طلب');
  assert.notEqual(out.say, 'السماع شغال');
  assert.match(out.say, /مابدأش/);
});

test('start() لو رمت استثناء بتتقري فشل مش نجاح', () => {
  const { out } = run({ action: 'start', startThrows: true, perm: true }, 'شغّلي السماع');
  assert.notEqual(out.say, 'السماع شغال');
});

test('اللي مش أمر مابيتلمسش: بترجع null والرسالة تكمل للموديل', () => {
  for (const t of ['سامعاك', 'سماع', 'مش عايزة تسمعي', 'المايك بايظ', 'السماع شغال؟']) {
    const { out, calls } = run({ action: 'none' }, t);
    assert.equal(out, null, '«' + t + '» المفروض ماتعملش حاجة');
    assert.deepEqual(calls, [['command', t]], 'مفيش start/stop في «' + t + '»');
  }
});

test('APK قديم من غير الجسر: بترجع null، مفيش رسالة بتتبلع', () => {
  const fn = load()({}, undefined);
  assert.equal(fn('شغّلي السماع'), null);
});
