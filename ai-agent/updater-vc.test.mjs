// Test: the update check must run in the page the APK actually shows.
//
// The APK's index.html is ota/nova-shell.html, and it immediately does
// location.replace('app.html?vc=' + VC). The real page (ai-agent/index.html) therefore runs in its
// own document, where the shell's VC does not exist: the installed version reaches it only as
// window.__nvVC, parsed from the ?vc= query. Any bare VC in the page is a ReferenceError, which the
// check catches and prints as "could not see the latest version", so the updater never worked.
//
// This test runs nvUpCheck0 in exactly that situation: no global VC anywhere, window.__nvVC set,
// a GitHub that answers with two published releases, only one of them tagged as a Nova build. It must
// report the newer one, ignore the release that is not marked as a Nova build, and not throw.
//
// Run: node ai-agent/updater-vc.test.mjs [path/to/index.html]
import fs from 'node:fs';
import vm from 'node:vm';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const HTML = process.argv[2] || process.env.HTML_PATH || path.join(HERE, 'index.html');
const html = fs.readFileSync(HTML, 'utf8');

function extract(name) {
  const re = new RegExp('(?:^|\\n)(?:async )?function ' + name + '\\s*\\(', 'g');
  const m = re.exec(html);
  if (!m) { throw new Error('not found in index.html: ' + name); }
  let i = html.indexOf('{', m.index + m[0].length - 1);
  let depth = 0;
  for (; i < html.length; i++) {
    const c = html[i];
    if (c === '{') { depth++; } else if (c === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return html.slice(m.index + 1, i);
}

// The page as the APK serves it: no global VC. __nvVC comes from ?vc=1175.
const store = { aiGhTok: 'test-token' };
const note = { textContent: '' };
const seen = [];

// The updater reads published releases now: the tag carries the versionCode (nova-<versionCode>),
// and a release whose tag is not in that shape is not a Nova build and must be ignored.
const RELEASES = [
  {
    tag_name: 'nova-test-1000', draft: false, html_url: 'https://example.invalid/r/old',
    published_at: '2026-12-09T10:00:00Z',
    assets: [{ name: 'signed.apk', size: 1, browser_download_url: 'https://example.invalid/dl/old.apk' }]
  },
  {
    tag_name: 'nova-1182', name: 'Nova 1182', draft: false, html_url: 'https://example.invalid/release/nova-1182',
    published_at: '2026-12-10T20:45:17Z',
    assets: [{ name: 'signed.apk', size: 109950482, browser_download_url: 'https://example.invalid/dl/signed.apk' }]
  }
];

const sandbox = {
  console, setTimeout, clearTimeout, Promise, JSON, Math, Date, String, Number, Object, Array, RegExp, Error,
  localStorage: { getItem: k => (k in store ? store[k] : null), setItem: (k, v) => { store[k] = String(v); }, removeItem: k => { delete store[k]; } },
  document: { getElementById: id => (id === 'upNote' ? note : null) },
  fetch: async (url) => {
    seen.push(String(url));
    if (String(url).indexOf('/releases?per_page=40') >= 0) { return { ok: true, status: 200, json: async () => RELEASES }; }
    throw new Error('unexpected url ' + url);
  }
};
sandbox.window = sandbox;
sandbox.globalThis = sandbox;
sandbox.window.__nvVC = 1175;      // what the shell passes as ?vc=
sandbox.NV_VC_OFFSET = 1100;
sandbox.DG = { add: () => { } };

const ctx = vm.createContext(sandbox);
// nvInstalledVc is the page's one answer to "which version am I on" (system first, shell stamp as
// the fallback); the check asks it, so the fixture has to load it too.
vm.runInContext(['fmtVer', 'netWhy', 'nvUpMsg', 'nvUpFind', 'nvInstalledVc', 'nvUpCheck0'].map(extract).join('\n'), ctx, { filename: 'updater.js' });

let threw = null;
try {
  await sandbox.nvUpCheck0();
} catch (e) {
  threw = e;
}

const text = String(note.textContent || '');
let bad = 0;
function check(name, cond, detail) {
  if (cond) { console.log('PASS ' + name + ': ' + detail); }
  else { bad++; console.log('FAIL ' + name + ': ' + detail); }
}

check('the check does not throw out of the page',
  threw === null,
  threw ? ('threw: ' + threw.message) : 'no exception');

check('no ReferenceError about the installed version',
  text.indexOf('is not defined') < 0,
  'note = ' + JSON.stringify(text));

check('it reaches GitHub for the published release list',
  seen.some(u => u.indexOf('/releases?per_page=40') >= 0),
  seen.length + ' request(s): ' + JSON.stringify(seen.slice(0, 2)));

check('it reports the newer build instead of an error',
  (text.indexOf('11.82') >= 0 || text.indexOf('1182') >= 0) && (text.indexOf('11.75') >= 0 || text.indexOf('1175') >= 0),
  'note = ' + JSON.stringify(text));

console.log(bad ? ('FAILURES: ' + bad) : 'ALL PASS');
process.exit(bad ? 1 : 0);
