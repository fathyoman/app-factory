// «الشريط الحي»: شريط في الستاتس بار بيتحرك مع المهمة وبيختفي لما تخلص.
//
// اللي بيتأكد منه هنا: إن الشريط بيتشال في كل طريق خروج، وإن الموبايل اللي مش هيوريه بياخد شريط
// جوه الصفحة بدل ما المهمة تبان من غير علامة. اللي ما بيتأكدش منه: إن الإشعار بيظهر فعلًا على
// تليفون — ده محتاج التليفون نفسه.
//
// التشغيل: node --test ai-agent/live-band.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function fnSource(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, name + ' is gone from the page');
  let depth = 0;
  const start = page.indexOf('{', at);
  for (let i = start; i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(at, i + 1); }
  }
  assert.fail(name + ' has no closing brace');
}

/** Enough of a document for the band's own strip: create, append, remove, and find by id. */
function fakeDom() {
  const nodes = new Map();
  const mk = (tag) => ({
    tagName: tag, id: '', textContent: '', style: { cssText: '' }, children: [], parentNode: null,
    setAttribute() {}, appendChild(c) { this.children.push(c); c.parentNode = this; if (c.id) nodes.set(c.id, c); },
    removeChild(c) { this.children = this.children.filter((x) => x !== c); nodes.delete(c.id); },
  });
  const body = mk('body');
  return {
    nodes,
    document: {
      body,
      getElementById: (id) => nodes.get(id) || null,
      createElement: mk,
    },
  };
}

function loadBand(dom, bridge) {
  const decl = page.match(/var BAND=\{[^}]*\};/);
  assert.ok(decl, 'the band state is gone from the page');
  const source = decl[0] + '\n' +
    ['bandShape', 'bandStart', 'bandStep', 'bandEnd', 'bandPaint'].map(fnSource).join('\n');
  // في الـWebView الاسم NovaBand بيبقى global من الجسر؛ هنا بنمرّره كوسيط بنفس الاسم.
  const factory = new Function(
    'document', 'window', 'NovaBand',
    source + '\nreturn {BAND, bandShape, bandStart, bandStep, bandEnd};'
  );
  return factory(dom.document, { NovaBand: bridge }, bridge);
}

const NOTIFYING = { state: () => 'notification', start: () => true, step: () => true, end() { this.ended = true; } };

test('a phone that shows notifications gets the status bar, not the page strip', () => {
  const dom = fakeDom();
  const band = loadBand(dom, NOTIFYING);
  band.bandStart('بفكر…');
  assert.equal(band.BAND.shape, 'notification');
  assert.equal(dom.document.getElementById('nova-band'), null);
  band.bandEnd();
  assert.equal(NOTIFYING.ended, true);
});

test('a phone that will not show them gets the band inside the page', () => {
  const dom = fakeDom();
  const band = loadBand(dom, { state: () => 'inapp' });
  band.bandStart('بقرا الإيصال');
  const el = dom.document.getElementById('nova-band');
  assert.ok(el, 'the page drew no band');
  assert.match(dom.document.getElementById('nova-band-txt').textContent, /بقرا الإيصال/);
  band.bandEnd();
  assert.equal(dom.document.getElementById('nova-band'), null, 'the band stayed after the task ended');
});

test('with no bridge at all the page still shows the band', () => {
  const dom = fakeDom();
  const band = loadBand(dom, undefined);
  band.bandStart('بفكر…');
  assert.equal(band.BAND.shape, 'inapp');
  assert.ok(dom.document.getElementById('nova-band'));
});

test('a start that the phone refuses falls back to the page strip', () => {
  const dom = fakeDom();
  const band = loadBand(dom, { state: () => 'notification', start: () => false });
  band.bandStart('بفكر…');
  assert.equal(band.BAND.shape, 'inapp');
  assert.ok(dom.document.getElementById('nova-band'));
});

test('ending twice leaves nothing behind', () => {
  const dom = fakeDom();
  const band = loadBand(dom, { state: () => 'inapp' });
  band.bandStart('بفكر…');
  band.bandEnd();
  band.bandEnd();
  assert.equal(dom.document.getElementById('nova-band'), null);
});

test('every way out of a job closes the band', () => {
  const job = fnSource('offlineJob');
  assert.match(job, /bandStart\(/, 'the job never starts the band');
  /* الشكل اتغيّر في v141: finish بيفضّي رقم المهمة الأول (عيب nvAbort_). الشرط اللي بيهم:
     bandEnd قبل res، ومفيش res تاني في offlineJob. */
  assert.match(job, /function finish\(v\)\{[\s\S]*?bandEnd\(\);res\(v\);\}/,
    'the job resolves without closing the band');
  assert.match(job, /if\(NV_JOB_ID===id\)\{NV_JOB_ID=0;\}/,
    'the running job id stays set after the job ends');
  const resolves = job.match(/res\(/g) || [];
  assert.equal(resolves.length, 1, 'a resolve that skips bandEnd is still in offlineJob');
});
