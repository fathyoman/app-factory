/* تستات تحديد نوع الصورة من البايتس — نفس طريقة perf-counter.test.mjs:
 * الكود بيتقص من index.html نفسه، وكل تست في عملية node لوحده.
 * التشغيل: node ai-agent/mime-sniff.test.mjs
 */
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const target = join(here, 'index.html');

const stub = `
import { readFileSync } from 'node:fs';
globalThis.window = globalThis;
const PAGE = readFileSync(${JSON.stringify(target)}, 'utf8');
const S = 'function nvMimeFromDataUrl(u){';
const E = 'function nvImageOk(w,h,b64){';
const start = PAGE.indexOf(S);
const end = PAGE.indexOf(E, start);
if (start < 0 || end < 0) { console.log('FAIL: the mime block is not in the page'); process.exit(1); }
(0, eval)(PAGE.slice(start, end));
const pass = m => { console.log('PASS: ' + m); process.exit(0); };
const fail = m => { console.log('FAIL: ' + m); process.exit(1); };
`;

const tests = {
  t1_png_beats_a_jpeg_label: `
    /* ده العيب الأصلي: البايتس PNG واللي ماشي معاها مكتوب jpeg. البايتس هي اللي تكسب. */
    const m = nvSniffMime('iVBORw0KGgoAAAANSUhEUg', 'image/jpeg');
    if (m !== 'image/png') return fail('png bytes labelled jpeg -> ' + m);
    pass('PNG bytes win over a jpeg label');`,

  t2_gif: `
    const m = nvSniffMime('R0lGODlhAQABAIAAAA', 'image/jpeg');
    if (m !== 'image/gif') return fail('gif bytes -> ' + m);
    pass('GIF bytes detected');`,

  t3_jpeg_and_webp: `
    if (nvSniffMime('/9j/4AAQSkZJRg', '') !== 'image/jpeg') return fail('jpeg bytes not detected');
    if (nvSniffMime('UklGRiQAAABXRUJQ', '') !== 'image/webp') return fail('webp bytes not detected');
    pass('JPEG and WebP detected from their own prefixes');`,

  t4_unknown_keeps_the_fallback: `
    if (nvSniffMime('AAAAAAAAAAAA', 'image/jpeg') !== 'image/jpeg') return fail('unknown bytes lost the fallback');
    if (nvSniffMime('', 'image/png') !== 'image/png') return fail('empty bytes lost the fallback');
    if (nvSniffMime(null, '') !== 'image/jpeg') return fail('no bytes and no fallback should be jpeg');
    pass('unknown or empty bytes keep the fallback');`,

  t5_describe_image_sniffs: `
    const i = PAGE.indexOf('async function describeImage(');
    const body = PAGE.slice(i, PAGE.indexOf('var model=', i));
    if (body.indexOf('nvSniffMime(b64') < 0) return fail('describeImage does not sniff the bytes');
    if (body.indexOf("String(mime||'image/jpeg')") >= 0 && body.indexOf('nvSniffMime(b64, String(mime') < 0)
      return fail('describeImage still trusts the label alone');
    pass('describeImage takes the type from the bytes first');`,

  t6_every_attach_path_carries_a_type: `
    /* الأربع مسارات اللي بتبني مرفق صورة: مشاركة، منتقي، لقطة من الجسر، كاميرا الصفحة. */
    const need = [
      ['share', "pendingAttach={name:_am.name,image:o.image,mime:nvSniffMime(o.image,_am.mime)};"],
      ['picker', "pendingAttach={name:_am2.name,image:data,mime:nvSniffMime(data,_am2.mime)};"],
      ['bridge shot', "var _shotMime=nvSniffMime(shot.b64,'');"],
      ['camera', "var _camMime=nvSniffMime(_b64,'image/jpeg');"],
    ];
    for (const [n, line] of need) {
      if (PAGE.indexOf(line) < 0) return fail(n + ' does not set the type from the bytes');
    }
    /* اللقطة من الجسر ما كانتش بتبعت mime خالص — ده كان أهم مسار للسكرين شوت. */
    if (PAGE.indexOf("pendingAttach={name:name,image:shot.b64};") >= 0) return fail('the bridge shot still sends no type');
    pass('all four attach paths set the type from the bytes');`,
};

let bad = 0;
for (const [name, body] of Object.entries(tests)) {
  const src = stub + `
(async () => {
${body}
})();
await new Promise(r => setTimeout(r, 4000)); fail('timeout');`;
  try {
    const out = execFileSync(process.execPath, ['--input-type=module', '-e', src], { stdio: 'pipe', timeout: 15000 });
    process.stdout.write('[' + name + '] ' + out.toString());
  } catch (e) {
    bad++;
    const o = e.stdout?.toString() || '';
    process.stdout.write('[' + name + '] ' + o);
    if (!o.length) { console.log('FAIL ' + name + ': ' + e.message); }
  }
}
console.log(bad ? ('FAILED ' + bad) : 'ALL PASS');
process.exit(bad ? 1 : 0);
