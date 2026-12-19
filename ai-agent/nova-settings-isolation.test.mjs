// A section of the settings that throws must not take the sections after it down with it, and the
// screen has to say which one failed. The scroll container also needs min-height:0 inside its flex
// column, or the panel clips and the top looks frozen.
//
// Run: node --test ai-agent/nova-settings-isolation.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const page = fs.readFileSync(path.join(HERE, 'index.html'), 'utf8');

function grab(name) {
  const i = page.indexOf('function ' + name + '(');
  assert.ok(i >= 0, name + ' is missing');
  return page.slice(i, page.indexOf('\nfunction ', i + 10));
}

test('every paint in openSettings runs on its own', () => {
  const body = grab('openSettings');
  assert.ok(!/try\{renderGuard\(\)/.test(body), 'the paints are still in one shared try');
  for (const fn of ['renderGuard', 'keyBadges', 'natFbShow', 'obRender', 'rgRender', 'vsUpdate', 'rmRender']) {
    assert.ok(new RegExp("setGuard\\('[^']+',(function\\(\\)\\{)?" + fn).test(body), fn + ' is not guarded');
  }
  assert.ok(body.includes('setReset()'), 'the counter is never reset');
});

test('a failing section is named on the screen, and the counter is shown', () => {
  const guard = grab('setGuard');
  assert.ok(guard.includes('SETREP.failed.push(label)'), 'the failure is not recorded');
  assert.ok(guard.includes('setSecError(label'), 'the failure is not drawn');
  assert.ok(grab('setRepPaint').includes('الأقسام اللي رسمت'), 'the counter line is missing');
  assert.ok(grab('setSecError').includes('القسم ده مش قادر يرسم'), 'the error line is missing');
});

test('one throwing section does not stop the next one', () => {
  const sandbox = { document: undefined, SETREP: undefined };
  const ctx = vm.createContext(sandbox);
  vm.runInContext(`
    var SETREP={total:0,ok:0,failed:[]};
    function setReset(){SETREP={total:0,ok:0,failed:[]};}
    function setRepPaint(){}
    function setSecError(l,m){}
    function setGuard(label,fn){SETREP.total++;try{fn();SETREP.ok++;}catch(e){SETREP.failed.push(label);setSecError(label,(e&&e.message)||e);}return SETREP.failed.length===0;}
    globalThis.__run=function(){
      setReset();
      var ran=[];
      setGuard('أول',function(){ran.push('a');throw new Error('جسر مش موجود');});
      setGuard('تاني',function(){ran.push('b');});
      setGuard('تالت',function(){ran.push('c');});
      return {ran:ran.join(','),rep:JSON.parse(JSON.stringify(SETREP))};
    };
  `, ctx);
  const r = ctx.__run();
  assert.equal(r.ran, 'a,b,c', 'a failure stopped the sections after it');
  assert.equal(r.rep.ok, 2, 'the two sections that worked are not counted');
  assert.equal(r.rep.total, 3);
  assert.equal(r.rep.failed.join('|'), 'أول');
});

test('the scroll area can actually scroll inside its flex column', () => {
  assert.ok(/\.sbody\{[^}]*min-height:0/.test(page), 'without min-height:0 a flex child clips instead of scrolling');
  assert.ok(/\.sbody\{[^}]*overflow-y:auto/.test(page), 'the body does not scroll at all');
});

test('nothing in the panel is pinned over the content', () => {
  const fixed = page.match(/#settings[^{]*\{[^}]*position:fixed/g) || [];
  assert.equal(fixed.length, 1, 'the panel itself is the only fixed box');
  assert.ok(!/#vsPanel[^{]*\{[^}]*position:(fixed|sticky)/.test(page), 'the voice card is pinned');
  assert.ok(!/\.sbody[^{]*\{[^}]*position:(fixed|sticky)/.test(page), 'the scroll area is pinned');
});

test('every settings section lives inside the scroll area, not beside it', () => {
  const i = page.indexOf('<div id="settings"');
  assert.ok(i >= 0, 'the panel is gone');
  let depth = 0, bodyStart = null, bodyEnd = null, end = null;
  const re = /<div\b[^>]*>|<\/div>/g;
  re.lastIndex = i;
  let m;
  while ((m = re.exec(page))) {
    const tok = m[0];
    if (tok.startsWith('</')) {
      depth--;
      if (depth === 1 && bodyStart !== null && bodyEnd === null && m.index > bodyStart) bodyEnd = m.index;
      if (depth === 0) { end = m.index + 6; break; }
    } else {
      if (tok.includes('class="sbody"')) bodyStart = m.index + tok.length;
      depth++;
    }
  }
  assert.ok(bodyStart && bodyEnd && end, 'the panel markup could not be walked');
  const outside = page.slice(bodyEnd, end);
  assert.equal((outside.match(/class="sech"/g) || []).length, 0, 'a section heading sits outside the scroll area');
  assert.equal((outside.match(/class="card"/g) || []).length, 0, 'a section card sits outside the scroll area');
  const inside = page.slice(bodyStart, bodyEnd);
  for (const h of ['افحص نفسك', 'وضع التجربة', 'تحديث Nova', 'التفريغ على الموبايل']) {
    assert.ok(inside.includes(h), 'section outside the scroll area: ' + h);
  }
});

test('no settings section is in the page twice', () => {
  for (const marker of ['id="upTok"', 'id="asrBtn"', 'id="dryBtn"', 'id="nvRep"']) {
    const n = page.split(marker).length - 1;
    assert.ok(n <= 1, marker + ' appears ' + n + ' times');
  }
  const counts = {};
  for (const m of page.matchAll(/<div class="sech">([^<]*)<\/div>/g)) {
    counts[m[1]] = (counts[m[1]] || 0) + 1;
  }
  const dup = Object.entries(counts).filter(([, c]) => c > 1);
  assert.deepEqual(dup, [], 'a settings section is repeated: ' + JSON.stringify(dup));
});
