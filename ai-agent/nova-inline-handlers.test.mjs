/* The buttons that do nothing, and the publishes that throw.
 *
 * Two real faults found on Fathy's phone, both the same shape: a name that exists only inside a
 * closure, used from a place that cannot see it.
 *
 *   1. `onclick="rumbleSet(!rumbleOn())"` — rumbleSet and arzSpeedTap are declared inside the page's
 *      big IIFE, and the line that published them (`window.rumbleOn=rumbleOn;window.rumbleSet=…`)
 *      sat OUTSIDE that IIFE. At load that line threw `ReferenceError: rumbleOn is not defined`, so
 *      the rest of the line — rumbleSet, arzSpeedTap — was never published: two dead buttons plus a
 *      load-time exception. Verified two ways: brace-scope analysis of the file, and running the
 *      real page in a DOM where the error appeared and the names were `undefined`.
 *
 *   2. The earlier version of this test only looked at `name(` inside a handler and treated a whole
 *      <script> block as wrapped or not, so it missed both the bare variable `OFF` in
 *      `offSet(!OFF.on)` and anything defined inside an IIFE in an unwrapped block.
 *
 * What this test does now: builds a real scope stack for every inline script (strings, comments and
 * regexes masked), then checks
 *   a) every `window.X = X` publishes a name that is actually visible at that point, and
 *   b) every name a static inline handler uses resolves to a top-level declaration or an effective
 *      publish.
 *
 *   node --test ai-agent/nova-inline-handlers.test.mjs
 */
import { readFileSync, existsSync } from 'node:fs';
import { join, dirname } from 'node:path';
import { fileURLToPath } from 'node:url';
import test from 'node:test';
import assert from 'node:assert/strict';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

/* ---- mask strings, comments and regexes so braces are only braces -------------------------- */
function mask(src) {
  const out = src.split('');
  let i = 0;
  let prev = '';
  while (i < src.length) {
    const c = src[i], n = src[i + 1];
    if (c === '/' && n === '/') { while (i < src.length && src[i] !== '\n') { out[i] = ' '; i++; } continue; }
    if (c === '/' && n === '*') { const e = src.indexOf('*/', i + 2); const end = e < 0 ? src.length : e + 2; for (let k = i; k < end; k++) if (src[k] !== '\n') out[k] = ' '; i = end; continue; }
    if (c === '"' || c === "'" || c === '`') {
      const q = c; out[i] = ' '; i++;
      while (i < src.length) {
        if (src[i] === '\\') { out[i] = ' '; if (i + 1 < src.length) out[i + 1] = ' '; i += 2; continue; }
        if (src[i] === q) { out[i] = ' '; i++; break; }
        if (src[i] !== '\n') out[i] = ' ';
        i++;
      }
      continue;
    }
    if (c === '/' && /[(,=:[!&|?{};+\-*%~^]/.test(prev)) {
      out[i] = ' '; i++;
      let inClass = false;
      while (i < src.length) {
        if (src[i] === '\\') { out[i] = ' '; if (i + 1 < src.length) out[i + 1] = ' '; i += 2; continue; }
        if (src[i] === '[') inClass = true; else if (src[i] === ']') inClass = false;
        else if (src[i] === '/' && !inClass) { out[i] = ' '; i++; break; }
        if (src[i] !== '\n') out[i] = ' ';
        i++;
      }
      continue;
    }
    if (!/\s/.test(c)) prev = c;
    i++;
  }
  return out.join('');
}

/* ---- one entry per inline <script>, with a scope stack at every offset ---------------------- */
const blocks = [...page.matchAll(/<script(?![^>]*\bsrc=)[^>]*>([\s\S]*?)<\/script>/gi)].map((m) => {
  const start = m.index + m[0].indexOf('>') + 1;
  const masked = mask(m[1]);
  const stackAt = new Array(masked.length + 1);
  const depthAt = new Int32Array(masked.length + 1);
  const stack = [];
  let id = 0;
  for (let i = 0; i < masked.length; i++) {
    stackAt[i] = stack.slice();
    depthAt[i] = stack.length;
    if (masked[i] === '{') stack.push(id++);
    else if (masked[i] === '}') stack.pop();
  }
  stackAt[masked.length] = stack.slice();
  depthAt[masked.length] = stack.length;
  return { start, end: start + m[1].length, masked, stackAt, depthAt, line: page.slice(0, m.index).split('\n').length };
});

function scopeAt(offset) {
  const b = blocks.find((x) => offset >= x.start && offset < x.end);
  if (!b) return null;
  const i = offset - b.start;
  return { block: b, depth: b.depthAt[i], stack: b.stackAt[i], line: page.slice(0, offset).split('\n').length };
}

function visibleFrom(def, use) {
  if (def.block !== use.block) return def.depth === 0;   // a global set by another script
  if (def.stack.length > use.stack.length) return false;
  for (let i = 0; i < def.stack.length; i++) if (def.stack[i] !== use.stack[i]) return false;
  return true;
}

/* ---- declarations, publishes, and the publishes that are actually in scope ------------------ */
const defs = new Map();
function addDef(name, scope) {
  if (!defs.has(name)) defs.set(name, []);
  defs.get(name).push(scope);
}
for (const b of blocks) {
  for (const m of b.masked.matchAll(/(?:^|[;{}\s])(?:async\s+)?function\s+([A-Za-z_$][\w$]*)\s*\(/g)) {
    addDef(m[1], scopeAt(b.start + m.index + m[0].indexOf('function')));
  }
  for (const m of b.masked.matchAll(/(?:^|[;{}\s])(?:var|let|const)\s+([A-Za-z_$][\w$]*)\s*=/g)) {
    addDef(m[1], scopeAt(b.start + m.index + m[0].length - m[1].length));
  }
}

const publishes = [];
for (const b of blocks) {
  for (const m of b.masked.matchAll(/(?:window|self|root|globalThis)\.([A-Za-z_$][\w$]*)\s*=\s*([A-Za-z_$][\w$]*)/g)) {
    publishes.push({ name: m[1], rhs: m[2], scope: scopeAt(b.start + m.index), line: scopeAt(b.start + m.index).line });
  }
}
for (const m of page.matchAll(/(?:window|self|root|globalThis)\[\s*'([A-Za-z_$][\w$]*)'\s*\]\s*=/g)) {
  publishes.push({ name: m[1], rhs: null, scope: null, line: page.slice(0, m.index).split('\n').length });
}
for (const m of page.matchAll(/<script[^>]*\bsrc=["']([^"']+)["']/gi)) {
  const f = join(here, m[1].split('/').pop());
  if (!existsSync(f)) continue;
  for (const x of readFileSync(f, 'utf8').matchAll(/(?:window|self|root|globalThis)(?:\.([A-Za-z_$][\w$]*)|\[\s*'([A-Za-z_$][\w$]*)'\s*\])\s*=/g)) {
    publishes.push({ name: x[1] || x[2], rhs: null, scope: null, line: 0 });
  }
}

const brokenPublishes = [];
const effectivePublishes = new Set();
/* a name that is global because an earlier line published it counts as a declaration too */
const knownGlobals = new Set();
for (const [name, list] of defs) if (list.some((d) => d.depth === 0)) knownGlobals.add(name);
for (const p of [...publishes].sort((a, b) => a.line - b.line)) {
  if (!p.rhs || p.rhs !== p.name) { effectivePublishes.add(p.name); knownGlobals.add(p.name); continue; }
  const declared = defs.get(p.rhs) || [];
  if (!declared.length || knownGlobals.has(p.rhs) || declared.some((d) => visibleFrom(d, p.scope))) {
    effectivePublishes.add(p.name);
    knownGlobals.add(p.name);
    continue;
  }
  brokenPublishes.push({ name: p.name, line: p.line, defs: declared.map((d) => d.line + '@' + d.depth) });
}

/* a publish is also a declaration for every later script */
const globalNames = new Set(effectivePublishes);
for (const [name, list] of defs) if (list.some((d) => d.depth === 0)) globalNames.add(name);

const BUILTIN = new Set(`alert confirm prompt setTimeout clearTimeout setInterval clearInterval
requestAnimationFrame cancelAnimationFrame queueMicrotask fetch parseInt parseFloat isNaN isFinite
String Number Boolean JSON Math Date Array Object RegExp Error Promise Map Set WeakMap Symbol BigInt
encodeURIComponent decodeURIComponent encodeURI decodeURI escape unescape
if for while do switch catch return typeof instanceof in of new void delete throw try else case break continue
function class var let const this true false null undefined NaN Infinity event
window document navigator localStorage sessionStorage console location history screen performance
Android imageUrl Image Audio File FileReader Blob URL FormData XMLHttpRequest WebSocket AbortController
TextDecoder TextEncoder Uint8Array Uint8ClampedArray Uint16Array Uint32Array Int8Array Int32Array Float32Array
ArrayBuffer DataView btoa atob crypto matchMedia getComputedStyle
speechSynthesis SpeechSynthesisUtterance MutationObserver ResizeObserver IntersectionObserver
indexedDB caches clipboard Notification AudioContext webkitAudioContext __nvVC __nvBooted __nvOtaRun`.split(/\s+/));

const scriptRanges = blocks.map((b) => [b.start, b.end]);
const handlers = [...page.matchAll(/\son([a-z]+)\s*=\s*"([^"]*)"/gi)]
  .filter((m) => !scriptRanges.some(([a, e]) => m.index >= a && m.index < e));

const unresolved = [];
for (const m of handlers) {
  const code = m[2].replace(/&quot;/g, '"').replace(/&#39;/g, "'");
  const locals = new Set([...code.matchAll(/(?:catch\s*\(\s*|function\s*\(\s*|function\s+[A-Za-z_$][\w$]*\s*\(\s*)([A-Za-z_$][\w$]*)/g)].map((x) => x[1]));
  for (const id of code.matchAll(/(?<![.\w$'"`])([A-Za-z_$][\w$]*)/g)) {
    const name = id[1];
    if (BUILTIN.has(name) || locals.has(name)) continue;
    if (globalNames.has(name)) continue;
    unresolved.push({ name, line: page.slice(0, m.index).split('\n').length, code: code.slice(0, 60) });
  }
}

test('every window.X = X publishes a name that is in scope where it is written', () => {
  const detail = brokenPublishes.map((b) => b.name + ' at line ' + b.line + ' (defined at ' + b.defs.join(', ') + ')').join(' | ');
  assert.equal(brokenPublishes.length, 0,
    'these publishes throw ReferenceError at load, and every other assignment on the same line is skipped: ' + detail);
});

test('every name an inline handler uses resolves in global scope', () => {
  const seen = new Set();
  const detail = unresolved.filter((u) => { const k = u.name + '@' + u.line; if (seen.has(k)) return false; seen.add(k); return true; })
    .map((u) => u.name + ' at line ' + u.line + ' in onclick=' + u.code).join(' | ');
  assert.equal(seen.size, 0, 'a button that throws ReferenceError when pressed: ' + detail);
});

/* ---- the three buttons Fathy pressed, pinned by name -------------------------------------- */
for (const n of ['offSet', 'OFF', 'rumbleSet', 'rumbleOn', 'arzSpeedTap']) {
  test(n + ' is reachable from an inline handler', () => {
    assert.ok(globalNames.has(n), n + ' cannot be resolved from global scope, so its button is dead');
  });
}

test('the rumble publish sits inside the scope that declares those names', () => {
  // It was moved out of the IIFE once already; the check above catches it, this says why.
  const at = page.indexOf('window.rumbleOn=rumbleOn');
  assert.ok(at > 0, 'nothing publishes rumbleOn');
  const s = scopeAt(at);
  assert.ok(s && s.depth >= 1, 'the rumble publish is back at top level, outside the IIFE that declares the names');
});
