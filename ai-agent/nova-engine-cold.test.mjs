/* صف «الموديل» في التقرير الذاتي: المحرك البارد مش فشل.
 *
 * عيب ١٤ ديسمبر (تقرير فتحي: تطبيق 1217، الملف سليم 396,705,472 بايت): الصف طلع FAIL والمحرك
 * NOT_LOADED. السبب إن المحرك بيتحمّل lazily جوه أول generate()، والتقرير بصّ عليه قبل أي رد.
 * الحكم بقى في دالة نقية: pass / cold (بارد — لا pass ولا fail) / fail / nodownload / loading.
 * «بارد» بيظهر بس لما الملف كامل؛ ملف ناقص أو محرك مسجّل ERROR يفضل FAIL.
 *
 * Run: node --test ai-agent/nova-engine-cold.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function slice(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, name + ' مش موجودة في الصفحة');
  let i = page.indexOf('{', at), depth = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return page.slice(at, i);
}

const ctx = vm.createContext({ console, String, Number });
vm.runInContext(slice('nvEngineRowState'), ctx);
const row = (sj) => vm.runInContext('nvEngineRowState(' + JSON.stringify(sj) + ')', ctx).state;

const INTACT = { ready: true, engineReady: false, state: 'NOT_LOADED', fileBytes: 396705472, expectedBytes: 396705472, engine: 'llama.cpp' };

test('ملف سليم + محرك ما اتحملش = بارد، لا pass ولا fail', () => {
  assert.equal(row(INTACT), 'cold');
});

test('محرك شغال = pass', () => {
  assert.equal(row({ ...INTACT, engineReady: true }), 'pass');
});

test('ملف ناقص = fail (الحالة الجديدة ما بتغطيش فشل حقيقي)', () => {
  assert.equal(row({ ...INTACT, fileBytes: 1000 }), 'fail');
  assert.equal(row({ ...INTACT, fileBytes: 0, state: 'NOT_LOADED' }), 'fail');
});

test('محرك مسجّل ERROR = fail حتى لو الملف كامل', () => {
  assert.equal(row({ ...INTACT, engine: 'llama.cpp ERROR: load failed' }), 'fail');
});

test('المحرك بيحمّل = loading، والمش منزّل خالص = nodownload', () => {
  assert.equal(row({ ...INTACT, state: 'LOADING' }), 'loading');
  assert.equal(row({ ready: false, engineReady: false, state: 'ABSENT', fileBytes: 0 }), 'nodownload');
});

test('مفيش حجم متوقع = مش مثبت إن الملف كامل، فمش بارد', () => {
  assert.equal(row({ ...INTACT, expectedBytes: 0 }), 'fail');
});

test('الصف بيستخدم الحكم، وبارد بيرجع cannot (رمادي) مش أحمر', () => {
  const at = page.indexOf("await run('الموديل'");
  const body = page.slice(at, page.indexOf('\n  });', at));
  assert.match(body, /var _row=nvEngineRowState\(sj\)/, 'الصف مش بيستخدم الحكم');
  const cold = body.slice(body.indexOf("_row.state==='cold'"));
  assert.match(cold.slice(0, 260), /cannot:true/, 'بارد بيرجع فشل أحمر');
  assert.match(cold.slice(0, 260), /بارد/, 'الحالة مش مسمّاة');
});
