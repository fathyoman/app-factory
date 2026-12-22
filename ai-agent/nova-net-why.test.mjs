// A network failure must not reach the screen as "Failed to fetch".
//
// Run: node --test ai-agent/nova-net-why.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function fn() {
  const i = page.indexOf('function netWhy(e){');
  assert.ok(i > 0, 'netWhy is gone');
  let j = page.indexOf('{', i), depth = 0;
  for (; j < page.length; j++) {
    if (page[j] === '{') depth++;
    else if (page[j] === '}') { depth--; if (depth === 0) { j++; break; } }
  }
  return page.slice(i, j);
}

const ctx = {};
vm.createContext(ctx);
vm.runInContext(fn(), ctx);

test('the browser\'s own wording becomes a plain reason', () => {
  assert.equal(ctx.netWhy(new Error('Failed to fetch')), 'مفيش نت');
  assert.equal(ctx.netWhy(new Error('NetworkError when attempting to fetch resource.')), 'مفيش نت');
  assert.equal(ctx.netWhy(new Error('Load failed')), 'مفيش نت');
});

test('a cut-off request says so, not "no internet"', () => {
  assert.equal(ctx.netWhy(new Error('The operation was aborted.')), 'الشبكة بطيئة والطلب اتقطع');
});

test('anything else keeps its own text, because it is the evidence', () => {
  assert.equal(ctx.netWhy(new Error('GitHub رد 404')), 'GitHub رد 404');
});

test('the update check uses it', () => {
  assert.ok(page.includes("nvUpMsg('مش قادر أشوف آخر نسخة: '+netWhy(e))"), 'the update check still prints the raw error');
});

test('the small-update paths use it too, so the raw text has one way in', () => {
  /* البحث بقى من raw العام (من غير توكن)، والفحص اللي بيفشل بيقول «مش قادر أفحص» بسبب
     مفهوم من netWhy — مش نص الخطأ الخام. */
  assert.ok(/catch\(e\)\{err=netWhy\(e\);\}/.test(page), 'فحص التحديث الصغير بيطبع نص خام');
  assert.ok(page.includes("nvOtaMsg('فشل تحديث الواجهة: '+((e&&e.name==='AbortError')?'وقفت التنزيل':netWhy(e)));"), 'تنزيل الصفحة بيطبع نص خام');
});

test('the key test says «مفيش نت» when the check could not reach Google', () => {
  assert.ok(page.includes("out.textContent='المفتاح فيه مشكلة: '+netWhy(r.msg)"), 'the key test still prints raw text');
});
