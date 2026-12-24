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

test('the bundle base is the versionCode of the last published release', () => {
  // The shell drops a stored page when the bundle's stamp is below the installed versionCode
  // (ota/nova-shell.html: `Number(bm[1])<VC`), so base has to be the versionCode of the APK the
  // page was built for: a bundle stamped equal to the app is accepted.
  // Deriving it from a run count (RUN + OFF + 1) is what went wrong on 24 December: the 1327 build
  // ran on branch batch-one, the formula only saw the newest build on main (1325), it wrote base
  // 1326, and the bundle was refused on the phone. The source is the release, not a run number.
  assert.ok(web.includes('releases?per_page'), 'the workflow does not read the published releases');
  assert.ok(web.includes("nova-(\\d+)"), 'the workflow does not read the version out of the release tag');
  assert.ok(!web.includes('RUN + OFF + 1'), 'the base is still derived from a run number instead of the release');
  assert.ok(web.includes('ومش هخمّن'), 'a release with no readable version does not stop the build');
});
