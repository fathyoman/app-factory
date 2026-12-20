// كل جدول بيتعمل في التثبيت الجديد لازم يتعمل في الترقية كمان، وإلا اللي عنده النسخة القديمة
// مابيشوفوش أبدًا. ده أرخص اختبار بقاء ممكن: بيقارن اللي onCreate بيعمله باللي onUpgrade بيعمله.
//
// Run: node --test ai-agent/store-migrations.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const src = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/localbrain/SqliteMemoryStore.kt', import.meta.url), 'utf8');

function body(name) {
  const at = src.indexOf('override fun ' + name + '(');
  assert.ok(at > 0, name + ' is missing');
  let d = 0, i = src.indexOf('{', at);
  for (; i < src.length; i++) { if (src[i] === '{') d++; else if (src[i] === '}') { d--; if (!d) break; } }
  return src.slice(at, i + 1);
}

/* أسماء الثوابت اللي فيها SQL، وقيمتها. */
const consts = {};
for (const m of src.matchAll(/const val ([A-Z_]+) =\s*([\s\S]*?)(?=\n\s*const val |\n\s*\})/g)) {
  consts[m[1]] = m[2];
}

/* الجداول اللي بتتعمل من كود الدالة: بالثابت أو بنص مباشر. */
function tablesIn(fn) {
  const out = new Set();
  for (const m of fn.matchAll(/execSQL\(([A-Z_]+)\)/g)) {
    const sql = consts[m[1]] || '';
    const t = /CREATE (?:VIRTUAL )?TABLE IF NOT EXISTS (\w+)/.exec(sql);
    if (t) out.add(t[1]);
  }
  for (const m of fn.matchAll(/CREATE (?:VIRTUAL )?TABLE (?:IF NOT EXISTS )?(\w+)/g)) out.add(m[1]);
  return out;
}

/* جدول النسخة الأولى: أي قاعدة بتوصل لـonUpgrade عندها messages أصلًا، فمش محتاج يتعمل تاني. */
const BASE_TABLES = new Set(['messages']);

test('every table a fresh install gets is also created when an old install upgrades', () => {
  const fresh = tablesIn(body('onCreate'));
  const up = tablesIn(body('onUpgrade'));
  assert.ok(fresh.size >= 4, 'the table list did not parse: ' + [...fresh].join(', '));
  const missing = [...fresh].filter((t) => !up.has(t) && !BASE_TABLES.has(t));
  assert.deepEqual(missing, [], 'tables a fresh install has and an upgrade does not: ' + missing.join(', '));
});

test('the upgrade never drops the messages, days or facts tables', () => {
  const up = body('onUpgrade');
  const drops = [...up.matchAll(/DROP TABLE (?:IF EXISTS )?(\w+)/g)].map((m) => m[1]);
  assert.deepEqual(drops.filter((t) => ['messages', 'days', 'facts', 'links'].includes(t)), [], 'the upgrade drops user data: ' + drops.join(', '));
});

test('the version is at least as high as the last migration mentioned', () => {
  const v = Number(/(?:null, (\d+)\))/.exec(src)[1]);
  const mentioned = [...body('onUpgrade').matchAll(/(\d+) -> (\d+)/g)].map((m) => Number(m[2]));
  const top = mentioned.length ? Math.max(...mentioned) : v;
  assert.ok(v >= top, 'the database version is ' + v + ' but the upgrade describes ' + top);
});
