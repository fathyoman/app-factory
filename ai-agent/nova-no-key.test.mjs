// Nova must open and answer without a cloud key. Fathy asked on 23 December: the first run should
// say what works without one, and adding a key is optional in settings, not a gate on the chat.
//
// Before this the greeting asked for a Gemini key and the send path opened Settings and stopped
// when no provider was usable.
//
// Run: node --test ai-agent/nova-no-key.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function src(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at >= 0, name + ' is in the page');
  let depth = 0, i = page.indexOf('{', at);
  for (; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { break; } }
  }
  return page.slice(at, i + 1);
}

function harness() {
  const ctx = { console, JSON, String, Array };
  vm.createContext(ctx);
  vm.runInContext(src('nvNoKeyLine'), ctx);
  return ctx;
}

test('with a local model the line names it instead of asking for a key', () => {
  const h = harness();
  const line = h.nvNoKeyLine({ engine: 'READY' });
  assert.ok(line.includes('الموديل'), line);
  assert.ok(!/الصق|لازم مفتاح/.test(line), 'it does not demand a key: ' + line);
  assert.ok(line.includes('اختياري'), 'the key is named as optional: ' + line);
});

test('with nothing on the phone it says what to do, not that the app is broken', () => {
  const h = harness();
  const line = h.nvNoKeyLine({ engine: 'NOT_LOADED' });
  assert.ok(line.includes('مفيش حاجة'), line);
  assert.ok(/نزّل|استورد/.test(line), 'it points at the two real routes: ' + line);
});

test('the greeting shows the line instead of asking for a Gemini key', () => {
  assert.ok(/nvNoKeyLine\(_st\)/.test(page), 'the first greeting uses the line');
  const at = page.indexOf("addMsg('bot','أهلا");
  const seg = page.slice(at, at + 400);
  assert.ok(!/الصق مفتاح/.test(seg), 'the first message no longer asks for a key: ' + seg.slice(0, 160));
});

test('a missing provider does not stop the chat or open settings', () => {
  const at = page.indexOf('if(!order.length&&!selfId)');
  assert.ok(at > 0);
  const seg = page.slice(at, at + 900);
  assert.ok(!/openSettings\(\);addMsg\('bot','الصق مفتاح/.test(seg), 'the old gate is gone');
  assert.ok(/__nvNoKeySaid/.test(seg), 'it says the line once and carries on');
  assert.ok(!/return;\s*\}\s*\/\* Offline/.test(seg) || /__nvNoKeySaid/.test(seg));
});

test('the Gemini key never travels in the request URL', () => {
  // a ?key= in a URL is written to every proxy log and every tool that can see the request
  assert.ok(!/generateContent\?key=/.test(page), 'no key in a Gemini URL');
  const posts = [...page.matchAll(/x-goog-api-key/g)];
  assert.ok(posts.length >= 3, 'the key goes in a header instead, got ' + posts.length);
  assert.ok(/function gtPost\(url,body,key\)/.test(page), 'the speech POST takes the key as an argument');
});

test('no Gemini key in any HTTP request URL the page builds', () => {
  // القفل القديم كان بيدوّر على generateContent?key= بس، وسكة الصوت (interactions?key=) عدّت منه.
  // الاستثناء الوحيد: WebSocket مابياخدش هيدر من الصفحة، فالمفتاح بيمشي في العنوان بتاعه.
  const urls = [...page.matchAll(/'[^'\n]*\?key=[^'\n]*'/g)].map((m) => m[0]);
  const wsOnly = urls.filter((u) => /BidiGenerateContent/.test(u));
  assert.equal(urls.length, wsOnly.length, 'مفتاح في عنوان طلب: ' + urls.join(' | '));
});
