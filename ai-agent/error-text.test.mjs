/* Test: النص اللي فتحي بيقراه — مفيش كود داخلي، ومفيش «اتقطع عند صفر».
 *
 * الأربعة اللي سمّتها البوابة (٢٦ ديسمبر):
 *  ١. __nvAbort كان بيتعرض خام في مواضع مش الشات (كارت الدماغ، سطر الحالة، سطر الفشل).
 *  ٢. قاعدة كتب التصوف مقفولة والصفحة بتسكت (nvSufiRecall بيرجع notready من غير كلمة).
 *  ٣. أمر «افحص الموديل المحلي» كان بيستنى الفحص كله والشات فاضي.
 *  ٤. Piper: played=0 كان بيتقال «اتقطع عند 0» بدل «مطلعش صوت خالص»، وinitMs مش في السطر.
 *
 * كل تست هنا بيفشل لو النص الخام رجع تاني.
 *
 * Run: node --test ai-agent/error-text.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');

function fn(name) {
  const re = new RegExp('(?:^|\\n)function ' + name + '\\s*\\(', 'g');
  const m = re.exec(html);
  if (!m) { throw new Error('not found: ' + name); }
  let i = html.indexOf('{', m.index + m[0].length - 1);
  let depth = 0;
  for (; i < html.length; i++) {
    if (html[i] === '{') { depth++; } else if (html[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return html.slice(m.index, i);
}
function assignedFn(name) {
  const key = 'window.' + name + '=function';
  const i = html.indexOf(key);
  if (i < 0) { throw new Error('not found: ' + name); }
  let j = html.indexOf('{', i);
  let depth = 0;
  for (; j < html.length; j++) {
    if (html[j] === '{') { depth++; } else if (html[j] === '}') { depth--; if (depth === 0) { j++; break; } }
  }
  return html.slice(i + key.length - 'function'.length, j);
}

function speakSandbox(statusJson) {
  const steps = [];
  const g = { addStep: (t) => steps.push(t), console };
  if (statusJson) { g.NativeTts = { status: () => statusJson }; }
  const run = new Function('g', 'with(g){ var window=g; var speakReport=' + assignedFn('speakReport') + ';\nreturn speakReport; }');
  return { speak: run(g), steps };
}

test('Piper: صفر ثانية = «مطلعش صوت خالص»، مش «اتقطع عند صفر»', () => {
  const { speak, steps } = speakSandbox();
  speak(0, 3);
  assert.match(steps[0], /مطلعش صوت خالص/);
  assert.ok(!/اتقطع/.test(steps[0]));
});

test('Piper: قطع حقيقي لسه بيتقال «اتقطع عند»', () => {
  const { speak, steps } = speakSandbox();
  speak(1.2, 3);
  assert.match(steps[0], /اقتطع/);
});

test('Piper: initMs بيتقري من الجسر وبيتحط في السطر', () => {
  const { speak, steps } = speakSandbox(JSON.stringify({ initMs: 740 }));
  speak(0, 3);
  assert.match(steps[0], /المحرك جهّز في 740 مللي/);
});

test('__nvAbort مايتعرضش خام في كارت الدماغ', () => {
  assert.ok(!html.includes("خطأ: '+j.lastError"), 'سطر الخطأ رجع خام في كارت الدماغ');
  assert.ok(html.includes("خطأ: '+nvWhyHuman(j.lastError)"), 'سطر الخطأ مش بيمر على nvWhyHuman');
});

test('nvWhyHuman بيترجم __nvAbort لكلام بشري', () => {
  const run = new Function(fn('nvWhyHuman') + '\nreturn nvWhyHuman;');
  const f = run();
  const t = f('__nvAbort');
  assert.match(t, /اتقطع/);
  assert.ok(!/__nvAbort/.test(t), 'الكود الداخلي فضل في النص');
});

test('nvBrainWhy بيمرر سبب المحرك على nvWhyHuman', () => {
  const i = html.indexOf('function nvBrainWhy(');
  const body = html.slice(i, i + 700);
  assert.ok(!/w=String\(st\.lastError\)/.test(body), 'سبب المحرك رجع خام');
  assert.match(body, /w=nvWhyHuman\(st\.lastError\)/);
});

test('قاعدة الكتب المقفولة بتتقال مرة واحدة', () => {
  const g = {
    window: {}, console,
    Android: { sufiSearch() { return '{}'; }, sufiReady() { return false; } }
  };
  g.window.Android = g.Android;
  const run = new Function('g', 'with(g){' + fn('nvSufiRecall') + '\nreturn nvSufiRecall; }');
  const rec = run(g)('إيه معنى الصبر');
  assert.equal(rec.route, 'notready');
  assert.match(String(rec.note || ''), /قاعدة الكتب مش مفتوحة دلوقتي/);
  const badge = fn('nvSufiBadge');
  assert.match(badge, /notready/);
  assert.match(badge, /__nvSufiNoteShown/, 'السطر مش محدود بمرة واحدة');
  assert.match(badge, /مش من الكتب/);
});

test('أمر الفحص بيعرض حالة قبل ما يستنى ويقفلها بعده', () => {
  const i = html.indexOf('async function nvModelCheckCmd(');
  assert.ok(i > 0);
  const body = html.slice(i, i + 1200);
  const band = body.indexOf("bandStart('بفحص الموديل المحلي…')");
  const busy = body.indexOf('novaSetBusy(true)');
  const wait = body.indexOf('await nvModelCheck()');
  assert.ok(band > 0, 'مفيش شريط حالة أثناء الفحص');
  assert.ok(busy > 0, 'الدور مش بيبقى مشغول — يعني زرار الإيقاف مش بيظهر');
  assert.ok(wait > band && wait > busy, 'الحالة لازم تبدأ قبل الانتظار');
  assert.match(body, /bandEnd\(\)/, 'شريط الحالة مابيتقفلش');
  assert.match(body, /novaSetBusy\(false\)/, 'الدور مابيتقفلش بعد الفحص');
  assert.ok(body.indexOf("addMsg('bot','بفحص") < 0, 'سطر الشات المؤقت رجع تاني');
});

test('الفحص المتقطع بيقول إنه اتوقف مش «مش بيرد»', () => {
  const i = html.indexOf('function nvModelCheckLines(');
  const body = html.slice(i, i + 2600);
  assert.match(body, /ABANDONED/, 'مفيش تمييز للمهمة المتروكة');
  assert.match(body, /الفحص اتوقف/);
});
