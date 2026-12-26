/* Test: فحص الموديل المحلي — الأرقام اللي بيتقال عليها «مقيسة» لازم تكون مقيسة فعلًا.
 *
 * طلب فتحي (٢٦ ديسمبر ١٢:٤٢م، 261941236): زرار في قلب الإعدادات اسمه «فحص الموديل المحلي»
 * بيطلّع تقرير، «وبرده نوفا تعرف تعمل الكلام ده» — يعني نفس الفحص أمر في الشات.
 * وطلب الأب: وقت التحميل + توكن/ثانية + وقت أول توكن + سطر مختصر ينفع يتبعت.
 *
 * القاعدة اللي التست بيحرسها: اللي مش مقيس يتقال عنه «مش مقيس»، ومفيش «مطابق» من غير
 * حجم متوقع مسجّل، ومفيش «شغال» من غير رد حقيقي من الموديل.
 *
 * Run: node --test ai-agent/local-model-check.test.mjs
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

const src = ['nvCheckMb', 'nvModelCheckLines', 'nvModelCheckMatch'].map(fn).join('\n');
const run = new Function(src + '\nreturn {nvModelCheckLines:nvModelCheckLines,nvModelCheckMatch:nvModelCheckMatch};');
const api = run();

const READY = {
  fileBytes: 343000000, expectedBytes: 343000000, engine: 'READY', engineReady: true,
  backendInUse: 'cpu/llama.cpp', runTierModel: 'Qwen3-0.6B', runSizeLabel: '327 ميجا',
  firstMs: 120, tokensPerSec: 7.5, genMs: 900
};

test('موديل شغال: الحكم «شغال» والتقرير فيه أول توكن وسرعة ووقت تحميل', () => {
  const r = api.nvModelCheckLines(READY, { ok: true, text: 'تمام' }, 0, { ver: '139' });
  assert.equal(r.ok, true);
  assert.equal(r.verdict, 'شغال');
  const t = r.lines.join('\n');
  assert.match(t, /مطابق/);
  assert.match(t, /١\) الملف: موجود/);
  assert.match(t, /٣\) المحرك: READY · اللي شغال فعلًا: cpu\/llama\.cpp/);
  assert.match(t, /٤\) الموديل: Qwen3-0\.6B · 327 ميجا/);
  assert.match(t, /٥\) التحميل: المحرك كان محمّل قبل الفحص/);
  assert.match(t, /٧\) أول توكن: 120 مللي/);
  assert.match(t, /٨\) السرعة: 7\.5 توكن\/ثانية/);
  assert.match(r.share, /شغال/);
  assert.match(r.share, /7\.5 توكن\/ث/);
  assert.match(r.share, /نسخة 139/);
});

test('ملف مش موجود: «مش منزّل»، ومفيش ادعاء سرعة', () => {
  const r = api.nvModelCheckLines({ fileBytes: 0, expectedBytes: 343000000, engine: 'NONE' }, null, 0, {});
  assert.equal(r.ok, false);
  assert.equal(r.verdict, 'مش منزّل');
  const t = r.lines.join('\n');
  assert.match(t, /مش موجود على الجهاز/);
  assert.match(t, /ناقص 343000000 بايت/);
  assert.match(t, /٨\) السرعة: مش مقيسة/);
});

test('ملف ناقص: «الملف ناقص» بالفرق الصحيح', () => {
  const r = api.nvModelCheckLines({ fileBytes: 90, expectedBytes: 100, engine: 'READY', engineReady: true }, { ok: true, text: 'تمام' }, 0, {});
  assert.equal(r.verdict, 'الملف ناقص');
  assert.match(r.lines.join('\n'), /ناقص 10 بايت/);
});

test('مفيش حجم متوقع: بيقول كده، ومش بيقول «مطابق»', () => {
  const r = api.nvModelCheckLines({ fileBytes: 500, expectedBytes: 0, engine: 'READY', engineReady: true }, { ok: true, text: 'تمام' }, 0, {});
  const t = r.lines.join('\n');
  assert.match(t, /مفيش حجم متوقع مسجّل/);
  assert.ok(!/٢\) المطابقة: مطابق/.test(t));
});

test('منزّل بس مش بيرد: السبب من الجسر زي ما هو', () => {
  const r = api.nvModelCheckLines({ fileBytes: 100, expectedBytes: 100, engine: 'READY', engineReady: true }, { ok: false, reason: 'OOM' }, 0, {});
  assert.equal(r.ok, false);
  assert.match(r.verdict, /منزّل بس مش بيرد: OOM/);
  assert.match(r.lines.join('\n'), /٦\) الاختبار: مفيش رد — OOM/);
});

test('مفيش جسر: بيقول مفيش جسر بدل ما يخترع تقرير', () => {
  const r = api.nvModelCheckLines({}, null, 0, { noBridge: true });
  assert.equal(r.ok, false);
  assert.match(r.lines.join('\n'), /مفيش جسر دماغ/);
});

test('وقت التحميل بيتقال لما يكون مقيس', () => {
  const r = api.nvModelCheckLines(READY, { ok: true, text: 'تمام' }, 4200, {});
  assert.match(r.lines.join('\n'), /٥\) التحميل: 4200 مللي/);
});

test('أول توكن مش مقيس: بيتقال مش مقيس، مش صفر', () => {
  const j = Object.assign({}, READY, { firstMs: 0 });
  const r = api.nvModelCheckLines(j, { ok: true, text: 'تمام' }, 0, {});
  assert.match(r.lines.join('\n'), /٧\) أول توكن: مش مقيس/);
});

test('أمر الشات مربوط بالرسالة كلها', () => {
  for (const q of ['افحص الموديل المحلي', 'افحص الموديل المحلي؟', 'افحص لي الموديل المحلي', 'فحص الموديل المحلي', ' افحص الموديل المحلي! ']) {
    assert.equal(api.nvModelCheckMatch(q), true, q);
  }
  for (const q of ['افحص الموديل المحلي بكرة', 'افحص الموديل', 'الموديل المحلي افحص', '']) {
    assert.equal(api.nvModelCheckMatch(q), false, q);
  }
});

test('الزرار في الإعدادات والأمر في الشات قبل مسار الهوية', () => {
  assert.ok(html.includes('id="nvCheckBtn"'), 'الزرار مش موجود');
  assert.ok(html.includes('nvModelCheckUi()'), 'الزرار مش موصول');
  const route = html.indexOf("typeof nvModelCheckCmd==='function'");
  const selfRoute = html.indexOf("typeof nvSelfDirectAnswer==='function'");
  assert.ok(route > 0 && selfRoute > 0);
  assert.ok(route < selfRoute, 'أمر الفحص لازم ييجي قبل مسار الهوية');
  assert.ok(html.indexOf('id="nvCheckRep"') > 0, 'مكان التقرير مش موجود');
  assert.ok(html.includes('nvModelCheckSend()'), 'زرار «ابعت التقرير» مش موصول');
});
