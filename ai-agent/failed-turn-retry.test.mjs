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
const sb = vm.createContext({ Date, String, Number, Math });
vm.runInContext(sourceOf('nvRetryPrompt') + ';globalThis.retry=nvRetryPrompt;', sb);

test('retry cue restores the exact original request after a timeout', () => {
  const original = 'حلل التقرير الطويل وحدد كل المشاكل واصلحها';
  const result = sb.retry('حاول تاني', { text: original, at: 1000 }, 2000);
  assert.equal(result.retry, true);
  assert.equal(result.text, original);
});

test('retry cue accepts common Egyptian spellings but does not rewrite a new request', () => {
  const saved = { text: 'افتح التطبيق وبعدها ابحث عن الملف', at: 1000 };
  for (const cue of ['حاول تاني', 'جرب تاني', 'جرّب تاني', 'try again']) {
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
  assert.match(page, /window\.__nvFailedTurn=\{text:_failedText,at:Date\.now\(\)/);
  assert.match(page, /window\.__nvActiveUserText=String\(text\|\|''\)\.slice\(0,12000\)/);
  assert.match(page, /_retrySaved=nvRetryPrompt\(text,window\.__nvFailedTurn,Date\.now\(\)\)/);
  assert.match(page, /window\.__nvFailedTurn=null;window\.__nvActiveUserText=''/);
  assert.match(page, /if\(reply\)\{window\.__nvFailedTurn=null;window\.__nvActiveUserText=''/, 'failed request is retained when reply is empty');
});
