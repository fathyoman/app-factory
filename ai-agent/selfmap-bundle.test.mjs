/* Test: v164 — صفحة الحزمة تقرا خريطتها هي، مش خريطة الـAPK.
 * بوابة v163: على 1368 + حزمة، نوفا كانت بتقول أرقام خريطة 1368 لأن selfmap.json بيتقرا من
 * android_asset/www. الحل: الخريطة تتحط جوه الحزمة، والصفحة تجربها الأول وترجع للـAPK لو مش موجودة.
 * Run: node --test ai-agent/selfmap-bundle.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, mkdtempSync, writeFileSync, mkdirSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');
const HERE = new URL('.', import.meta.url).pathname;

function grab(name) {
  const start = page.indexOf('function ' + name + '(');
  assert.ok(start > 0, name + ' مش موجودة');
  let depth = 0;
  for (let i = page.indexOf('{', start); i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(start, i + 1); }
  }
  throw new Error(name + ' مش مقفولة');
}

test('الصفحة بتجرّب خريطة الحزمة الأول', () => {
  const body = grab('selfMapLoad');
  const bundleAt = body.indexOf('nvSelfMapData');
  const apkAt = body.indexOf('selfmap.json');
  assert.ok(bundleAt > 0, 'مفيش قراءة لخريطة الحزمة');
  assert.ok(apkAt > bundleAt, 'خريطة الـAPK بتتقرا قبل خريطة الحزمة');
});

test('لو الحزمة فيها خريطة: بتتقرا هي، ومصدرها بيتسجل', () => {
  const MAP = { identity: { name: 'نوفا' }, counts: { screens: 19 } };
  const el = { textContent: JSON.stringify(MAP) };
  const sb = {
    console, JSON, String, Object,
    document: { getElementById: (id) => (id === 'nvSelfMapData' ? el : null) },
    XMLHttpRequest: function () { throw new Error('مفروض مايتنداش'); },
    fetch: () => { throw new Error('مفروض مايتنداش'); },
  };
  sb.window = sb;
  sb.globalThis = sb;
  vm.createContext(sb);
  vm.runInContext('var SELFMAP=null;\n' + grab('selfMapLoad') + '\nselfMapLoad();\nglobalThis.__x={map:SELFMAP,src:window.__nvSelfMapSrc};', sb);
  assert.equal(sb.__x.src, 'bundle', 'المصدر مش خريطة الحزمة');
  assert.equal(sb.__x.map.counts.screens, 19, 'مقراش خريطة الحزمة');
});

test('بناء الحزمة بيحط selfmap.json جوه الصفحة', () => {
  const dir = mkdtempSync(join(tmpdir(), 'nvmap-'));
  const src = join(dir, 'ai-agent');
  mkdirSync(src, { recursive: true });
  writeFileSync(join(src, 'index.html'), '<html><body><p>x</p></body></html>');
  writeFileSync(join(src, 'selfmap.json'), JSON.stringify({ identity: { name: 'نوفا' }, counts: { screens: 19 } }));
  const out = join(dir, 'out.html');
  execFileSync(process.execPath, [join(HERE, '..', 'scripts', 'inline-js.mjs'), join(src, 'index.html'), out], { stdio: 'pipe' });
  const built = readFileSync(out, 'utf8');
  assert.match(built, /id="nvSelfMapData"/, 'الخريطة مش جوه الحزمة');
  assert.match(built, /"screens":19/, 'أرقام الخريطة مش جوه الحزمة');
});
