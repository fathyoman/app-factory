// Test: a pre-release is never offered as an update, and a full release that is published is
// offered as the update at once.
//
// nova-1356 was published as a prerelease from a commit whose CI was red, and GitHub's /releases
// list returns prereleases, so the page offered it to the phone as the newest build. The rule now:
// only a full release counts. The first scenario hands the updater a list whose newest Nova build is
// a prerelease with a full release below it, and requires the full one to win.
//
// The other half of the rule (27 December, Fathy's order): a release that goes out is the live one
// immediately. nova-1372 was published as a prerelease, the page skipped it, and the phone said
// «إنت على أحدث نسخة (1370)» while 1372 was published and downloadable. The second scenario hands
// the updater a full release newer than the installed build and requires it to be offered.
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

// The page as the APK serves it: no global VC. __nvVC comes from ?vc=<installed versionCode>.
// Each scenario gets its own page context, so one scenario cannot leak into the other.
async function scenario(installed, releases) {
  const store = { aiGhTok: 'test-token' };
  const note = { textContent: '' };
  const seen = [];
  const sandbox = {
    console, setTimeout, clearTimeout, Promise, JSON, Math, Date, String, Number, Object, Array, RegExp, Error,
    localStorage: { getItem: k => (k in store ? store[k] : null), setItem: (k, v) => { store[k] = String(v); }, removeItem: k => { delete store[k]; } },
    document: { getElementById: id => (id === 'upNote' ? note : null) },
    fetch: async (url) => {
      seen.push(String(url));
      if (String(url).indexOf('/releases?per_page=40') >= 0) { return { ok: true, status: 200, json: async () => releases }; }
      throw new Error('unexpected url ' + url);
    }
  };
  sandbox.window = sandbox;
  sandbox.globalThis = sandbox;
  sandbox.window.__nvVC = installed;
  sandbox.NV_VC_OFFSET = 1100;
  sandbox.DG = { add: () => { } };
  const ctx = vm.createContext(sandbox);
  vm.runInContext(['fmtVer', 'netWhy', 'nvUpMsg', 'nvUpFind', 'nvInstalledVc', 'nvUpCheck0'].map(extract).join('\n'), ctx, { filename: 'updater.js' });
  let threw = null;
  try {
    await sandbox.nvUpCheck0();
  } catch (e) {
    threw = e;
  }
  return { text: String(note.textContent || ''), seen, threw };
}

// The updater reads published releases: the tag carries the versionCode (nova-<versionCode>),
// and a release whose tag is not in that shape is not a Nova build and must be ignored.
function rel(vc, { prerelease, at, size }) {
  const kind = prerelease ? 'prerelease' : 'full';
  return {
    tag_name: 'nova-' + vc, draft: false, prerelease: !!prerelease,
    html_url: 'https://example.invalid/r/' + kind,
    published_at: at,
    assets: [
      { name: 'signed.apk', size, browser_download_url: 'https://example.invalid/dl/' + kind + '.apk' },
      { name: 'apk.sha256', size: 80, browser_download_url: 'https://example.invalid/dl/' + kind + '.sha' }
    ]
  };
}

// Scenario 1: the newest build is a prerelease, a full release sits below it.
const A = await scenario(1354, [
  rel(1356, { prerelease: true, at: '2026-12-26T08:20:12Z', size: 63808151 }),
  rel(1354, { prerelease: false, at: '2026-12-26T02:00:00Z', size: 63795863 })
]);

// Scenario 2: a full release is published and is newer than what is installed. This is nova-1372's
// shape: published, full, and the phone is one build behind.
const B = await scenario(1370, [
  rel(1372, { prerelease: false, at: '2026-12-27T10:50:04Z', size: 79103010 }),
  rel(1370, { prerelease: false, at: '2026-12-26T21:38:33Z', size: 79103010 })
]);

let bad = 0;
function check(name, cond, detail) {
  if (cond) { console.log('PASS ' + name + ': ' + detail); }
  else { bad++; console.log('FAIL ' + name + ': ' + detail); }
}

check('the check does not throw out of the page',
  A.threw === null,
  A.threw ? ('threw: ' + A.threw.message) : 'no exception');

check('no ReferenceError about the installed version',
  A.text.indexOf('is not defined') < 0,
  'note = ' + JSON.stringify(A.text));

check('it reaches GitHub for the published release list',
  A.seen.some(u => u.indexOf('/releases?per_page=40') >= 0),
  A.seen.length + ' request(s): ' + JSON.stringify(A.seen.slice(0, 2)));

check('it does not offer the prerelease as the update',
  A.text.indexOf('1356') < 0 && A.text.indexOf('13.56') < 0,
  'note = ' + JSON.stringify(A.text));

check('it stays on the full release that is already installed',
  A.text.indexOf('13.54') >= 0 || A.text.indexOf('أحدث') >= 0,
  'note = ' + JSON.stringify(A.text));

check('a full release published now is offered as the update at once',
  B.threw === null && B.text.indexOf('1372') >= 0,
  (B.threw ? ('threw: ' + B.threw.message + ' ') : '') + 'note = ' + JSON.stringify(B.text));

check('the offered build is the published one, not the installed one',
  B.text.indexOf('فيه نسخة أحدث (1372)') >= 0 && B.text.indexOf('وإنت على 1370') >= 0,
  'note = ' + JSON.stringify(B.text));

console.log(bad ? ('FAILURES: ' + bad) : 'ALL PASS');
process.exit(bad ? 1 : 0);
