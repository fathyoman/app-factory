// Every skin must be readable. Fathy looked at the phone on 23 December and saw the Glass title
// dark on dark; a colour pair that only looks fine in the mockup is a pair nobody can read.
//
// This reads the one theme registry the app ships (NovaThemes.java) and checks the four pairs a
// reader actually depends on: text on the page, the bar title on the bar, the dim text, and the
// accent ink on the accent. WCAG AA for body text is 4.5:1, and that is the line here.
//
// Run: node --test ai-agent/theme-contrast.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const SRC = new URL('../app/src/main/java/com/builder/htmlapp/theme/NovaThemes.java', import.meta.url);

function parseThemes(java) {
  const out = [];
  const re = /theme\("([^"]+)",\s*"([^"]*)",\s*"([^"]*)",\s*0x([0-9A-Fa-f]{8}),\s*0x([0-9A-Fa-f]{8}),\s*0x([0-9A-Fa-f]{8}),\s*t\(([\s\S]*?)\)\);/g;
  let m;
  while ((m = re.exec(java))) {
    const tokens = {};
    const tre = /"([a-z0-9-]+)",\s*"([^"]*)"/g;
    let t;
    while ((t = tre.exec(m[7]))) { tokens[t[1]] = t[2]; }
    out.push({
      id: m[1], ar: m[2], en: m[3],
      statusBar: m[4], navBar: m[5], splash: m[6],
      tokens,
    });
  }
  return out;
}

function hexToRgb(h) {
  const s = String(h).replace('#', '');
  if (s.length === 3) { return [0, 1, 2].map((i) => parseInt(s[i] + s[i], 16)); }
  if (s.length !== 6 && s.length !== 8) { return null; }
  return [parseInt(s.slice(0, 2), 16), parseInt(s.slice(2, 4), 16), parseInt(s.slice(4, 6), 16)];
}

/** Any CSS colour the registry uses, over a backdrop. Returns [r,g,b] or null. */
function toRgb(value, backdrop) {
  const v = String(value || '').trim();
  if (v.startsWith('#')) { return hexToRgb(v); }
  const rgba = v.match(/rgba?\(([^)]+)\)/);
  if (rgba) {
    const parts = rgba[1].split(',').map((x) => parseFloat(x.trim()));
    const a = parts.length > 3 ? parts[3] : 1;
    const base = backdrop || [255, 255, 255];
    return [0, 1, 2].map((i) => Math.round(parts[i] * a + base[i] * (1 - a)));
  }
  return null; // gradients and keywords: nothing to measure, and nothing claimed
}

function luminance(rgb) {
  const c = rgb.map((x) => {
    const s = x / 255;
    return s <= 0.03928 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
  });
  return 0.2126 * c[0] + 0.7152 * c[1] + 0.0722 * c[2];
}

function ratio(fg, bg) {
  if (!fg || !bg) { return null; }
  const a = luminance(fg), b = luminance(bg);
  const hi = Math.max(a, b), lo = Math.min(a, b);
  return Math.round(((hi + 0.05) / (lo + 0.05)) * 100) / 100;
}

const java = fs.readFileSync(SRC, 'utf8');
const themes = parseThemes(java);

test('the registry parses: every skin is read from the shipped source', () => {
  assert.ok(themes.length >= 7, 'expected at least 7 skins, read ' + themes.length + ': ' + themes.map((t) => t.id).join(', '));
  assert.ok(themes.some((t) => t.id === 'classic'), 'the default skin is there');
});

for (const t of themes) {
  test(`${t.id} (${t.ar}): the page text is readable on the page`, () => {
    const bg = toRgb(t.tokens.bg);
    const text = toRgb(t.tokens.text);
    const r = ratio(text, bg);
    assert.ok(r !== null, 'both colours are plain colours');
    assert.ok(r >= 4.5, `${t.id}: text ${t.tokens.text} on bg ${t.tokens.bg} is ${r}:1, needs 4.5:1`);
  });

  test(`${t.id} (${t.ar}): the bar title is readable on the bar`, () => {
    const pageBg = toRgb(t.tokens.bg);
    const bar = toRgb(t.tokens.bar, pageBg);
    const barText = toRgb(t.tokens['bar-text'], bar);
    const r = ratio(barText, bar);
    assert.ok(r !== null);
    assert.ok(r >= 4.5, `${t.id}: bar-text ${t.tokens['bar-text']} on bar ${t.tokens.bar} is ${r}:1, needs 4.5:1`);
  });

  test(`${t.id} (${t.ar}): the dim text still reads`, () => {
    const bg = toRgb(t.tokens.bg);
    const dim = toRgb(t.tokens.dim);
    const r = ratio(dim, bg);
    assert.ok(r !== null);
    assert.ok(r >= 3, `${t.id}: dim ${t.tokens.dim} on bg ${t.tokens.bg} is ${r}:1, needs 3:1`);
  });

  test(`${t.id} (${t.ar}): the text on an accent button reads`, () => {
    const accent = toRgb(t.tokens.accent);
    const ink = toRgb(t.tokens['on-accent'], accent);
    const r = ratio(ink, accent);
    assert.ok(r !== null);
    assert.ok(r >= 4.5, `${t.id}: on-accent ${t.tokens['on-accent']} on accent ${t.tokens.accent} is ${r}:1, needs 4.5:1`);
  });

  test(`${t.id} (${t.ar}): the coloured accent text still reads on the page`, () => {
    const bg = toRgb(t.tokens.bg);
    const ink = toRgb(t.tokens['accent-ink']);
    const r = ratio(ink, bg);
    assert.ok(r !== null);
    assert.ok(r >= 3, `${t.id}: accent-ink ${t.tokens['accent-ink']} on bg ${t.tokens.bg} is ${r}:1, needs 3:1`);
  });
}

test('no skin spaces Arabic letters apart', () => {
  const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  // Arabic is cursive: any positive letter-spacing on a title breaks the joins between letters.
  const bad = [...page.matchAll(/html\[data-nv-theme="([^"]+)"\][^{]*\{[^}]*letter-spacing:\s*(\.\d+|\d*\.?\d+)em[^}]*\}/g)]
    .filter((m) => parseFloat(m[2]) > 0)
    .map((m) => m[1] + ' :: ' + m[0].slice(m[0].indexOf('letter-spacing'), m[0].indexOf('letter-spacing') + 24));
  assert.deepEqual(bad, [], 'a skin spaces the Arabic title apart: ' + bad.join(' | '));
});

test('a light skin paints the greeting with its own ink, not the dark gradient', () => {
  const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  for (const id of ['3-bold', '5-glass']) {
    const re = new RegExp('html\\[data-nv-theme="' + id + '"\\] #welcome h1[^{]*\\{[^}]*-webkit-text-fill-color');
    assert.ok(re.test(page), id + ' sets the greeting ink itself instead of the #7aa2ff..#ff9ab5 gradient');
  }
});

/* الاتجاهات التلاتة الجديدة (المجلس، المخطوطة الحيّة، النبض) بتعيش في الصفحة كـEXTRA، مش في سجل
   الكوتلن. نفس أزواج التباين بتنطبق عليها. */
function extraThemes() {
  const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  const at = page.indexOf('var EXTRA = ');
  if (at < 0) { return []; }
  const start = page.indexOf('{', at);
  let depth = 0, i = start;
  for (; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { break; } }
  }
  const json = page.slice(start, i + 1);
  const parsed = JSON.parse(json);
  return Object.keys(parsed).map((id) => ({ id, ar: id, tokens: parsed[id] }));
}

for (const t of extraThemes()) {
  test(`${t.id}: the page text is readable on the page`, () => {
    const r = ratio(toRgb(t.tokens.text), toRgb(t.tokens.bg));
    assert.ok(r >= 4.5, `${t.id}: text on bg is ${r}:1`);
  });
  test(`${t.id}: the bar title is readable on the bar`, () => {
    const bar = toRgb(t.tokens.bar, toRgb(t.tokens.bg));
    const r = ratio(toRgb(t.tokens['bar-text'], bar), bar);
    assert.ok(r >= 4.5, `${t.id}: bar-text on bar is ${r}:1`);
  });
  test(`${t.id}: the text on an accent button reads`, () => {
    const accent = toRgb(t.tokens.accent);
    const r = ratio(toRgb(t.tokens['on-accent'], accent), accent);
    assert.ok(r >= 4.5, `${t.id}: on-accent on accent is ${r}:1`);
  });
}

test('the three directions are added beside the seven, none replaced', () => {
  const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');
  for (const id of ['7-majlis', '8-live-manuscript', '9-pulse']) {
    assert.ok(page.includes('"' + id + '"'), id + ' is in the theme layer');
  }
  assert.ok(/EXTRA_META/.test(page) && /out\.push\(m\)/.test(page), 'the picker merges them into the list');
  assert.ok(/if\(EXTRA\[id\]\)return EXTRA\[id\]/.test(page), 'their tokens are used when the bridge does not know them');
});
