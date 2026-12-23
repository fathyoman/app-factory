// Buttons under every reply: copy, ask again, longer answer. The real handlers are run against a
// small DOM, so what is tested is the tap and what it does, not a copy of the code.
//
// Run: node --test ai-agent/msg-actions.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
function slice(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, name + ' is missing');
  let d = 0, i = page.indexOf('{', at);
  for (; i < page.length; i++) { if (page[i] === '{') d++; else if (page[i] === '}') { d--; if (!d) break; } }
  return page.slice(at, i + 1);
}

function el(tag) {
  return { tag, children: [], className: '', textContent: '', type: '', value: '', appendChild(c) { this.children.push(c); }, onclick: null, setAttribute() {}, title: '' };
}
function harness({ userText = 'السؤال', copyWorks = true } = {}) {
  const said = [], sent = [], copied = [];
  const input = el('input');
  const ctx = {
    console, JSON, String, Number,
    lastUserAsk: userText,
    document: { createElement: el, getElementById: (id) => (id === 'input' ? input : null) },
    window: { Android: copyWorks ? { copyText: (t) => copied.push(t) } : null },
    navigator: { clipboard: { writeText: (t) => copied.push(t) } },
    nvSay: (m) => said.push(String(m)),
    send: (src) => sent.push({ src, input: input.value })
  };
  ctx.Android = ctx.window.Android;
  vm.createContext(ctx);
  vm.runInContext([slice('msgCopy'), slice('msgRegen'), slice('msgLonger'), slice('msgActions')].join('\n'), ctx);
  return { ctx, said, sent, copied, input, el };
}

test('a reply gets three buttons: copy, again, longer', () => {
  const h = harness();
  const bar = h.ctx.msgActions(h.el('div'), 'الرد', 'السؤال');
  assert.equal(bar.className, 'mact', 'the bar has no class');
  assert.deepEqual(bar.children.map((b) => b.textContent), ['نسخ', 'إعادة', 'أطول']);
});

test('under them a small speaker and a share icon, both wired to the reply', () => {
  const h = harness();
  const spoke = [], shared = [];
  h.ctx.speakReply = (t) => spoke.push(t);
  h.ctx.nvShare = (t) => { shared.push(t); return true; };
  h.ctx.window.nvShare = h.ctx.nvShare;
  const d = h.el('div');
  h.ctx.msgActions(d, 'الرد', 'السؤال');
  const ir = d.children[1];
  assert.ok(ir && /nvIr/.test(ir.className), 'the icon row is missing');
  assert.equal(ir.children.length, 2, 'the icon row needs a speaker and a share');
  ir.children[0].onclick();
  ir.children[1].onclick();
  assert.deepEqual(spoke, ['الرد'], 'the speaker did not speak the reply');
  assert.deepEqual(shared, ['الرد'], 'share did not share the reply');
});

test('copy takes the reply text and says it copied', () => {
  const h = harness();
  h.ctx.msgCopy('الرد', null);
  assert.deepEqual(h.copied, ['الرد'], 'the reply was not copied');
  assert.match(h.said[0], /اتنسخ/, 'copy said nothing');
});

test('copy falls back to the clipboard when the bridge is missing', () => {
  const h = harness({ copyWorks: false });
  h.ctx.msgCopy('الرد', null);
  assert.deepEqual(h.copied, ['الرد'], 'no clipboard fallback');
});

test('again asks the same question through send', () => {
  const h = harness();
  assert.equal(h.ctx.msgRegen('السؤال', null), true);
  assert.equal(h.input.value, 'السؤال', 'the question was not put back in the box');
  assert.equal(h.sent.length, 1, 'send was not called');
  assert.equal(h.sent[0].src, 'regen');
});

test('longer asks with the longer instruction attached', () => {
  const h = harness();
  h.ctx.msgLonger('السؤال', null);
  assert.match(h.sent[0].input, /^السؤال/, 'the original question is not kept');
  assert.match(h.sent[0].input, /رد أطول/, 'the longer instruction is missing');
});

test('with no question to repeat, it says so instead of doing nothing', () => {
  const h = harness({ userText: '' });
  assert.equal(h.ctx.msgRegen('', null), false);
  assert.equal(h.sent.length, 0, 'send ran with no question');
  assert.match(h.said[0], /مش لاقية السؤال الأصلي/, 'nothing was said: ' + h.said[0]);
});

test('the page attaches the buttons to replies only, and remembers what was asked', () => {
  /* النافذة اتوسّعت لأن addMsg كبرت (حارس تكرار الرد + سجل اليوم)، والتأكيد نفسه زي ما هو. */
  const body = page.slice(page.indexOf('function addMsg('), page.indexOf('function addMsg(') + 1400);
  assert.ok(body.includes("if(cls==='bot')"), 'replies do not get the buttons');
  assert.ok(body.includes('lastUserAsk=String(text'), 'the question is not remembered for the buttons');
  assert.ok(page.includes('.mact button'), 'there is no styling for the buttons');
});
