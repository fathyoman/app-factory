/* مسح مفتاح من الإعدادات لازم يمسحه من الموبايل، ومن النسخة الأصلية كمان.
 * اللي بيتأكد منه: الضغط على «امسح» بيشيل المفتاح من تخزين الصفحة، بيفضّي الخانة، بينادي جسر
 * المسح الأصلي لو موجود، ومسح مفتاح Gemini بيرمي كاش الموديلات. وفي الـJava: الجسر بيشيل
 * geminiKey وapiKey من SharedPreferences اللي agentConfig بيكتب فيها.
 * اللي مش بيتأكد منه: إن الـAPK المبني فيه الجسر فعلًا — ده بيتأكد في البناء نفسه. */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const java = readFileSync(
  new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', import.meta.url),
  'utf8'
);

function grab(marker) {
  const i = page.indexOf(marker);
  assert.ok(i > 0, 'مش لاقي ' + marker);
  const j = page.indexOf('\n}\n', i);
  assert.ok(j > i, 'الدالة مفتوحة من غير قفل: ' + marker);
  return page.slice(i, j + 3);
}

function harness(store) {
  const data = new Map(Object.entries(store));
  const cleared = [];
  const input = { id: 'key', value: 'AIza-stale' };
  const ctx = vm.createContext({
    GMODELS: ['gemini-test'],
    gmIdx: 0,
    confirm: () => true,
    localStorage: {
      getItem: (k) => (data.has(k) ? data.get(k) : null),
      setItem: (k, v) => data.set(k, String(v)),
      removeItem: (k) => data.delete(k),
    },
    document: {
      getElementById: (id) => (id === 'key' ? input : null),
    },
    Android: { clearModelKeys: (which) => cleared.push(which) },
    keyBadges: () => {},
    toast: () => {},
  });
  ctx.window = ctx;
  vm.runInContext(grab('function clearSavedKey('), ctx);
  return { ctx, data, cleared, input };
}

test('«امسح» بيشيل المفتاح من تخزين الصفحة', () => {
  const h = harness({ geminiKey: 'AIza-old' });
  h.ctx.clearSavedKey('geminiKey', 'key');
  assert.equal(h.data.has('geminiKey'), false, 'المفتاح فضل في التخزين بعد المسح');
});

test('«امسح» بيفضّي الخانة عشان مايبانش كأنه لسه محفوظ', () => {
  const h = harness({ geminiKey: 'AIza-old' });
  h.ctx.clearSavedKey('geminiKey', 'key');
  assert.equal(h.input.value, '', 'الخانة فضلت فيها القيمة القديمة');
});

test('مسح مفتاح Gemini بينادي الجسر الأصلي عشان النسخة الأصلية تتمسح كمان', () => {
  const h = harness({ geminiKey: 'AIza-old' });
  h.ctx.clearSavedKey('geminiKey', 'key');
  assert.deepEqual(h.cleared, ['geminiKey']);
});

test('مسح مفتاح Gemini بيرمي كاش الموديلات المبنية على المفتاح القديم', () => {
  const h = harness({ geminiKey: 'AIza-old', aiGModels2: '["gemini-x"]' });
  h.ctx.clearSavedKey('geminiKey', 'key');
  assert.equal(h.data.has('aiGModels2'), false, 'كاش الموديلات فضل');
});

test('مسح مفتاح مش Gemini ما بينادي جسر الموديل', () => {
  const h = harness({ groqKey: 'gsk-old' });
  h.ctx.clearSavedKey('groqKey', 'groqKey');
  assert.equal(h.data.has('groqKey'), false);
  assert.deepEqual(h.cleared, [], 'جسر الموديل اتنادى لمفتاح مش بتاعه');
});

test('الجسر مش موجود في النسخة القديمة: المسح بيكمل من غير ما يرمي', () => {
  const h = harness({ geminiKey: 'AIza-old' });
  delete h.ctx.Android;
  h.ctx.Android = undefined;
  assert.doesNotThrow(() => h.ctx.clearSavedKey('geminiKey', 'key'));
  assert.equal(h.data.has('geminiKey'), false);
});

test('الصفحة بتعرض «امسح» جنب المفتاح المحفوظ', () => {
  const kb = grab('function keyBadges(');
  assert.match(kb, /clearSavedKey\(/, 'مفيش أي طريق لمسح مفتاح محفوظ من الإعدادات');
  assert.match(page, /window\.clearSavedKey=clearSavedKey/, 'الدالة مش متاحة للزر');
});

test('الـJava عنده جسر مسح بيشيل المفتاحين من التخزين الأصلي', () => {
  const i = java.indexOf('public void clearModelKeys');
  assert.ok(i > 0, 'مفيش clearModelKeys في MainActivity');
  const body = java.slice(i, java.indexOf('@JavascriptInterface', i + 10));
  assert.match(body, /isTrustedCaller\(\)/, 'الجسر مفتوح لأي حد');
  assert.match(body, /remove\("geminiKey"\)/, 'geminiKey مش بيتشال');
  assert.match(body, /remove\("apiKey"\)/, 'apiKey مش بيتشال');
});

test('agentConfig لسه بيسيب الفاضي زي ما هو (ده سلوك مقصود ومكتوب)', () => {
  const i = java.indexOf('public void agentConfig');
  const body = java.slice(i, i + 1400);
  assert.match(body, /trim\(\)\.length\(\) > 0/, 'شرط الفاضي اتغيّر: الصفحة بتبعت فاضي كتير');
});
