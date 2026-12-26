/* Test: خريطة الحزمة لازم تتقرا فعلًا — مش بس يكون العنصر موجود.
 * بوابة v165/v166: العنصر `nvSelfMapData` كان في الـDOM (٨٦ كيلو JSON سليم)، بس `__nvSelfMapSrc`
 * فضل "apk" لأن selfMapLoad() بتشتغل قبل العنصر بـ٩٤١ كيلو ومفيش إعادة محاولة.
 * Run: node --test ai-agent/selfmap-load-order.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function grab(name) {
  const i = page.indexOf('function ' + name + '(');
  assert.ok(i > 0, name + ' مش موجودة');
  let d = 0;
  for (let j = page.indexOf('{', i); j < page.length; j++) {
    if (page[j] === '{') d++;
    else if (page[j] === '}') { d--; if (!d) return page.slice(i, j + 1); }
  }
  return '';
}

const MAP = { identity: { name: 'نوفا' }, counts: { screens: 18 } };

function sandbox(elementText) {
  const timers = [];
  const sb = {
    console, String, Object, Number, JSON, Array, RegExp, Math, Date,
    SELFMAP: null, window: null,
    document: { readyState: 'loading', getElementById: () => (elementText == null ? null : { textContent: elementText }), addEventListener: (ev, fn) => { sb.__domReady = fn; } },
    XMLHttpRequest: function () { return { open() {}, send() {}, onload: null }; },
    fetch: () => ({ then: () => ({ then: () => ({ catch: () => {} }) }) }),
    setTimeout: (fn) => { timers.push(fn); return timers.length; },
  };
  sb.window = sb; sb.globalThis = sb;
  vm.createContext(sb);
  vm.runInContext(grab('selfMapLoad') + '\n' + grab('nvSelfMapBoot') + '\nglobalThis.__load=selfMapLoad;globalThis.__boot=nvSelfMapBoot;', sb);
  return { sb, timers };
}

test('لو العنصر لسه مش موجود وقت التحميل: بيعيد المحاولة وبيلقطه', () => {
  /* المحاكاة: أول نداء مالقيش العنصر، وبعد كده بقى موجود (زي ما بيحصل في الصفحة). */
  const box = sandbox(null);
  box.sb.__load();
  assert.equal(box.sb.window.__nvSelfMapSrc, 'apk', 'من غير العنصر المصدر لازم يبقى apk');
  box.sb.document.getElementById = () => ({ textContent: JSON.stringify(MAP) });
  box.sb.__boot(4);                       /* DOMContentLoaded */
  assert.equal(box.sb.window.__nvSelfMapSrc, 'bundle', 'بعد ما العنصر ظهر المصدر لازم يبقى bundle');
  assert.equal(box.sb.SELFMAP.counts.screens, 18);
});

test('إعادة المحاولة مابتوقفش لما العنصر مش موجود خالص (صفحة الـAPK)', () => {
  const box = sandbox(null);
  box.sb.__load();
  box.sb.__boot(4);
  assert.equal(box.sb.window.__nvSelfMapSrc, 'apk');
});

test('لو الحزمة فيها خريطة من الأول: مفيش جلب لملف الـAPK', () => {
  const box = sandbox(JSON.stringify(MAP));
  let fetched = 0;
  box.sb.fetch = () => { fetched++; return { then: () => ({ then: () => ({ catch: () => {} }) }) }; };
  box.sb.__load();
  assert.equal(box.sb.window.__nvSelfMapSrc, 'bundle');
  assert.equal(fetched, 0, 'جلب selfmap.json مش لازم يحصل وخريطة الحزمة موجودة');
});

test('الحاجز على «جاية من الحزمة» مش على «فيه خريطة»', () => {
  assert.match(grab('selfMapLoad'), /if\(SELFMAP&&window\.__nvSelfMapSrc==='bundle'\)\{return;\}/);
});
