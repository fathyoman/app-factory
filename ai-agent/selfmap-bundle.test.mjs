/* Test: v164 — صفحة الحزمة تقرا خريطتها هي، مش خريطة الـAPK.
 * بوابة v163: على 1368 + حزمة، نوفا كانت بتقول أرقام خريطة 1368 لأن selfmap.json بيتقرا من
 * android_asset/www. الحل: الخريطة تتحط جوه الحزمة، والصفحة تجربها الأول وترجع للـAPK لو مش موجودة.
 * Run: node --test ai-agent/selfmap-bundle.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, mkdtempSync, writeFileSync, mkdirSync, cpSync } from 'node:fs';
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

/* عيب v164 (بوابة): الخريطة اندست جوه سترينج في nova-forge.js (أول `</body>` كان جوه كود JS)،
   فالوسم مااتعملش والـJSON قفل السترينج ⇒ بلوك ٩٤ كيلو مش بيتحلل والصفحة بترمي خطأ عند الفتح.
   التست ده بيبني حزمة حقيقية من الصفحة الفعلية وبيتأكد من الحاجتين اللي البوابة قاستهم. */
test('الحزمة الحقيقية: كل بلوك سكريبت بيتحلل، والخريطة عنصر حقيقي بره أي بلوك', () => {
  const dir = mkdtempSync(join(tmpdir(), 'nvreal-'));
  const src = join(dir, 'ai-agent');
  mkdirSync(src, { recursive: true });
  /* الصفحة الحقيقية + ملفاتها الجانبية زي ما البناء بيشوفها. */
  cpSync(HERE, src, { recursive: true });
  const out = join(dir, 'nova-web.html');
  execFileSync(process.execPath, [join(HERE, '..', 'scripts', 'inline-js.mjs'), join(src, 'index.html'), out], { stdio: 'pipe' });
  const built = readFileSync(out, 'utf8');

  /* ١) كل بلوك JS لازم يتفرسم. */
  const blocks = [...built.matchAll(/<script([^>]*)>([\s\S]*?)<\/script>/g)];
  const broken = [];
  for (const b of blocks) {
    if (/type="application\/json"/.test(b[1])) continue;
    if (!b[2] || b[2].trim().length < 20) continue;
    try { new vm.Script(b[2]); } catch (e) { broken.push(b[2].length + ' بايت: ' + e.message); }
  }
  assert.deepEqual(broken, [], 'بلوكات مش بتتحلل: ' + broken.join(' · '));

  /* ٢) الخريطة عنصر حقيقي: آخر ذكر للـid بعد آخر `</script>` قبل الوسم. */
  const tagAt = built.lastIndexOf('<script id="nvSelfMapData"');
  assert.ok(tagAt > 0, 'وسم الخريطة مش موجود');
  const beforeTag = built.slice(0, tagAt);
  assert.ok(tagAt > beforeTag.toLowerCase().lastIndexOf('</script>'), 'الخريطة جوه بلوك سكريبت');
  /* ٢٧ ديسمبر (P0): البلوك بقى جافاسكريبت (`var NV_SELFMAP = {...};`) بدل JSON خام، لأن الفاحص
     اللي على تليفون فتحي بينفّذ new Function على كل بلوك. التست بيقبل الشكلين ويفضل يتأكد إن
     البيانات نفسها بتتحلل. */
  /* ٢٧ ديسمبر (P0): بلوك الخريطة لازم يبقى جافاسكريبت — الفاحص اللي على تليفون فتحي بينفّذ
     `new Function` على كل بلوك، فـJSON خام بيترفض والحزمة كلها معاه. الحاجز ده بيمنع الرجوع
     للشكل القديم. (اتأكدت إنه بيحمر لما رجّعت type="application/json" في المولّد.) */
  assert.ok(!/type\s*=\s*["']application\/json["']/.test(built.slice(tagAt, built.indexOf('>', tagAt) + 1)),
    'بلوك الخريطة رجع JSON — الفاحص القديم هيرفض الحزمة');
  const blockBody = built.slice(built.indexOf('>', tagAt) + 1, built.indexOf('</script>', tagAt));
  const jsonText = blockBody.replace(/^\s*var\s+NV_SELFMAP\s*=\s*/, '').replace(/;\s*$/, '');
  const map = JSON.parse(jsonText);
  assert.ok(map.screens.length > 0, 'خريطة الحزمة فاضية');
});
