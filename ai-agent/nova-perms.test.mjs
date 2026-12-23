// The permissions page: every tool named, what kind it is, and which ones he switched off himself.
// A switched-off tool is refused before anything else runs, and the list is built from the real
// catalog, never a hand-kept copy.
//
// Run: node --test ai-agent/nova-perms.test.mjs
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

function load(blocked) {
  const store = { aiToolBlocked: JSON.stringify(blocked || []) };
  const src = [
    'var CAP_GROUPS=[{t:"الموبايل",tools:["speak","notify"]},{t:"الملاحظات",tools:["save_note"]}];',
    'var TOOLS=[{name:"speak"},{name:"notify"},{name:"save_note"},{name:"orphan_tool"}];',
    'var GATEKIND={speak:"compensatable",notify:"compensatable",save_note:"reversible"};',
    'var localStorage={getItem:function(k){return __s[k]===undefined?null:__s[k];},setItem:function(k,v){__s[k]=v;}};',
    'function nvSay(){}',
    'function nvPermRender(){}',
    'var __s=' + JSON.stringify(store) + ';',
    fn('nvPermBlocked', 'nvPermIsBlocked'),
    fn('nvPermIsBlocked', 'nvPermToggle'),
    fn('nvPermRows', 'nvPermRender'),
    'globalThis.__r=nvPermRows;globalThis.__b=nvPermIsBlocked;globalThis.__s=__s;',
  ].join('\n');
  const ctx = vm.createContext({});
  vm.runInContext(src, ctx);
  return { rows: ctx.__r, blocked: ctx.__b, store: ctx.__s };
}

test('the list comes from the real catalog, including tools with no group', () => {
  const g = load([]);
  const groups = g.rows();
  const names = groups.flatMap((x) => x.rows.map((r) => r.name));
  assert.ok(names.includes('speak') && names.includes('save_note'), 'the catalog is not read');
  assert.ok(names.includes('orphan_tool'), 'a tool outside the groups is missing from the page');
  const total = names.length;
  assert.equal(new Set(names).size, total, 'a tool is listed twice');
});

test('each row carries the kind the gate uses', () => {
  const g = load([]);
  const rows = g.rows().flatMap((x) => x.rows);
  const note = rows.find((r) => r.name === 'save_note');
  assert.equal(note.kind, 'reversible');
  const speak = rows.find((r) => r.name === 'speak');
  assert.equal(speak.kind, 'compensatable');
});

test('what he switched off is shown as off, and the rest as on', () => {
  const g = load(['notify']);
  const rows = g.rows().flatMap((x) => x.rows);
  assert.equal(rows.find((r) => r.name === 'notify').off, true);
  assert.equal(rows.find((r) => r.name === 'speak').off, false);
  assert.equal(g.blocked('notify'), true);
  assert.equal(g.blocked('speak'), false);
});

test('a blocked tool is refused before the blocker, the gate or the work', () => {
  const i = page.indexOf('async function runTool(name,args,opts){');
  assert.ok(i > 0, 'runTool is gone');
  const body = page.slice(i, i + 900);
  const perm = body.indexOf('nvPermIsBlocked(name)');
  assert.ok(perm >= 0, 'runTool does not check the switched-off list');
  assert.ok(perm < body.indexOf('NovaState.blocker'), 'the check runs after the state blocker');
  assert.ok(perm < body.indexOf('runToolCore'), 'the check runs after the work');
  /* The wording lives in one function now, so the check follows it there instead of a copy here. */
  assert.ok(body.includes('NV_PERM_BLOCKED(name)'), 'the refusal does not come from NV_PERM_BLOCKED');
  const fn = page.slice(page.indexOf('function NV_PERM_BLOCKED('), page.indexOf('function NV_PERM_BLOCKED(') + 300);
  assert.ok(fn.includes('ممنوعة من عندك'), 'the refusal does not say who switched it off');
});

test('the section is in the page once, inside the scroll area', () => {
  assert.equal(page.split('id="permList"').length - 1, 1, 'the list container is missing or duplicated');
  assert.equal(page.split('<div class="sech">الأدوات والصلاحيات</div>').length - 1, 1, 'the heading is missing or repeated');
  const i = page.indexOf('<div id="settings"');
  const bodyStart = page.indexOf('class="sbody"', i);
  const perm = page.indexOf('id="permList"', i);
  assert.ok(bodyStart > 0 && perm > bodyStart, 'the section sits outside the scroll area');
  assert.ok(page.includes("setGuard('الأدوات والصلاحيات',nvPermRender)"), 'it never renders on open');
});

test('the page never offers a general permission', () => {
  const sec = page.slice(page.indexOf('الأدوات والصلاحيات'), page.indexOf('id="permList"') + 200);
  assert.ok(!/صلاحية عامة|كل الصلاحيات|allow all/i.test(sec), 'a blanket permission leaked into the page');
  assert.ok(sec.includes('وقت التنفيذ'), 'the page does not say every tool still asks at run time');
});
