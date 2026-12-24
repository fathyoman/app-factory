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
    /* التطبيق بقى يعمل reload حقيقي كمان (مش replace بس)، والاتنين بيتحسبوا كإعادة تحميل. */
    location: { replace: () => { reloads++; }, reload: () => { reloads++; }, pathname: '/index.html', href: '/index.html' }
  };
  ctx.window = ctx;
  ctx.globalThis = ctx;
  vm.createContext(ctx);
  vm.runInContext(
    'window.__nvVC=' + (opts.vc || 1309) + ';\n'
      + sliceFn('fmtVer') + '\n' + sliceFn('nvDb') + '\n' + sliceFn('nvIdbPut') + '\n' + sliceFn('nvIdbGetKey') + '\n'
      + sliceFn('nvIdbPutKey') + '\n' + sliceFn('nvIdbDelKey') + '\n' + sliceFn('nvOtaMsg') + '\n'
      + sliceFn('nvOtaApply') + '\n' + sliceFn('nvOtaPrev') + '\n' + sliceFn('nvOtaRollbackState') + '\n'
      + sliceFn('nvOtaRollback') + '\n' + sliceFn('nvOtaBad') + '\n' + sliceFn('nvOtaGood'),
    ctx
  );
  /* get() بيستخدم onsuccess، فالغلاف المزيّف بيرجّع القيمة فورًا. */
  ctx.__store = idb;
  return { ctx, store, idb, said, els, reloads: () => reloads, run: (c) => vm.runInContext(c, ctx) };
}

/* استنى الشرط نفسه بدل تأخير ثابت. سلسلة IndexedDB بتخلص على تايمر، وتحت حمل الـCI
   (ملفات تست بتشتغل بالتوازي) الـ٣٠ مللي كانت بتعدي قبلها فيفشل التست من غير عطل حقيقي. */
async function waitFor(fn, ms = 10000) {
  const t0 = Date.now();
  while (Date.now() - t0 < ms) { if (fn()) return true; await new Promise((r) => setTimeout(r, 5)); }
  return false;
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
  /* آخر حاجة بتحصل في الرجوع هي إعادة التحميل، فبنستناها هي: الكتابة في IndexedDB بعدها
     الكولباك بيكتب مفاتيح localStorage. */
  await waitFor(() => w.reloads() === 1);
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
  await waitFor(() => w.reloads() === 1);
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
      + sliceFn('fmtVer') + '\n' + sliceFn('nvOtaRawUrl') + '\n' + sliceFn('nvOtaRemote') + '\n'
      /* nvOtaShow بينده nvVc() — مصدرها الحقيقي لازم يكون في نفس السياق. */
      + sliceFn('nvVcStamp') + '\n' + sliceFn('nvVc') + '\n' + sliceFn('nvOtaShow'),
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
