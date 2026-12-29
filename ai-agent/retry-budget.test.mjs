import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
function grab(name) {
  const i = page.indexOf('function ' + name + '(');
  assert.ok(i >= 0, name + ' missing');
  let depth = 0;
  for (let j = page.indexOf('{', i); j < page.length; j++) {
    if (page[j] === '{') depth++;
    else if (page[j] === '}' && --depth === 0) return page.slice(i, j + 1);
  }
  throw new Error(name + ' unterminated');
}

test('provider retries share one wait budget for the same send turn', () => {
  let now = 1000, resets = 0;
  const box = {
    Date: { now: () => now },
    window: null,
    __nvB: { t0: 0, wait: 0 },
    __nvAct: { last: 0 },
    nvBudgetInit() {
      resets++;
      this.__nvB.t0 = now;
      this.__nvB.wait = 0;
      this.__nvAct.last = now;
      return this.__nvB;
    }
  };
  box.window = box;
  vm.createContext(box);
  vm.runInContext(grab('nvBudgetForTurn'), box);
  box.nvBudgetForTurn(1000);
  box.__nvB.wait = 25000;
  now += 25000;
  box.nvBudgetForTurn(1000);
  assert.equal(box.__nvB.wait, 25000, 'same turn reset its accumulated wait');
  assert.equal(resets, 1, 'same turn initialized more than once');
  box.nvBudgetForTurn(26000);
  assert.equal(box.__nvB.wait, 0, 'new send turn did not get a fresh budget');
  assert.equal(resets, 2, 'new turn did not initialize exactly once');
});

test('the request initializes its budget once, before the first provider attempt', () => {
  assert.match(page, /window\.__nvTurnStartAt=Date\.now\(\);\s*nvBudgetForTurn\(window\.__nvTurnStartAt\);/);
  assert.match(page, /nvBudgetForTurn\(window\.__nvTurnStartAt\);\s*\/\* ٢٦ ديسمبر \(بوابة v152\)/);
});
