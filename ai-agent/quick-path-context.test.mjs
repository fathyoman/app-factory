/* المسار السريع لازم يفضل عنده سياق (٢٤ ديسمبر).
 * فتحي: «مش عايزها ترد راضي جاهز، عايزها كل رسالة أبعتها لها تفكر فيها».
 * العيب: __nvQuick كان بيستبدل sys بالكامل، فالهوية والذاكرة وملخص اليوم وآخر
 * الأدوار بيتشالوا، والرد بيطلع من قالب. */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

test('المسار السريع مابيستبدلش الـsys', () => {
  assert.ok(!/if\(window\.__nvQuick&&!liveOn\)\{sys=\(identityTurn/.test(page),
    'لسه بيستبدل sys بالكامل');
  assert.match(page, /if\(window\.__nvQuick&&!liveOn\)\{sys\+='\\n\\n'/, 'مابقاش يضيف على sys');
});

test('تعليمات القِصَر لسه موجودة — السرعة ما اتشالتش', () => {
  assert.match(page, /رد بمصري بسيط وطبيعي، قصير ومباشر/);
});

test('ومكتوب إن الرد يتبني على اللي اتقال مش قالب', () => {
  assert.match(page, /وابنِه على اللي اتقال قبل كده مش على قالب/);
});

test('الذاكرة بتتحمل في المسار السريع', () => {
  assert.match(page, /if\(window\.__nvQuick&&!liveOn&&profile\)\{nvSendCarriesMemory=true;\}/);
});
