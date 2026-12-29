import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
function sourceOf(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at >= 0, name + ' is missing');
  let i = page.indexOf('{', at), depth = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}' && --depth === 0) return page.slice(at, i + 1);
  }
  throw new Error('unterminated ' + name);
}
const storage = new Map();
const window = {};
const sessionStorage = {
  getItem: key => storage.has(key) ? storage.get(key) : null,
  setItem: (key, value) => storage.set(key, String(value)),
  removeItem: key => storage.delete(key)
};
const sb = vm.createContext({ Date, String, Number, Math, JSON, window, sessionStorage });
vm.runInContext(
  sourceOf('nvFailedTurnRead') + ';' +
  sourceOf('nvFailedTurnSave') + ';' +
  sourceOf('nvFailedTurnClear') + ';' +
  sourceOf('nvFailedTurnFinalize') + ';' +
  sourceOf('nvRetryPrompt') + ';' +
  'globalThis.retry=nvRetryPrompt;globalThis.save=nvFailedTurnSave;globalThis.clear=nvFailedTurnClear;globalThis.finish=nvFailedTurnFinalize;',
  sb
);

test('retry cue restores the exact original request after a timeout', () => {
  const original = 'حلل التقرير الطويل وحدد كل المشاكل واصلحها';
  const result = sb.retry('حاول تاني', { text: original, at: 1000 }, 2000);
  assert.equal(result.retry, true);
  assert.equal(result.text, original);
});

test('retry cue accepts common Egyptian spellings but does not rewrite a new request', () => {
  const saved = { text: 'افتح التطبيق وبعدها ابحث عن الملف', at: 1000 };
  for (const cue of ['حاول تاني', 'حاول ثاني', 'جرب تاني', 'جرب ثاني', 'جرّب تاني', 'try again']) {
    assert.equal(sb.retry(cue, saved, 2000).text, saved.text, cue);
  }
  const fresh = 'حاول تاني تشرحلي الفرق بين الموديلين';
  assert.equal(sb.retry(fresh, saved, 2000).retry, false);
});

test('expired or missing failed requests are never guessed', () => {
  assert.equal(sb.retry('حاول تاني', null, 2000).retry, false);
  assert.equal(sb.retry('حاول تاني', { text: 'طلب قديم', at: 1000 }, 1801001).retry, false);
  assert.equal(sb.retry('حاول تاني', { text: '   ', at: 1000 }, 2000).retry, false);
});

test('the real send path stores the original prompt on failure and clears it only after success', () => {
  assert.match(page, /function nvFailedTurnSave\(text,reason\)/);
  assert.match(page, /nvFailedTurnSave\(window\.__nvActiveUserText,'in-flight'\)/);
  assert.match(page, /nvFailedTurnFinalize\(nvTurnPrompt,reply,nvTurnFailed/);
  assert.match(page, /nvTurnPrompt=String\(text\|\|''\);\s*window\.__nvActiveUserText=nvTurnPrompt;/);
  assert.match(page, /_retrySaved=nvRetryPrompt\(text,window\.__nvFailedTurn,Date\.now\(\)\)/);
  assert.match(page, /function nvFailedTurnClear\(\)\{\s*window\.__nvFailedTurn=null/);
  assert.match(page, /function nvFailedTurnFinalize\(text,reply,failed,reason\)/);
  assert.match(page, /sessionStorage\.setItem\('nova\.failedTurn\.v1'/);
  assert.match(page, /sessionStorage\.removeItem\('nova\.failedTurn\.v1'/);
});
test('the request is snapshotted before waiting and the active turn owns cleanup', () => {
  assert.match(page, /nvFailedTurnSave\(window\.__nvActiveUserText,'in-flight'\)/);
  assert.match(page, /var turnGen=CHATGEN,nvTurnPrompt=''/);
  assert.match(page, /nvFailedTurnFinalize\(nvTurnPrompt,reply,nvTurnFailed/);
  assert.match(page, /if\(turnGen===CHATGEN\)\{try\{window\.__nvSentFromPend=0/);
});

test('retry handoff cancels the old provider and watchdog without closing the new turn', () => {
  assert.match(page, /window\.__nvWatch\.stop\(\);window\.__nvWatch=null/);
  assert.match(page, /_oldAbort\.abort\(\);window\.__nvProviderAbort=null/);
  assert.match(page, /if\(turnGen!==CHATGEN\)\{return;\}\s*if\(window\.__nvTurnClosed\)/);
});

test('failed request survives page reload within the same WebView session', () => {
  const original = 'راجع الكود وحدد سبب انقطاع الرد ثم أصلحه';
  sb.save(original, 'network timeout');
  const persisted = storage.get('nova.failedTurn.v1');
  assert.ok(persisted);
  sb.clear();
  storage.set('nova.failedTurn.v1', persisted);
  const result = sb.retry('حاول ثاني', null, Date.now());
  assert.equal(result.retry, true);
  assert.equal(result.text, original);
});

test('unrelated requests do not reuse a saved failed request', () => {
  sb.save('الطلب القديم', 'timeout');
  assert.equal(sb.retry('اشرحلي حاجة تانية', null, Date.now()).retry, false);
});

test('successful completion clears the persisted retry snapshot', () => {
  sb.save('طلب نجح', '');
  sb.clear();
  assert.equal(storage.has('nova.failedTurn.v1'), false);
  assert.equal(sb.retry('حاول تاني', null, Date.now()).retry, false);
});

test('the in-memory snapshot also expires after 30 minutes', () => {
  sb.clear();
  let clock = 1000;
  sb.Date = { now: () => clock };
  sb.save('طلب محفوظ في الذاكرة', 'timeout');
  assert.ok(sb.window.__nvFailedTurn);
  clock = 1801001;
  const expired = sb.retry('حاول تاني', null, clock);
  assert.equal(expired.retry, false);
  assert.equal(sb.window.__nvFailedTurn, null);
  assert.equal(storage.has('nova.failedTurn.v1'), false);
  sb.Date = Date;
});

test('oversized requests are rejected rather than silently truncated', () => {
  sb.clear();
  const original = 'س'.repeat(48001);
  assert.equal(sb.save(original, 'timeout'), null);
  assert.equal(storage.has('nova.failedTurn.v1'), false);
  assert.equal(sb.retry('حاول تاني', { text: 'س'.repeat(48001), at: Date.now() }, Date.now()).retry, false);
});

test('a slow first provider cannot abort the whole turn before its provider timeout', () => {
  assert.doesNotMatch(page, /NV_FIRST_TOKEN_MS/);
  assert.doesNotMatch(page, /first token deadline .*request aborted/);
  assert.match(page, /var __cap=liveOn\?Math\.min\(NV_LIVE_FIRST_BYTE_MS[\s\S]{0,180}nvTryWindowMs\(mi\)/);
  assert.match(page, /fetchT\(P\.url,[\s\S]{0,120},20000,sig\)/);
  assert.match(page, /var NV_TURN_MAX_MS=75000/);
});

test('a visible timeout message is not treated as a successful answer', () => {
  sb.clear();
  const original = 'راجع الملف وحدد سبب انقطاع الرد';
  const result = sb.finish(original, 'الطلب اتقطع قبل ما يوصل رد', true, 'deadline');
  assert.equal(result.success, false);
  assert.equal(result.saved, true);
  const retry = sb.retry('حاول تاني', null, Date.now());
  assert.equal(retry.retry, true);
  assert.equal(retry.text, original);
});

test('an unexpected thrown failure preserves the original prompt', () => {
  sb.clear();
  const original = 'حلل المشروع كله';
  const result = sb.finish(original, null, true, 'TypeError');
  assert.equal(result.success, false);
  assert.equal(result.saved, true);
  assert.equal(sb.retry('جرب ثاني', null, Date.now()).text, original);
});

test('only a real successful reply clears the failed request', () => {
  sb.clear();
  sb.save('طلب سابق', 'timeout');
  const result = sb.finish('طلب جديد', 'إجابة فعلية', false, '');
  assert.equal(result.success, true);
  assert.equal(storage.has('nova.failedTurn.v1'), false);
  assert.equal(sb.window.__nvActiveUserText, '');
});
