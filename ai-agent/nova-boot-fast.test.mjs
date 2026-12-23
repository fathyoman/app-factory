// Opening the app must not wait on a blocking read. On 23 December the page loaded its self-map
// with a synchronous XHR (index.html: x.open(..., false)), so the JS thread stopped while the
// splash was still on screen, and nothing on the phone said how long the open really took.
//
// What is held here: the self-map is read without blocking, and the page records its own boot time
// so the next report is a number from the phone instead of a feeling.
//
// Run: node --test ai-agent/nova-boot-fast.test.mjs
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

function runSelfMapLoad(mapJson) {
  const opened = [];
  const requests = [];
  const ctx = {
    SELFMAP: null,
    JSON,
    console,
    XMLHttpRequest: function () {
      this.open = (method, url, async) => { opened.push({ method, url, async }); };
      this.send = () => { requests.push(this); };
      this.responseText = mapJson;
      this.onload = null;
    },
    fetch: () => Promise.resolve({ ok: false, json: () => null }),
  };
  ctx.window = {};
  vm.createContext(ctx);
  vm.runInContext('var SELFMAP=null;\n' + src('selfMapLoad') + '\nselfMapLoad();', ctx);
  return { ctx, opened, requests };
}

test('the self-map is read without a synchronous request', () => {
  const { opened } = runSelfMapLoad('{"identity":{}}');
  assert.equal(opened.length, 1, 'one request');
  assert.equal(opened[0].async, true, 'the request must not block the page while the splash is up');
});

test('the map still lands when the async answer comes back', () => {
  const { ctx, requests } = runSelfMapLoad('{"identity":{"name":"Nova"}}');
  assert.equal(ctx.SELFMAP, null, 'nothing is there before the answer arrives');
  requests[0].onload();
  assert.deepEqual(ctx.SELFMAP, { identity: { name: 'Nova' } }, 'the map is read when the answer lands');
});

test('a broken answer does not throw', () => {
  const { ctx, requests } = runSelfMapLoad('not json');
  assert.doesNotThrow(() => requests[0].onload());
  assert.equal(ctx.SELFMAP, null);
});

test('the page records its own boot time and shows it in settings', () => {
  assert.ok(/window\.__nvT0\s*=/.test(page), 'a clock starts in the head, before the main script');
  const head = page.slice(0, page.indexOf('</head>'));
  assert.ok(head.includes('__nvT0'), 'the clock is set in the head');
  assert.ok(/window\.__nvBootMs\s*=/.test(page), 'the boot time is recorded at the boot marker');
  assert.ok(/__nvBootMs[^\n]*مللي/.test(page), 'settings shows the boot time in milliseconds');
});
