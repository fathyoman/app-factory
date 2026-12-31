/* Test: وسم تفكير مفتوح مش بيبلع الرد — ومش بيعرض تفكير.
 *
 * ٣١ ديسمبر (فا): الموديل ساعات بيفتح  ولا بيقفله. التنظيف كان بيمسح كل اللي بعد الوسم،
 * فالصفحة تقول «الرد كله كان تفكير» ورد حقيقي كامل يضيع.
 *
 * القاعدة اللي بنختبرها: بناخد اللي بعد **علامة إجابة واضحة** بس — نهاية دور الموديل
 * (<|im_end|>) أو سطر معنون «الإجابة:». من غير علامة، النص يفضل تفكير ويتشال (THINKONLY).
 *
 * Run: node --test ai-agent/think-recover.test.mjs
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
const strip = new Function(fn('nvStripThink') + '\nreturn nvStripThink;')();

test('وسم مقفول: التفكير بيتشال والإجابة بتفضل', () => {
  assert.equal(strip('<think>أفكر في السؤال</think>الساعة ٩ بالليل.'), 'الساعة ٩ بالليل.');
});

test('وسم مفتوح وبعده نهاية دور: الإجابة بتفضل مش بتضيع', () => {
  const raw = '<think>لازم أحسب الوقت الحالي الأول\nثم أرد<|im_end|>\nالساعة ٩ بالليل.';
  const out = strip(raw);
  assert.match(out, /الساعة ٩ بالليل/);
  assert.ok(!/لازم أحسب/.test(out), 'التفكير ظهر في الرد');
});

test('وسم مفتوح وبعده سطر «الإجابة:»: الإجابة بتفضل', () => {
  const raw = '<think>المستخدم بيسأل عن الوقت\nمحتاج أقول الساعة\nالإجابة: الساعة ٩ بالليل.';
  const out = strip(raw);
  assert.match(out, /الساعة ٩ بالليل/);
  assert.ok(!/المستخدم بيسأل/.test(out), 'التفكير ظهر في الرد');
});

test('وسم مفتوح من غير أي علامة إجابة: بيفضل تفكير ويتشال (THINKONLY)', () => {
  const raw = '<think>أفكر في السؤال\nوبعدين هقرر أرد إزاي';
  assert.equal(strip(raw), '');
});

test('نص عادي من غير وسوم مايتلمسش', () => {
  assert.equal(strip('الساعة ٩ بالليل.'), 'الساعة ٩ بالليل.');
});

test('علامة إجابة مقطوعة في النص مايخدش معاها سطر التفكير', () => {
  const raw = '<think>خد بالك من <|im_end|> جوه الكلام\nالإجابة: تمام';
  const out = strip(raw);
  assert.match(out, /تمام/);
  assert.ok(!/خد بالك/.test(out), 'التفكير ظهر في الرد');
});
