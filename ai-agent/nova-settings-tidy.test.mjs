// The settings screen had 19 sections with engine and bridge words sitting between the everyday
// ones. Fathy asked on 23 December (Salma's item 3) for the basic settings to stay short and every
// diagnostic and technical term to live in one separate section.
//
// The rule is one list: a section whose heading starts with a technical title is moved into one
// collapsed box, everything else stays where it is. This runs the real function against a small DOM.
//
// Run: node --test ai-agent/nova-settings-tidy.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function src(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at >= 0, name + ' is in the page');
  let depth = 0, i = page.indexOf('{', at);
  for (; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { break; } }
  }
  return page.slice(at, i + 1);
}

function el(className, text = '') {
  const node = {
    className, textContent: text, hidden: false, style: { cssText: '' }, children: [], parentNode: null,
    appendChild(c) { if (c.parentNode) { const a = c.parentNode.children; const k = a.indexOf(c); if (k >= 0) { a.splice(k, 1); } } c.parentNode = node; node.children.push(c); return c; },
    querySelector(sel) {
      const want = sel.replace('.', '');
      const walk = (n) => {
        for (const c of n.children) { if (String(c.className).split(' ').includes(want)) { return c; } const r = walk(c); if (r) { return r; } }
        return null;
      };
      return walk(node);
    },
  };
  return node;
}

function buildSettings(headings) {
  const body = el('sbody');
  headings.forEach((h, i) => {
    body.appendChild(el('sech', h));
    body.appendChild(el('card', 'card ' + i));
  });
  return body;
}

function harness() {
  const ctx = { console, JSON, String, Array, document: { createElement: (t) => el(t === 'button' ? 'nvAdvToggle' : '', '') } };
  vm.createContext(ctx);
  vm.runInContext('var NV_ADV_TITLES=' + JSON.stringify([
    'دماغ نوفا', 'الجسر والصلاحيات', 'متقدم', 'مهارات بكتابتك', 'الإرسال المعلّق', 'الأدوات والصلاحيات',
    'افحص نفسك', 'وضع التجربة', 'تحديث Nova', 'قاعدة الكتب', 'الأفاتار', 'رسائل Nova التلقائية',
  ]) + ';\n' + src('nvSectionTitle') + '\n' + src('nvIsAdvTitle') + '\n' + src('nvSettingsTidy'), ctx);
  return ctx;
}

test('the everyday sections stay and the technical ones move', () => {
  const h = harness();
  const body = buildSettings(['عام', 'الصوت', 'دماغ نوفا', 'الذاكرة والمهارات', 'افحص نفسك', 'التفريغ على الموبايل']);
  const moved = h.nvSettingsTidy(body);
  assert.ok(moved > 0, 'something moved');
  const left = body.children.filter((c) => String(c.className).indexOf('sech') >= 0).map((c) => c.textContent);
  assert.deepEqual(left, ['عام', 'الصوت', 'الذاكرة والمهارات', 'التفريغ على الموبايل'], 'only the everyday headings are left');
  const box = body.querySelector('.nvAdvBox');
  assert.ok(box, 'one box holds the technical sections');
  const inside = box.querySelector('.nvAdvBody');
  const advHeads = inside.children.filter((c) => String(c.className).indexOf('sech') >= 0).map((c) => c.textContent);
  assert.deepEqual(advHeads, ['دماغ نوفا', 'افحص نفسك'], 'both technical headings are inside it');
});

test('a technical heading takes its own card with it, not the next section', () => {
  const h = harness();
  const body = buildSettings(['دماغ نوفا', 'عام']);
  h.nvSettingsTidy(body);
  const inside = body.querySelector('.nvAdvBody');
  assert.equal(inside.children.length, 2, 'the heading and its card moved together');
  assert.equal(inside.children[1].textContent, 'card 0', 'the card that followed it');
  const left = body.children.filter((c) => String(c.className).indexOf('sech') >= 0).map((c) => c.textContent);
  assert.deepEqual(left, ['عام']);
});

test('the box starts collapsed and there is only ever one', () => {
  const h = harness();
  const body = buildSettings(['عام', 'دماغ نوفا']);
  h.nvSettingsTidy(body);
  h.nvSettingsTidy(body);
  const boxes = body.children.filter((c) => String(c.className).indexOf('nvAdvBox') >= 0);
  assert.equal(boxes.length, 1, 'a second open does not add a second box');
  assert.equal(boxes[0].querySelector('.nvAdvBody').hidden, true, 'it starts closed');
});

test('the screen runs it when settings opens', () => {
  assert.ok(/nvSettingsTidy\(s\.querySelector\('\.sbody'\)\)/.test(page), 'openSettings tidies the body');
});
