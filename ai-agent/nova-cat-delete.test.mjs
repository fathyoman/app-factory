/* الحذف بيسأل الأول، ومابيسرقش اختيار المستخدم.
 *
 * ٢٨ ديسمبر (القايمة النهائية، عيب ١٣ و٥): دوسة واحدة على «احذف» كانت بتمسح ملف ٢+ جيجا
 * من غير تأكيد؛ والجسر بيحذف «المختار»، فالصفحة كانت بتعمل catalogSelect للموديل المطلوب
 * حذفه الأول — يعني حذف موديل جانبي بيسرق اختيار المستخدم.
 *
 * Run: node --test ai-agent/nova-cat-delete.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { world, fn } from './catalog-test-world.mjs';

/* الحذف بقى دالتين: catDelete بتسأل، وcatDeleteNow بتنفّذ. */
function screen(opts = {}) {
  const w = world(Object.assign({ check: { ok: true, installed: true, chosen: false, bytesOnDisk: 1 } }, opts));
  vm.runInContext(fn('catDelete'), w.ctx);
  vm.runInContext(fn('catDeleteNow'), w.ctx);
  w.ctx.confirmCard = (title, body) => {
    w.calls.push(['confirm', title, body]);
    return Promise.resolve(opts.agree !== false);
  };
  return w;
}

const deletes = (calls) => calls.filter((c) => c[0] === 'delete').length;
const tick = () => new Promise((r) => setTimeout(r, 0));

test('الحذف بيسأل الأول، والرفض مابيمسحش', async () => {
  const w = screen({ agree: false });
  w.ctx.catDelete('gemma-3-270m');
  await tick();
  assert.ok(w.calls.some((c) => c[0] === 'confirm'), 'مفيش تأكيد قبل الحذف');
  assert.equal(deletes(w.calls), 0, 'الحذف اتنفّذ مع إن المستخدم رفض');
});

test('الموافقة بتنفّذ الحذف', async () => {
  const w = screen({ agree: true });
  w.ctx.catDelete('gemma-3-270m');
  await tick();
  assert.equal(deletes(w.calls), 1, 'الحذف مانفّذش بعد الموافقة');
});

test('حذف موديل جانبي مايسرقش اختيار المستخدم', async () => {
  const chosen = 'cat:qwen3-5-0-8b';
  const w = screen({ agree: true, sel: chosen });
  w.ctx.catDelete('gemma-3-270m');
  await tick();
  assert.equal(w.store.aiBrainTier, chosen, 'اختيار المستخدم اتغيّر بحذف موديل تاني');
  const selects = w.calls.filter((c) => c[0] === 'select').map((c) => c[1]);
  assert.equal(selects[selects.length - 1], 'qwen3-5-0-8b', 'الاختيار مارجعش للجسر بعد الحذف');
});
