// «النهارده 14:30» does not say whether a reminder is two minutes away.
//
// Run: node --test ai-agent/nova-reminder-left.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function fn() {
  const i = page.indexOf('function rmLeft(at,now){');
  assert.ok(i > 0, 'rmLeft is gone');
  let j = page.indexOf('{', i), depth = 0;
  for (; j < page.length; j++) {
    if (page[j] === '{') depth++;
    else if (page[j] === '}') { depth--; if (depth === 0) { j++; break; } }
  }
  return page.slice(i, j);
}

const ctx = { Date };
vm.createContext(ctx);
vm.runInContext(fn(), ctx);
const now = 1_700_000_000_000;

test('a reminder a few minutes away says so', () => {
  assert.equal(ctx.rmLeft(now + 7 * 60000, now), 'باقي 7 دقيقة');
});

test('under a minute is its own sentence, not zero', () => {
  assert.equal(ctx.rmLeft(now + 20000, now), 'باقي أقل من دقيقة');
});

test('hours read as hours', () => {
  assert.equal(ctx.rmLeft(now + 3 * 3600000, now), 'باقي 3 ساعة');
});

test('far away says nothing extra, and a past reminder says nothing', () => {
  assert.equal(ctx.rmLeft(now + 3 * 86400000, now), '');
  assert.equal(ctx.rmLeft(now - 60000, now), '');
});

test('the list shows it next to the time', () => {
  assert.ok(page.includes('var left=rmLeft(r.at)'), 'the list never asks for it');
  assert.ok(page.includes("(left?' <span style=\"color:#94a3b8\">'+left+'</span>':'')"), 'the value is computed and dropped');
});

test('the remaining time is refreshed while the screen is open', () => {
  assert.ok(page.includes("if(!window.setOpen){return;}"), 'the refresh runs with settings closed');
  assert.ok(page.includes('},60000);'), 'nothing refreshes the line');
  const tick = page.indexOf("if(!document.getElementById('rmList')){return;}");
  const render = page.indexOf('function rmRender()');
  assert.ok(tick > render, 'the refresh is installed before the list exists');
});
