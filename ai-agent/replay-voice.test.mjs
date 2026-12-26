// زرار «اسمع الرد تاني» جنب زرار النسخ في كل رسالة.
//
// اللي بيتقاس: إن الزرار بيتعمل مع كل رسالة، وضغطه بينادي مسار الصوت بنص الرسالة نفسها، ومبيبعتش
// ولا بيطلب رد جديد، وإن الرد اللي ما اتكلمش قبل كده بيتولّد صوته في نفس المسار.
// اللي مابيتقاسش: شكل الزرار على شاشة تليفون (ده محتاج جهاز).
//
// التشغيل: node --test ai-agent/replay-voice.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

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

/* DOM صغير: عنصر فيه أبناء، وquerySelector بيدوّر على aria-label/.acts بس. */
function el(tag) {
  const e = {
    tagName: tag, children: [], attrs: {}, style: {}, textContent: '', innerHTML: '', title: '',
    className: '', onclick: null,
    appendChild(c) { this.children.push(c); return c; },
    setAttribute(k, v) { this.attrs[k] = v; },
    getAttribute(k) { return this.attrs[k]; },
    querySelector(sel) {
      const want = sel.replace(/^\[|\]$/g, '');
      for (const c of this.children) {
        if (c.attrs && c.attrs[want] !== undefined) return c;
        if (c.className && c.className === sel.replace(/^\./, '')) return c;
        const deep = c.querySelector ? c.querySelector(sel) : null;
        if (deep) return deep;
      }
      return null;
    }
  };
  return e;
}

function world() {
  const spoken = [];
  const sent = [];
  const ctx = {
    console: { log() {} },
    setTimeout: (f) => 0,
    clearTimeout: () => {},
    document: { createElement: el },
    busy: false,
    DG: { add() {} },
    sqReset() {},
    speakReply: (t) => spoken.push(t),
    send: () => sent.push(1),
    stopSpeech: () => { ctx.stopped = (ctx.stopped || 0) + 1; },
    Android: { stopSpeaking: () => {} },
    navigator: { clipboard: { writeText() {} } }
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(fn('copyTxt'), ctx);
  vm.runInContext(fn('replayVoice'), ctx);
  vm.runInContext(fn('addActs'), ctx);
  return { ctx, spoken, sent };
}

test('كل رسالة ليها زرار سماع جنب النسخ', () => {
  const w = world();
  const host = el('div');
  w.ctx.addActs(host, 'الرد اللي فتحي عايز يسمعه تاني', true);
  const acts = host.children[0];
  const labels = acts.children.map((c) => c.attrs['aria-label']);
  assert.deepEqual(labels.slice(0, 2), ['انسخ الرد', 'اسمع الرد'], 'الزرار مش جنب النسخ: ' + JSON.stringify(labels));
});

test('ضغط الزرار بيشغّل نفس نص الرد، ومبيبعتش أي حاجة', () => {
  const w = world();
  const host = el('div');
  w.ctx.addActs(host, 'تم التغيير لمحرك tiny-voca الخفيف. وأنا جاهز.', false);
  const listen = host.children[0].children.filter((c) => c.attrs['aria-label'] === 'اسمع الرد')[0];
  assert.ok(listen, 'مفيش زرار سماع');
  listen.onclick();
  assert.deepEqual(w.spoken, ['تم التغيير لمحرك tiny-voca الخفيف. وأنا جاهز.']);
  assert.equal(w.sent.length, 0, 'الزرار بعت طلب جديد');
});

test('الضغط بيوقف الصوت الشغال الأول، ما بيشغّلش صوتين مع بعض', () => {
  const w = world();
  const host = el('div');
  w.ctx.addActs(host, 'نص الرسالة', false);
  host.children[0].children.filter((c) => c.attrs['aria-label'] === 'اسمع الرد')[0].onclick();
  assert.equal(w.ctx.stopped, 1, 'الصوت القديم مااتوقفش قبل الجديد');
  assert.equal(w.spoken.length, 1);
});

test('رد فاضي: الزرار مابيدّيش إحساس كاذب', () => {
  const w = world();
  assert.equal(w.ctx.replayVoice(''), false);
  assert.equal(w.ctx.replayVoice('   '), false);
  assert.equal(w.spoken.length, 0);
  assert.equal(w.ctx.replayVoice('كلام'), true);
});
