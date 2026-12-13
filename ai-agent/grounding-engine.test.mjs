import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const source = readFileSync(new URL('./nova-core/grounding-engine.js', import.meta.url), 'utf8');
const ctx = vm.createContext({ Date, Number, Object, Math });
vm.runInContext(source, ctx);

test('device time includes its source and a fresh capture age', () => {
  const capturedAt = 1_800_000_000_000;
  const clock = ctx.NovaGrounding.localClock(capturedAt);
  const line = ctx.NovaGrounding.format(clock, capturedAt + 4_000);
  assert.match(line, /المصدر: ساعة الجهاز/);
  assert.match(line, /التقط قبل 4 ثانية/);
});

test('stale, future-dated, or source-less observations do not become facts in a prompt', () => {
  assert.equal(ctx.NovaGrounding.format({ value: 'old location', source: 'GPS', capturedAt: 10 }, 70_011), '');
  assert.equal(ctx.NovaGrounding.format({ value: 'future', source: 'device', capturedAt: 12 }, 11), '');
  assert.equal(ctx.NovaGrounding.format({ value: 'unknown', capturedAt: 10 }, 11), '');
});

