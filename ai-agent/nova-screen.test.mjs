// Reading its own screen. No Accessibility service, no bridge, no values: the page walks its own DOM,
// names the elements that are visible, and says whether a field is filled, never what is in it.
//
// Run: node --test ai-agent/nova-screen.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const page = fs.readFileSync(path.join(HERE, 'index.html'), 'utf8');

function fn(name, next) {
  const i = page.indexOf('function ' + name + '(');
  assert.ok(i >= 0, name + ' is missing');
  const j = page.indexOf('function ' + next + '(', i);
  assert.ok(j > i, 'cannot delimit ' + name);
  return page.slice(i, j);
}

const ctx = vm.createContext({});
vm.runInContext(fn('nvScreenFmt', 'nvRecallBlock') + '\nglobalThis.__f=nvScreenFmt;', ctx);
const fmt = ctx.__f;

test('an element is written as tag, id, text and state', () => {
  const out = fmt([
    { tag: 'button', id: 'nvCheckUI', text: 'افحص نفسك', state: '' },
    { tag: 'div', id: '', text: 'نص', state: 'hidden' },
    { tag: 'input', id: 'upTok', text: '', state: 'field,filled' },
  ]);
  assert.equal(out.split('\n').length, 3);
  assert.ok(out.includes('button#nvCheckUI «افحص نفسك»'), out);
  assert.ok(out.includes('[hidden]'), out);
  assert.ok(out.includes('input#upTok [field,filled]'), out);
});

test('the dump never carries a field value', () => {
  const dump = fn('nvScreenNodes', 'nvScreenFmt');
  assert.ok(dump.includes("k.value?'filled':'empty'"), 'the field state is not a filled/empty test');
  assert.ok(!/k\.value\b(?!\?)/.test(dump.replace("k.value?'filled':'empty'", '')), 'a value is read somewhere else');
  assert.ok(!dump.includes('textContent'), 'raw text content would leak a value');
  assert.ok(dump.includes("k.childNodes"), 'own text nodes are not what is read');
});

test('the dump is capped and cannot recurse forever', () => {
  const dump = fn('nvScreenNodes', 'nvScreenFmt');
  assert.ok(dump.includes('max=max||120'), 'no default cap');
  assert.ok(dump.includes('out.length>=max'), 'the cap is not enforced');
  assert.ok(dump.includes('depth>8'), 'no depth limit');
});

test('no Accessibility API is used anywhere in the page', () => {
  for (const api of ['AccessibilityNodeInfo', 'getWindows', 'AccessibilityService', 'accessibilityNodeProvider']) {
    assert.ok(!page.includes(api), 'the page reaches for ' + api);
  }
  const native = fs.readFileSync(path.join(HERE, '../app/src/main/java/com/builder/htmlapp/MainActivity.java'), 'utf8');
  assert.ok(!/new NovaAccessibilityService|AccessibilityNodeInfo/.test(native), 'the activity reads the screen through Accessibility');
});

test('the tool is offered, classified as a read, and answers from the page itself', () => {
  const decl = page.indexOf("{name:'inspect_screen'");
  assert.ok(decl >= 0, 'the tool is not offered to the model');
  const impl = page.indexOf("if(name==='inspect_screen')");
  assert.ok(impl >= 0, 'the tool has no implementation');
  const body = page.slice(impl, page.indexOf("if(name==='recall')", impl));
  assert.ok(body.includes("document.getElementById('settings')"), 'the settings screen is not reachable by name');
  assert.ok(body.includes('nvScreenNodes('), 'it does not walk the DOM');
  assert.ok(body.includes('nvScreenFmt('), 'it does not format the result');
  const cls = fs.readFileSync(path.join(HERE, 'tool-result.js'), 'utf8');
  assert.ok(/inspect_screen:\s*\{ s: 'S'/.test(cls), 'the tool is not classified as a read');
});

test('reading the screen does not wait for a phone bridge, and can run twice', () => {
  /* ٢٧ ديسمبر: الجسر بقى غلاف nvToolFail('no_bridge', …) بدل نص. */
  const guard = page.indexOf("if(!window.Android){return nvToolFail('no_bridge','الجسر غير متاح');}");
  assert.ok(guard > 0, 'the bridge guard moved');
  const impl = page.indexOf("if(name==='inspect_screen')");
  const recall = page.indexOf("if(name==='recall')");
  assert.ok(impl >= 0 && impl < guard, 'inspect_screen sits behind the bridge guard');
  assert.ok(recall >= 0 && recall < guard, 'recall sits behind the bridge guard');
  const kinds = page.slice(page.indexOf('var GATEKIND={'), page.indexOf('function gateKind('));
  assert.ok(/inspect_screen:'read'/.test(kinds), 'a read that can only run once per task');
  assert.ok(/recall:'read'/.test(kinds), 'recall can only run once per task');
});
