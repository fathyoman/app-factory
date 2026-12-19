// Which page am I looking at: the app's own, or a small update that replaced it?
//
// Run: node --test ai-agent/nova-version-row.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

test('settings says both numbers, not one', () => {
  assert.ok(page.includes('نسخة التطبيق '), 'the app version is not shown');
  assert.ok(page.includes('الواجهة اللي شغالة '), 'the running page is not shown');
  assert.ok(page.includes("document.getElementById('nvVerRow')"), 'the row is not in settings');
  assert.ok(page.includes('body.insertBefore(card,body.firstChild)'), 'the row is buried below the fold');
});

test('the app version comes from the running app, never a guess', () => {
  assert.ok(page.includes('Android.appVersion'), 'the app version is not read from the app');
  assert.ok(page.includes("'مش معروفة'"), 'an unknown version is not stated plainly');
  assert.ok(page.includes('nvOtaVer'), 'a small page update is not reported');
});

test('a small update can be dropped so the app page comes back', () => {
  for (const k of ['nvOtaArt', 'nvOtaBase', 'nvOtaMin', 'nvOtaVer', 'nvOtaTry', 'nvOtaWhy']) {
    assert.ok(page.includes(`'${k}'`), `${k} is not cleared`);
  }
  assert.ok(page.includes("objectStore('b').delete('html')"), 'the stored page is left in place');
  assert.ok(page.includes("location.pathname.replace(/app\\.html$/,'index.html')"), 'the reset does not reload the shell');
  assert.ok(page.includes("b.style.display=otaOn()?'inline-block':'none'"), 'the reset is offered when there is nothing to reset');
});

test('the settings wrapper is applied once', () => {
  assert.ok(page.includes('window.openSettings.__nvVer=1'), 'the wrapper can be applied twice');
  assert.ok(page.includes('if(window.__nvVerRow){return;}'), 'the module can be installed twice');
});

test('the row says when a newer version has already been seen', () => {
  assert.ok(page.includes("localStorage.getItem('nvNotifiedVc')"), 'the quiet check result is not used');
  assert.ok(page.includes("if(newer&&vc&&newer>vc){t+=' · فيه أحدث ('+newer+')';}"), 'a newer version is not mentioned');
});
