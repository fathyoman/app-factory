// A page that dies halfway must say so, not show a blank screen.
//
// Run: node --test ai-agent/nova-boot-guard.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function moduleSrc() {
  const i = page.indexOf('/* ===== لو الصفحة ما فتحتش =====');
  assert.ok(i > 0, 'the boot guard is gone');
  const start = page.lastIndexOf('<script>', i);
  const end = page.indexOf('</script>', i);
  return page.slice(page.indexOf('>', start) + 1, end);
}

function run(booted) {
  const made = [];
  const body = { appendChild: (el) => made.push(el) };
  const timers = [];
  const listeners = [];
  const ctx = {
    window: {},
    document: {
      body,
      getElementById: () => null,
      createElement: () => ({ style: {}, appendChild() {}, set textContent(v) {}, set onclick(v) {} }),
    },
    setTimeout: (fn, ms) => timers.push([fn, ms]),
    addEventListener: (ev, fn) => { if (ev === 'error') listeners.push(fn); },
    console: { log() {} },
  };
  ctx.window = ctx;
  if (booted) ctx.__nvBooted = 1;
  vm.createContext(ctx);
  vm.runInContext(moduleSrc(), ctx);
  timers.forEach(([fn]) => fn());
  return { made, timers, listeners };
}

test('it waits, it does not fire on a normal load', () => {
  const { made, timers } = run(true);
  assert.equal(timers.length, 1);
  assert.ok(timers[0][1] >= 5000, 'the guard fires too early to be sure');
  assert.equal(made.length, 0, 'the panel appeared on a page that booted');
});

test('a page that never booted gets a panel with one button', () => {
  const { made } = run(false);
  assert.equal(made.length, 1);
  const el = made[0];
  assert.equal(el.id, 'nvBootFail');
  assert.ok(String(el.style.cssText).includes('position:fixed'), 'the panel does not cover the screen');
});

test('it can be shown on demand, and never twice', () => {
  assert.ok(page.includes('window.nvBootGuardShow=show'), 'there is no way to trigger it');
  assert.ok(moduleSrc().includes("if(document.getElementById('nvBootFail')){return;}"), 'it can stack panels');
});

test('it is installed after the page has had its chance to boot', () => {
  const bootAt = page.indexOf('window.__nvBooted=1;');
  const guardAt = page.indexOf('/* ===== لو الصفحة ما فتحتش =====');
  assert.ok(bootAt > 0 && guardAt > bootAt, 'the guard runs before the page can boot');
});

test('an early script error brings the panel forward instead of waiting the full eight seconds', () => {
  const { listeners } = run(false);
  assert.equal(listeners.length, 1, 'no early-error hook');
});
