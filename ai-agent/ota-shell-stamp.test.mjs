// A stored page must prove which build it came from before it replaces the app's own page.
//
// The shell prefers a stored web bundle, and an old bundle shows an old settings screen on a
// brand-new app with nothing on screen to say so. Every page is stamped with the native build it
// was made from, and a page without a stamp - or one from an older build - is dropped.
//
// Run: node --test ai-agent/ota-shell-stamp.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const shell = fs.readFileSync(new URL('../ota/nova-shell.html', import.meta.url), 'utf8');
const prep = fs.readFileSync(new URL('../scripts/prepare-www.sh', import.meta.url), 'utf8');
const web = fs.readFileSync(new URL('../.github/workflows/build-nova-web.yml', import.meta.url), 'utf8');

test('the shell refuses a stored page that cannot say which build it is', () => {
  assert.ok(shell.includes('NOVA-BUILD vc='), 'the shell never looks for the stamp');
  assert.ok(shell.includes("drop('oldpage')"), 'an old stored page is not dropped');
  /* ٢٧ ديسمبر: القاعدة بقت minNative بس. الختم بيتفحص وجوده وسلامته، ومش بيتقارن بنسخة
     التطبيق — الشرط القديم (الختم < VC يترفض) كان بيرمي أي حزمة أساسها أقدم من التطبيق،
     وده اللي خلّى الجهاز يقول «أنت على أحدث نسخة» والحزمة مش بتشتغل. */
  assert.ok(shell.includes('!bm||!(Number(bm[1])>0)'), 'a page with no stamp is trusted');
  assert.ok(!shell.includes('Number(bm[1])<VC'), 'the old stamp<VC rule is back and would drop every bundle built on an older APK');
  assert.ok(!shell.includes('Number(bm[1])<=VC'), 'the old <= rule is back');
});

test('a stored page built for a newer app than this one is refused', () => {
  assert.ok(shell.includes("drop('newpage')"), 'a page too new for this app is still used');
  assert.ok(shell.includes('Number(meta.minNative)>VC'), 'the bundle\'s own minimum native is ignored');
});

test('the check runs before the stored page is written into the document', () => {
  const checkAt = shell.indexOf("drop('oldpage')");
  const writeAt = shell.indexOf('document.write(html)');
  assert.ok(checkAt > 0 && writeAt > checkAt, 'the stored page is written before it is checked');
});

test('the shipped page is stamped with the version the APK carries', () => {
  assert.ok(prep.includes("<!--NOVA-BUILD vc=%s-->"), 'prepare-www.sh does not stamp app.html');
  assert.ok(prep.includes('"$VC"'), 'the stamp is not the build version');
  const stampAt = prep.indexOf('NOVA-BUILD vc=%s');
  const mvAt = prep.indexOf('mv "$WWW/index.html" "$WWW/app.html"');
  assert.ok(stampAt > mvAt, 'the stamp is written before the page is renamed');
});

test('a web bundle is stamped with the native build it came from', () => {
  assert.ok(web.includes("'<!--NOVA-BUILD vc=%d-->\\n' % base"), 'the bundle is not stamped with its base');
});

test('the bundle base is the versionCode of the last published APK, read from the APK', () => {
  // The shell drops a stored page when the bundle's stamp is below the installed versionCode
  // (ota/nova-shell.html: `Number(bm[1])<VC`), so base has to be the versionCode of the APK the
  // page was built for: a bundle stamped equal to the app is accepted.
  // Two ways of getting that number went wrong on 24 December. RUN + OFF + 1 counted runs and only
  // saw the newest build on main (1325), so it wrote 1326 while the phone was on 1327. Then the tag
  // name was read instead: `nova-1327` is a label, not proof of what the APK carries. The number
  // now comes off the published APK itself, and an unreadable APK stops the build instead of
  // guessing.
  assert.ok(web.includes('releases?per_page'), 'the workflow does not read the published releases');
  assert.ok(web.includes("endswith('.apk')"), 'the workflow does not pick the release APK');
  assert.ok(web.includes('aapt2'), 'the workflow does not read versionCode from the APK with aapt2');
  assert.ok(web.includes("'badging'"), 'the workflow does not dump the APK badging');
  assert.ok(web.includes("versionCode='(\\d+)'"), 'the workflow does not parse the versionCode out of the badging');
  assert.ok(!web.includes('RUN + OFF + 1'), 'the base is still derived from a run number');
  assert.ok(!/re\.search\(r'nova-/.test(web), 'the base is still taken from the release tag name');
  assert.ok(web.includes('مش هخمّن'), 'an unreadable versionCode does not stop the build');
});

test('a re-stamp publishes even when the page itself did not change', () => {
  // The stamp is part of what the shell judges, so a bundle whose base moved is a different bundle
  // even when every line of the page is the same: without this, moving base to 1327 produced
  // nothing and the phone stayed on a bundle it refuses. The reason has to be in the log.
  assert.ok(web.includes('NV_OLD_BASE'), 'the stop step does not know the base before the run');
  assert.ok(web.includes('re-stamp'), 'a moved base is not recognised as a reason to publish');
  assert.ok(web.includes('NV_BASE_SOURCE'), 'the log does not record why the bundle was re-stamped');
  assert.ok(/strip\(old\) == strip\(new\) and old_base == new_base/.test(web),
    'the stop step does not require both the page and the base to be unchanged');
});
