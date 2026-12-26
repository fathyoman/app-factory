// salma_search: المكتبة الكبيرة مش موجودة؟ المسار المشحون (١٩ كتاب) بياخد الدور، والرد بيقول مصدره.
//
// العيب (٢٤ ديسمبر، لقية سلمى، اتأكدت منها): `salma_search` كان بيرد `not_downloaded` على أي سؤال
// فيه كتاب، والمانيفست بتاعه `example.invalid` — يعني المكتبة الكبيرة مستحيل تنزل. وفيه ١٩ كتاب
// جوه الـAPK (`assets/sufi/manifest.txt`: books 19) بيتقروا من مسار تاني.
//
// التشغيل: node --test ai-agent/knowledge-shipped-fallback.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import test from 'node:test';

const src = readFileSync(new URL('./nova-knowledge.js', import.meta.url), 'utf8');

function load(opts) {
  const sb = {
    window: opts.window || {},
    console,
    JSON,
    String,
    Number,
    Object,
    Array,
    Math,
    Date,
    setTimeout,
    clearTimeout,
    localStorage: { getItem: () => null, setItem: () => {} },
  };
  sb.window.window = sb.window;
  vm.createContext(sb);
  vm.runInContext(src, sb);
  return sb;
}

/* ٢٦ ديسمبر (فتحي): «مش عايز ردود جاهزه». النص المشحون مابقاش بيرد بدل المكتبة: الأداة بتقول
   حالتها الحقيقية (المكتبة مش منزّلة)، والنص المشحون مابيتعرضش كرد. */
test('no shipped canned text answers in place of the library', () => {
  const asked = [];
  const sb = load({
    window: {
      NovaBrain: {
        askBooks: (q) => {
          asked.push(q);
          return JSON.stringify({ ok: true, inBooks: true, hits: [{ book: 'الفتوحات المكية', ord: 3, text: 'مقطع من الكتاب' }] });
        },
      },
    },
  });
  const out = sb.window.NovaKnowledgePage.tool({ query: 'الكتاب بيقول إيه في الذكر' });
  assert.equal(asked.length, 0, 'لسه بينادي المسار المشحون');
  assert.ok(!out.includes('الفتوحات المكية'), 'نص جاهز مشحون ظهر كرد');
  assert.ok(!out.includes('مكتبة التصوف المشحونة'), 'لسه بيقول مصدره المشحون');
});

test('an empty shipped answer falls back to the honest state text', () => {
  const sb = load({ window: { NovaBrain: { askBooks: () => JSON.stringify({ ok: true, inBooks: true, hits: [] }) } } });
  const out = sb.window.NovaKnowledgePage.tool({ query: 'الكتاب بيقول إيه في حاجة مش موجودة' });
  assert.ok(!out.includes('مكتبة التصوف المشحونة'), 'اخترع مصدر مش موجود');
});

test('no bridge at all still says the library is not here, not a fabricated quote', () => {
  const sb = load({ window: {} });
  const out = sb.window.NovaKnowledgePage.tool({ query: 'الكتاب بيقول إيه' });
  assert.ok(typeof out === 'string' && out.length > 0);
  assert.ok(!out.includes('«'), 'فيه اقتباس من غير مصدر');
});

test('a real library hit is still preferred over the shipped path', () => {
  const asked = [];
  const sb = load({
    window: {
      NovaKnowledge: {
        status: () => JSON.stringify({ ready: true, state: 'ready' }),
        search: () => JSON.stringify({ ok: true, hits: [{ title: 'كتاب المكتبة الكبيرة', ord: 0, text: 'نص', conf: 0.9 }] }),
      },
      NovaBrain: { askBooks: (q) => { asked.push(q); return JSON.stringify({ ok: true, hits: [{ book: 'x', text: 'y' }] }); } },
    },
  });
  const out = sb.window.NovaKnowledgePage.tool({ query: 'سؤال في الكتاب' });
  assert.equal(asked.length, 0, 'المسار المشحون اشتغل مع إن المكتبة موجودة');
  assert.ok(!out.includes('مكتبة التصوف المشحونة'));
});
