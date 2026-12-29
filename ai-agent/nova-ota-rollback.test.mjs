// الرجوع للنسخة السابقة: بإيد المستخدم وبإيد التطبيق.
//
// اللي بيتقاس: الزرار بيرجّع الحزمة المحفوظة في prev لمكان html ويعيد التحميل، ولو مفيش prev
// بيرجع لصفحة التطبيق الأصلية (وبيقول الحقيقة لو مفيش حاجة أصلاً). والرجوع التلقائي بيحصل
// بعد فشلين ورا بعض، ومابيحصلش لو مفيش تحديث صغير شغال.
// اللي مابيتقاسش: إعادة التحميل نفسها (محتاجة متصفح) — بتتسجل هنا كنداء.
//
// التشغيل: node --test ai-agent/nova-ota-rollback.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function sliceFn(name) {
  let at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, 'مش لاقي الدالة ' + name);
  if (page.slice(at - 6, at) === 'async ') { at -= 6; }
  let i = page.indexOf('{', at);
  let depth = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return page.slice(at, i);
}

/* مخزن IndexedDB مزيّف: نفس الشكل اللي الكود بيستعمله (transaction().objectStore()). */
function fakeIdb(store) {
  const os = () => ({
    put(v, k) { store[k] = v; },
    get(k) {
      const req = { result: undefined, onsuccess: null, onerror: null };
      setTimeout(() => { req.result = store[k]; if (req.onsuccess) { req.onsuccess(); } }, 0);
      return req;
    },
    delete(k) { delete store[k]; }
  });
  return {
    open() {
      const req = { result: null, onsuccess: null, onerror: null, onupgradeneeded: null };
      setTimeout(() => {
        req.result = {
          createObjectStore() {},
          transaction() {
            const t = { objectStore: os, oncomplete: null, onerror: null, onabort: null };
            setTimeout(() => { if (t.oncomplete) { t.oncomplete(); } }, 0);
            return t;
          }
        };
        if (req.onsuccess) { req.onsuccess(); }
      }, 0);
      return req;
    }
  };
}

function world(opts) {
  opts = opts || {};
  const store = Object.assign({}, opts.ls || {});
  const idb = Object.assign({}, opts.idb || {});
  const said = [];
  let reloads = 0;
  const els = {};
  const ctx = {
    console: { log() {} },
    Date, Math, JSON, setTimeout, clearTimeout, Number, String, TextDecoder,
    localStorage: {
      getItem: (k) => (Object.prototype.hasOwnProperty.call(store, k) ? store[k] : null),
      setItem: (k, v) => { store[k] = String(v); },
      removeItem: (k) => { delete store[k]; }
    },
    indexedDB: fakeIdb(idb),
    document: {
      getElementById: (id) => (els[id] = els[id] || { id, textContent: '', innerHTML: '', appendChild() {} }),
      createElement: () => ({ textContent: '', disabled: false, onclick: null })
    },
    location: { replace: () => { reloads++; }, reload: () => { reloads++; }, pathname: '/index.html' }
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(
    'window.__nvVC=' + (opts.vc || 1309) + ';\n'
      + sliceFn('fmtVer') + '\n' + sliceFn('nvDb') + '\n' + sliceFn('nvIdbPut') + '\n' + sliceFn('nvIdbGetKey') + '\n'
      + sliceFn('nvIdbPutKey') + '\n' + sliceFn('nvIdbDelKey') + '\n' + sliceFn('nvOtaMsg') + '\n'
      + sliceFn('nvOtaApply') + '\n' + sliceFn('nvOtaPrev') + '\n' + sliceFn('nvOtaRollbackState') + '\n'
      + sliceFn('nvOtaAppPageSource') + '\n' + sliceFn('nvOtaSavePrev') + '\n' + sliceFn('nvOtaRollbackOriginal') + '\n'      + sliceFn('nvVerLabel') + '\n' + sliceFn('nvVc') + '\n'
      + sliceFn('nvOtaRollback') + '\n' + sliceFn('nvOtaBad') + '\n' + sliceFn('nvOtaGood'),
    ctx
  );
  /* get() بيستخدم onsuccess، فالغلاف المزيّف بيرجّع القيمة فورًا. */
  ctx.__store = idb;
  return { ctx, store, idb, said, els, reloads: () => reloads, run: (c) => vm.runInContext(c, ctx) };
}

const big = (tag) => '<html>' + tag + '</html>' + 'x'.repeat(60000);

test('مفيش نسخة سابقة ومفيش تحديث شغال: الزرار بيقول الحقيقة ومش بيتفعّل', () => {
  const w = world({});
  const st = w.run('nvOtaRollbackState()');
  assert.equal(st.can, false);
  assert.match(st.label, /مفيش نسخة سابقة محفوظة/);
});

test('تحديث شغال من غير prev: الرجوع بيرجّع لصفحة التطبيق الأصلية', () => {
  const w = world({ ls: { nvOtaArt: '999', nvOtaVer: '1311' } });
  const st = w.run('nvOtaRollbackState()');
  assert.equal(st.can, true);
  assert.match(st.label, /الأصلية/);
});

test('رجوع بعد تحديث بايظ: بيرجّع الحزمة السابقة ويكتبها مكان html', async () => {
  const w = world({
    ls: { nvOtaArt: '999', nvOtaVer: '1311', nvOtaPrev: JSON.stringify({ ver: '1310', art: '888' }) },
    idb: { html: big('bad'), prev: big('good') }
  });
  w.run('nvOtaRollback()');
  await new Promise((r) => setTimeout(r, 30));
  assert.equal(w.idb.html, w.idb.prev, 'html ماتغيّرش للنسخة السابقة');
  assert.equal(w.store.nvOtaVer, '1310');
  assert.equal(w.store.nvOtaArt, '888');
  assert.equal(w.store.nvOtaTry, '0');
  assert.equal(w.reloads(), 1, 'مفيش إعادة تحميل بعد الرجوع');
});

test('النسخة السابقة المحفوظة ناقصة: مابيرجّعش ومابيوعدش', async () => {
  const w = world({
    ls: { nvOtaArt: '999', nvOtaVer: '1311', nvOtaPrev: JSON.stringify({ ver: '1310', art: '888' }) },
    idb: { html: big('bad'), prev: 'ناقص' }
  });
  w.run('nvOtaRollback()');
  await new Promise((r) => setTimeout(r, 30));
  assert.equal(w.reloads(), 0, 'عمل reload بحزمة ناقصة');
  assert.match(w.els['otaNote'].textContent, /مش سليمة/);
});

test('رجوع تلقائي بعد فشلين ورا بعض', async () => {
  const w = world({
    ls: { nvOtaArt: '999', nvOtaVer: '1311', nvOtaPrev: JSON.stringify({ ver: '1310', art: '888' }) },
    idb: { html: big('bad'), prev: big('good') }
  });
  assert.equal(w.run('nvOtaBad("cut")'), false, 'رجع من أول فشل');
  await new Promise((r) => setTimeout(r, 5));
  assert.equal(w.run('nvOtaBad("cut")'), true, 'مرجعش بعد فشلين');
  await new Promise((r) => setTimeout(r, 30));
  assert.equal(w.reloads(), 1, 'مفيش رجوع فعلي بعد فشلين');
});

test('رد سليم بيصفّر العدّاد', () => {
  const w = world({ ls: { nvOtaArt: '999', nvOtaBadN: '1' } });
  w.run('nvOtaGood()');
  assert.equal(w.store.nvOtaBadN, undefined);
});

test('من غير تحديث صغير شغال: العدّاد مابيتحركش ومفيش رجوع', () => {
  const w = world({});
  assert.equal(w.run('nvOtaBad("cut")'), false);
  assert.equal(w.store.nvOtaBadN, undefined);
});

/* ---- من غير توكن: الفحص والتنزيل من raw العام ---- */
function netWorld(opts) {
  opts = opts || {};
  const said = [];
  const store = {};
  const ctx = {
    console: { log() {} },
    Date, Math, JSON, Number, String, isFinite, TextDecoder, TextEncoder,
    localStorage: {
      getItem: (k) => (k in store ? store[k] : null),
      setItem: (k, v) => { store[k] = String(v); },
      removeItem: (k) => { delete store[k]; }
    },
    nvOtaMsg: (t) => said.push(String(t)),
    nvUpInstall: () => {},
    nvOtaPaintRollback: () => {},
    nvOtaApply: () => {},
    nvOtaInfo: () => '',
    netWhy: (e) => 'سبب: ' + ((e && e.message) || e),
    nvShaHex: async () => 'abc',
    nvShaMatch: (a, b) => String(a).toLowerCase() === String(b).toLowerCase(),
    nvUnzipFirst: async () => ({ bytes: new TextEncoder().encode('x') }),
    nvIdbGetKey: (k, cb) => cb(null),
    nvIdbPutKey: (k, v, cb) => cb(true),
    nvIdbPut: (h, cb) => cb(false),
    document: { getElementById: () => ({ textContent: '', appendChild() {} }), createElement: () => ({}) },
    fetch: opts.fetch || (async () => { throw new Error('offline'); })
  };
  ctx.window = ctx; ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(
    'window.__nvVC=1309;\nvar NV_OTA_RAW=' + JSON.stringify((page.match(/var NV_OTA_RAW='([^']+)'/) || [, ''])[1]) + ';\n'
      + sliceFn('fmtVer') + '\n' + sliceFn('nvOtaRawUrl') + '\n' + sliceFn('nvOtaRemote') + '\n' + sliceFn('nvVc') + '\n' + sliceFn('nvOtaShow'),
    ctx
  );
  return { ctx, said, store, run: (c) => vm.runInContext(c, ctx) };
}

test('الفحص من غير توكن: بيقرا ota/ota.json من raw ويرجّع الحزمة', async () => {
  const w = netWorld({
    fetch: async (u) => {
      assert.ok(String(u).indexOf('raw.githubusercontent.com') > 0, 'مش بيقرا من raw: ' + u);
      assert.ok(String(u).indexOf('ota/ota.json') > 0);
      return { ok: true, status: 200, json: async () => ({ base: 1309, minNative: 1012, seq: 2, bundle: { path: 'ota/bundles/x.zip', size: 388265, sha256: 'deadbeef', ver: 4 } }) };
    }
  });
  const info = await w.run('nvOtaRemote()');
  assert.equal(info.base, 1309);
  assert.equal(info.seq, 2);
  assert.equal(info.path, 'ota/bundles/x.zip');
  assert.equal(info.sha, 'deadbeef');
});

test('الفحص من غير نت: بيقول «مش قادر أفحص» مش «إنت على أحدث نسخة»', async () => {
  const w = netWorld({});
  await w.run('nvOtaShow()');
  const msg = w.said.join('\n');
  assert.match(msg, /مش قادر أفحص/);
  assert.ok(!/أحدث نسخة/.test(msg), 'لسه بيطمّنه إنه على أحدث نسخة وهو مش عارف');
});

/* ---- حفظ النسخة السابقة قبل أي تحديث (عيب فتحي ٢٢ ديسمبر) ---- */

test('أول تحديث على صفحة الـAPK: بنحفظ صفحة الأصل كنسخة سابقة من الجسر', async () => {
  const w = world({ vc: 1311, ls: {}, idb: { html: big('apk-page') } });
  w.ctx.Android = { otaAppPage: () => JSON.stringify({ ok: true, html: big('apk-asset') }) };
  const r = await w.run('nvOtaSavePrev()');
  assert.equal(r.saved, true, 'مفيش نسخة سابقة اتحفظت');
  assert.equal(r.apk, true, 'المصدر مش صفحة الأصل');
  assert.equal(w.idb.prev, big('apk-asset'), 'المحفوظ مش نص صفحة الأصل');
  assert.match(w.store.nvOtaPrev, /1311/, 'الرقم اللي هيظهر في الزرار مش مكتوب');
});

test('تحديث فوق حزمة شغالة: النسخة المحفوظة هي الحزمة القديمة مش الجديدة', async () => {
  const w = world({ vc: 1311, ls: { nvOtaArt: '11', nvOtaVer: '1311', nvOtaSeq: '1' }, idb: { html: big('old-bundle') } });
  const r = await w.run('nvOtaSavePrev()');
  assert.equal(r.saved, true);
  assert.equal(r.apk, false);
  assert.equal(w.idb.prev, big('old-bundle'), 'الحفظ واخد صفحة غلط');
  assert.match(w.store.nvOtaPrev, /1311/);
});

test('مفيش حزمة ومفيش جسر: مابيدّعيش إنه حفظ', async () => {
  const w = world({ vc: 1311, ls: {} });
  const r = await w.run('nvOtaSavePrev()');
  assert.equal(r.saved, false);
  assert.equal(w.store.nvOtaPrev, undefined, 'كتب نسخة سابقة من غير ما يحفظ حاجة');
});

test('الرجوع بعد الرجوع: النسخة المحفوظة مابتتمسحش، فالزرار شغال تاني', async () => {
  const w = world({
    ls: { nvOtaArt: '999', nvOtaVer: '1311', nvOtaPrev: JSON.stringify({ ver: '1310', art: '888' }) },
    idb: { html: big('bad'), prev: big('good') }
  });
  w.run('nvOtaRollback()');
  await new Promise((r) => setTimeout(r, 30));
  assert.ok(w.store.nvOtaPrev, 'nvOtaPrev اتمسح بعد أول رجوع');
  const st = w.run('nvOtaRollbackState()');
  assert.equal(st.can, true, 'الزرار بقى معطّل بعد أول رجوع');
});

test('الرجوع لصفحة الأصل خيار منفصل ومسمّى كده', async () => {
  const w = world({ ls: { nvOtaArt: '999', nvOtaVer: '1311' }, idb: { html: big('bundle') } });
  w.run('nvOtaRollbackOriginal()');
  await new Promise((r) => setTimeout(r, 30));
  assert.equal(w.store.nvOtaArt, undefined, 'الحزمة لسه معلّمة كشغالة');
  assert.match(w.store.nvOtaWhy, /صفحة التطبيق الأصلية/);
  assert.equal(w.reloads(), 1, 'مفيش إعادة تحميل');
});
