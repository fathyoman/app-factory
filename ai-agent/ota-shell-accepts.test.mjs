// Does the OTA shell actually accept the bundle we are about to ship, and still refuse an old one?
//
// The shell is the only thing standing between a stored web bundle and the screen, so its version
// rule is checked here by running its own script, not by looking for strings in it:
//
//   * one rule decides: the bundle runs on any app whose versionCode is >= the bundle's minNative;
//   * a stored page with no NOVA-BUILD stamp (or a stamp of 0) is dropped as 'oldpage'.
//
// Why this file exists (23 December, from Fathy's phone): ota/ota.json pointed at a bundle stamped
// vc=1313 while the installed APK was 1314, so a 1314 phone downloaded it, stored it, and the shell
// threw it away on the next boot.
//
// 27 December (the parent measured it on base=1368): the old pair of rules disagreed with the page
// (index.html accepted base<=VC, the shell demanded base>=VC), so a bundle either never downloaded
// or downloaded and got thrown away. Both sides now use minNative only; base is information.
//
//   node --test ai-agent/ota-shell-accepts.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import zlib from 'node:zlib';
import crypto from 'node:crypto';

const SHELL = fs.readFileSync(new URL('../ota/nova-shell.html', import.meta.url), 'utf8');
const BODY = SHELL.match(/<script>([\s\S]*?)<\/script>/)[1];

/** A page as the bundle ships it: the stamp first, the NOVA-OTA meta last. */
function bundle({ stampVc, base, minNative = 1012, ver = 24, filler = 60000 }) {
  const meta = JSON.stringify({ ver, base, minNative });
  return '<!--NOVA-BUILD vc=' + stampVc + '-->\n' + '<!DOCTYPE html><html><body>' +
    'x'.repeat(filler) + '</body></html>\n<!--NOVA-OTA ' + meta + '-->';
}

/**
 * Run the shell's own script for a phone at `vc` that has `stored` in localStorage and `html` in
 * the bundle store. Returns what the shell decided: whether it fell back to the app's own page,
 * the reason it dropped the bundle (nvOtaWhy), and the page it wrote if it used the bundle.
 */
function runShell({ vc, stored = {}, html = null }) {
  const ls = new Map(Object.entries(stored));
  const result = { fellBack: false, why: null, written: null, url: null };
  const pending = [];
  const later = (fn) => pending.push(fn);

  const localStorage = {
    getItem: (k) => (ls.has(k) ? ls.get(k) : null),
    setItem: (k, v) => { ls.set(k, String(v)); },
    removeItem: (k) => { ls.delete(k); },
  };

  const store = { html, prev: null };
  const makeRequest = () => {
    const req = {};
    later(() => {
      req.result = {
        transaction: () => ({
          objectStore: () => ({
            get: (key) => {
              const r = {};
              later(() => { r.result = store[key] == null ? null : store[key]; if (r.onsuccess) r.onsuccess(); });
              return r;
            },
            delete: () => {},
            put: () => {},
          }),
        }),
      };
      if (req.onsuccess) req.onsuccess();
    });
    return req;
  };

  const sandbox = {
    localStorage,
    indexedDB: { open: () => makeRequest() },
    location: { replace: (u) => { result.fellBack = true; result.url = u; } },
    document: {
      open: () => {},
      close: () => {},
      write: (h) => { result.written = h; sandbox.window.__nvBooted = 1; },
    },
    setTimeout: (fn) => { later(fn); return 1; },
    console,
  };
  sandbox.window = sandbox;
  vm.createContext(sandbox);
  const script = BODY.replace("Number('__NOVA_VC__')", String(vc));
  vm.runInContext(script, sandbox);

  // Drain the callbacks the shell queued (indexedDB reads, the boot check), in order.
  for (let guard = 0; pending.length && guard < 50; guard++) pending.shift()();

  result.why = ls.has('nvOtaWhy') ? ls.get('nvOtaWhy') : null;
  return result;
}

const storedBundle = (base, minNative = 1012) => ({
  nvOtaArt: '23',
  nvOtaBase: String(base),
  nvOtaMin: String(minNative),
  nvOtaVer: '23',
});

test('a bundle stamped one above the installed app is accepted', () => {
  // What build-nova-web.yml makes after a 1314 release: base = 216 + 1098 + 1 = 1315.
  const html = bundle({ stampVc: 1315, base: 1315 });
  const r = runShell({ vc: 1314, stored: storedBundle(1315), html });
  assert.equal(r.why, null, 'the bundle was dropped: ' + r.why);
  assert.equal(r.fellBack, false, 'the shell fell back to the app page');
  assert.ok(r.written && r.written.includes('NOVA-BUILD vc=1315'), 'the bundle was not the page that ran');
});

test('a bundle stamped below the app runs, because minNative is what decides', () => {
  /* ٢٧ ديسمبر: كان ده مرفوض بـ'oldpage' وده اللي كان بيخلّي حزمة أساسها 1368 تتنزّل على
     تطبيق 1369 وتترمي. الختم بقى وجوده وسلامته بس؛ الحكم لـminNative. */
  const html = bundle({ stampVc: 1313, base: 1313, minNative: 1012, ver: 23 });
  const r = runShell({ vc: 1314, stored: storedBundle(1313), html });
  assert.equal(r.why, null, 'حزمة أساسها أقدم من التطبيق اترفضت: ' + r.why);
  assert.equal(r.fellBack, false);
  assert.ok(r.written && r.written.includes('NOVA-BUILD vc=1313'), 'the bundle was not the page that ran');
});

test('a stored page with no NOVA-BUILD stamp is still refused as oldpage', () => {
  const html = bundle({ stampVc: 1314, base: 1314 }).replace(/<!--NOVA-BUILD vc=\d+-->\n/, '');
  const r = runShell({ vc: 1314, stored: storedBundle(1314), html });
  assert.equal(r.why, 'oldpage');
  assert.equal(r.written, null);
});

test('a bundle stamped with the installed versionCode itself is accepted', () => {
  /* ده بالظبط اللي بيحصل في الواقع: الحزمة بتختم بـbase، والـbase هو versionCode الـAPK اللي
     اتبنت منه. الشرط القديم (<=) كان بيرفضها، فكل حزمة كانت بتتحفظ وتترفض في الصمت. */
  const html = bundle({ stampVc: 1314, base: 1314 });
  const r = runShell({ vc: 1314, stored: storedBundle(1314), html });
  assert.equal(r.why, null, 'حزمة بنفس نسخة التطبيق اترفضت: ' + r.why);
  assert.ok(r.written, 'الصفحة ماتكتبتش');
});

test('a bundle whose base is below the app is accepted (the case that used to be stale)', () => {
  /* القياس بتاع الأب: base=1368 · VC=1369 — قبل كده الشل كان بيرميها 'stale'. */
  const html = bundle({ stampVc: 1320, base: 1313, minNative: 1012 });
  const r = runShell({ vc: 1314, stored: storedBundle(1313), html });
  assert.equal(r.why, null, 'لسه بتترفض: ' + r.why);
  assert.ok(r.written, 'الصفحة ماتكتبتش');
});

test('a bundle that needs a newer app than this one is still refused as newpage', () => {
  const html = bundle({ stampVc: 1315, base: 1315, minNative: 1400 });
  const r = runShell({ vc: 1314, stored: storedBundle(1315, 1012), html });
  assert.equal(r.why, 'newpage');
  assert.equal(r.written, null);
});

test('with no stored bundle the shell goes straight to the app page', () => {
  const r = runShell({ vc: 1314, stored: {} });
  assert.equal(r.fellBack, true);
  assert.equal(r.written, null);
});

/** The one page inside a bundle zip, without shelling out: our bundles hold a single deflated file. */
function pageFromZip(buf) {
  assert.equal(buf.readUInt32LE(0), 0x04034b50, 'the bundle is not a zip');
  const method = buf.readUInt16LE(8);
  const compSize = buf.readUInt32LE(18);
  const nameLen = buf.readUInt16LE(26);
  const extraLen = buf.readUInt16LE(28);
  const start = 30 + nameLen + extraLen;
  const data = buf.subarray(start, start + compSize);
  const raw = method === 8 ? zlib.inflateRawSync(data) : data;
  return raw.toString('utf8');
}

test('the published pointer agrees with itself, and the app one release behind accepts it', () => {
  // The fault of 22 December: ota/ota.json said base 1314 while the zip it pointed at was stamped
  // 1313, so the phone downloaded a page the shell would throw away. The pointer and the page have
  // to agree, and the app the bundle was made for has to accept it: base = that app + 1.
  const ota = JSON.parse(fs.readFileSync(new URL('../ota/ota.json', import.meta.url), 'utf8'));
  const zip = fs.readFileSync(new URL('../' + ota.bundle.path, import.meta.url));
  assert.equal(zip.length, ota.bundle.size, 'the published size and the file disagree');
  assert.equal(crypto.createHash('sha256').update(zip).digest('hex'), ota.bundle.sha256,
    'the published sha256 and the file disagree');
  const html = pageFromZip(zip);
  const stamp = Number((html.match(/<!--NOVA-BUILD vc=(\d+)-->/) || [])[1]);
  const meta = JSON.parse((html.match(/<!--NOVA-OTA (\{[^}]*\})-->/) || [])[1]);
  assert.equal(stamp, ota.base, 'the stamp inside the bundle is not the base in ota/ota.json');
  assert.equal(meta.base, ota.base, 'the bundle meta base is not the base in ota/ota.json');
  assert.ok(html.indexOf('</html>') > 0, 'the bundle page has no closing html');
  const installed = ota.base - 1; // the release this bundle was built for
  const r = runShell({ vc: installed, stored: storedBundle(ota.base), html });
  assert.equal(r.why, null, 'the published bundle is dropped on the app it was built for: ' + r.why);
  assert.equal(r.fellBack, false, 'the shell fell back to the app page instead of running the bundle');
  assert.ok(r.written && r.written.includes('NOVA-BUILD vc=' + stamp), 'the bundle was not the page that ran');
});
