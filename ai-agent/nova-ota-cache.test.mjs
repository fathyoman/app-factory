/* A new small update has to show up the moment it is published.
 *
 * raw.githubusercontent serves a cached copy for a few minutes, so a plain GET of ota.json can answer
 * with an older pointer while the repository already has the new one. That reads as "التحديث مش ظاهر".
 * The request therefore has to bust that cache, and this test runs the page's own function to see the
 * URL it actually builds.
 *
 *   node ai-agent/nova-ota-cache.test.mjs [page.html]
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const pagePath = process.argv[2] || join(here, 'index.html');
const page = readFileSync(pagePath, 'utf8');
console.log('الصفحة اللي بتتفحص: ' + pagePath);

let failures = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failures++; console.log('FAIL: ' + m); };
const check = (c, m) => (c ? ok(m) : bad(m));

function fn(name) {
  /* the request functions are async: keep the keyword, or the slice will not parse */
  let at = page.indexOf('async function ' + name + '(');
  if (at < 0) { at = page.indexOf('function ' + name + '('); }
  if (at < 0) { return null; }
  let depth = 0;
  const i = page.indexOf('{', at);
  for (let k = i; k < page.length; k++) {
    if (page[k] === '{') { depth++; }
    else if (page[k] === '}') { depth--; if (depth === 0) { return page.slice(at, k + 1); } }
  }
  return null;
}

const raw = (page.match(/var NV_OTA_RAW='([^']+)'/) || [])[1];
check(!!raw && /ota\/ota\.json$/.test(raw), 'المصدر هو ota/ota.json على raw: ' + raw);

const remote = fn('nvOtaRemote');
check(remote !== null, 'nvOtaRemote موجودة');

const asked = [];
const box = {
  Date, JSON, String, Number, console,
  fetch: async (url, opts) => {
    asked.push({ url: String(url), opts: opts || {} });
    const body = { base: 1311, minNative: 1012, seq: 4, bundle: { ver: 8, path: 'ota/bundles/Nova-web-v8-b1311.zip', size: 389497, sha256: 'x' } };
    return { ok: true, status: 200, text: async () => JSON.stringify(body), json: async () => body };
  },
};
box.window = box;
vm.createContext(box);
vm.runInContext("var NV_OTA_RAW='" + raw + "';" + remote, box);
await vm.runInContext('nvOtaRemote()', box);

const first = asked[0] || { url: '', opts: {} };
check(/\?t=\d+/.test(first.url), 'الطلب فيه كسر كاش (?t=…): ' + first.url);
check(first.opts.cache === 'no-store', "والطلب بيقول cache:'no-store'");

const bundleUrl = fn('nvOtaRawUrl');
check(bundleUrl !== null && /raw\.githubusercontent/.test(bundleUrl), 'مسار الحزمة من نفس المصدر');

if (failures) { console.log('FAILURES: ' + failures); process.exit(1); }
console.log('ALL OK');
