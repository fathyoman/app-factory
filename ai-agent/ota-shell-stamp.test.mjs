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
  /* الشرط الصح: تترفض بس لو أقدم من التطبيق. الحزمة بتختم بـbase = versionCode الـAPK،
     فالشرط القديم (<=) كان بيرفض كل حزمة بنفس النسخة — وده اللي خلّى كل تحديث ما يتفعّلش. */
  assert.ok(shell.includes('Number(bm[1])<VC'), 'a stored page older than the app is not refused');
  assert.ok(!shell.includes('Number(bm[1])<=VC'), 'the old <= rule is back and would refuse every bundle stamped with the app version');
  assert.ok(shell.includes('!bm||'), 'a page with no stamp is trusted');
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

test('the bundle base is one above the published build, so the shipped app does not drop it', () => {
  // The shell drops a stored page when `Number(bm[1]) <= VC`, i.e. when the bundle's base is not
  // strictly greater than the app's versionCode. Deriving base as RUN+OFF gives exactly the
  // versionCode that was just published, so every bundle made right after a release would refuse
  // itself on the very app it was built for.
  assert.ok(web.includes('RUN + OFF + 1'), 'the bundle base equals the published versionCode, so the shell drops it as oldpage');
});
