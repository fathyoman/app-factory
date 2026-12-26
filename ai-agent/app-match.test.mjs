/* Test: اختيار التطبيق من الاسم — عتبة + هامش، وممنوع الاختيار الصامت.
 * ٢٦ ديسمبر (فتحي، «كلرنوت»): «كلرنوت» ← ColorNote كان تشابهه 0.800 بالظبط على عتبة 0.80،
 * وقرار الأب: نزّل العتبة، بس لو فيه اتنين قريبين نسأل بدل ما نختار.
 * Run: node --test ai-agent/app-match.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');

function grab(name) {
  const i = html.indexOf('function ' + name + '(');
  assert.ok(i > 0, 'مش موجود: ' + name);
  let j = html.indexOf('{', i);
  let depth = 0;
  for (; j < html.length; j++) {
    if (html[j] === '{') { depth++; } else if (html[j] === '}') { depth--; if (depth === 0) { j++; break; } }
  }
  return html.slice(i, j);
}
const consts = html.match(/var NV_APP_MATCH_MIN=[\d.]+;[\s\S]*?var NV_APP_MATCH_MARGIN=[\d.]+;/);
const ar2la = html.match(/var NV_AR2LA\s*=\s*\{[\s\S]*?\};/);
const alias = html.match(/var NV_APP_ALIAS=\{[\s\S]*?\};/);
const code = [consts[0], ar2la[0], alias[0],
  grab('nvArNorm'), grab('nvLatSkel'), grab('nvLev'), grab('nvSim'), grab('nvAppTop'),
  grab('nvAppScore'), grab('nvMatchApp')].join('\n');
const box = {};
vm.createContext(box);
vm.runInContext(code + '\n;globalThis.__m=nvMatchApp;globalThis.__min=NV_APP_MATCH_MIN;globalThis.__margin=NV_APP_MATCH_MARGIN;globalThis.__skel=nvLatSkel;globalThis.__sim=nvSim;', box);
const match = box.__m;

const APPS = [
  { label: 'ColorNote', pkg: 'com.socialnmobile.dictapps.notepad.color.note' },
  { label: 'Notes', pkg: 'com.example.notes' },
  { label: 'WhatsApp', pkg: 'com.whatsapp' }
];

test('العتبة نزلت والهامش موجود', () => {
  assert.ok(box.__min <= 0.7, 'العتبة لسه عالية: ' + box.__min);
  assert.ok(box.__margin > 0, 'مفيش هامش وضوح');
});

test('«كلرنوت» بقت توصل لـColorNote — والرقم مقاس', () => {
  const sim = box.__sim(box.__skel('كلرنوت'), box.__skel('ColorNote'));
  assert.ok(sim >= 0.79 && sim <= 0.81, 'التشابه اتغيّر: ' + sim);
  const r = match('كلرنوت', APPS);
  assert.equal(r.ok, true, 'مش لاقي ColorNote');
  assert.equal(r.app.label, 'ColorNote');
  assert.ok(r.score >= box.__min);
});

test('اتنين قريبين: بيسأل ومابيفتحش', () => {
  const two = [{ label: 'ColorNote', pkg: 'a.colornote' }, { label: 'ColorNotes', pkg: 'b.colornotes' }];
  const r = match('كلرنوت', two);
  assert.equal(r.ok, false, 'اختار لوحده في حالة التعادل');
  assert.equal(r.ambiguous, true, 'مش بيسأل');
  assert.ok(r.options.length >= 2, 'مفيش اختيارين معروضين');
});

test('مفيش حاجة قريبة: مابيخمّنش', () => {
  const far = [{ label: 'WhatsApp', pkg: 'com.whatsapp' }, { label: 'Camera', pkg: 'com.cam' }];
  const r = match('كلرنوت', far);
  assert.equal(r.ok, false);
  assert.equal(r.ambiguous, undefined);
  assert.equal(r.notFound, true);
});

test('الصفحة بتقول اسم التطبيق اللي فتحته، والغامض بيتسأل عنه', () => {
  assert.ok(html.includes("var _ms='بفتح «'+String(_m.app.label||_apn)+'».'"), 'مابيقولش اسم التطبيق اللي فتحه');
  assert.ok(html.includes('تقصد أنهي واحد؟ مش هفتح حاجة لحد ما تقول'), 'مفيش سؤال في الحالة الغامضة');
});
