import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const html = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const start = html.indexOf('function getPos(provider,purpose){');
const end = html.indexOf('var WCODE=', start);
assert.ok(start >= 0 && end > start, 'location helper exists in the app page');
const source = html.slice(start, end);

function harness(allow) {
  let locationReads = 0;
  let disclosure = '';
  const ctx = vm.createContext({
    confirm: (text) => { disclosure = text; return allow; },
    navigator: { geolocation: { getCurrentPosition(ok) {
      locationReads++;
      ok({ coords: { latitude: 30.8, longitude: 31.1 } });
    } } },
    setTimeout: () => 1,
    Promise
  });
  ctx.window = ctx;
  vm.runInContext(source, ctx);
  return { ctx, reads: () => locationReads, disclosure: () => disclosure };
}

test('location is never read after the user declines one-time provider sharing', async () => {
  const h = harness(false);
  assert.equal(await h.ctx.getPos('Open-Meteo', 'weather'), null);
  assert.equal(h.reads(), 0);
  assert.match(h.disclosure(), /Open-Meteo/);
  assert.match(h.disclosure(), /مرة واحدة/);
  assert.match(h.disclosure(), /لن يبدأ تتبع مستمر/);
});

test('location access follows explicit provider-specific consent', async () => {
  const h = harness(true);
  assert.deepEqual(JSON.parse(JSON.stringify(await h.ctx.getPos('AlAdhan', 'prayer times'))), {
    lat: 30.8, lon: 31.1, gps: true
  });
  assert.equal(h.reads(), 1);
  assert.match(h.disclosure(), /AlAdhan/);
});

