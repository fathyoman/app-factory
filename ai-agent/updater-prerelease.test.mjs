// Test: a pre-release is never offered as an update.
//
// nova-1356 was published as a prerelease from a commit whose CI was red, and GitHub's /releases
// list returns prereleases, so the page offered it to the phone as the newest build. The rule now:
// only a full release counts. This test hands the updater a list whose newest Nova build is a
// prerelease with a full release below it, and requires the full one to win.
//
// Run: node ai-agent/updater-prerelease.test.mjs [path/to/index.html]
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

// The page as the APK serves it: no global VC. __nvVC comes from ?vc=1354.
const store = { aiGhTok: 'test-token' };
const note = { textContent: '' };
const seen = [];

// The updater reads published releases now: the tag carries the versionCode (nova-<versionCode>),
// and a release whose tag is not in that shape is not a Nova build and must be ignored.
const RELEASES = [
  {
    tag_name: 'nova-1356', draft: false, prerelease: true, html_url: 'https://example.invalid/r/prerelease',
    published_at: '2026-12-26T08:20:12Z',
    assets: [{ name: 'signed.apk', size: 63808151, browser_download_url: 'https://example.invalid/dl/prerelease.apk' },
             { name: 'apk.sha256', size: 80, browser_download_url: 'https://example.invalid/dl/prerelease.sha' }]
  },
  {
    tag_name: 'nova-1354', draft: false, prerelease: false, html_url: 'https://example.invalid/r/full',
    published_at: '2026-12-26T02:00:00Z',
    assets: [{ name: 'signed.apk', size: 63795863, browser_download_url: 'https://example.invalid/dl/full.apk' },
             { name: 'apk.sha256', size: 80, browser_download_url: 'https://example.invalid/dl/full.sha' }]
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
sandbox.window.__nvVC = 1354;      // what the shell passes as ?vc=
sandbox.NV_VC_OFFSET = 1100;
sandbox.DG = { add: () => { } };

const ctx = vm.createContext(sandbox);
vm.runInContext(['fmtVer', 'netWhy', 'nvUpMsg', 'nvUpFind', 'nvUpCheck0'].map(extract).join('\n'), ctx, { filename: 'updater.js' });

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

check('it does not offer the prerelease as the update',
  text.indexOf('1356') < 0 && text.indexOf('13.56') < 0,
  'note = ' + JSON.stringify(text));

check('it stays on the full release that is already installed',
  text.indexOf('13.54') >= 0 || text.indexOf('أحدث') >= 0,
  'note = ' + JSON.stringify(text));

console.log(bad ? ('FAILURES: ' + bad) : 'ALL PASS');
process.exit(bad ? 1 : 0);
