/* الرسمة مابتسألش الجسر ٥٦ مرة.
 *
 * ٢٨ ديسمبر (الأب، بعد فحص سلمى): الرسمة الكاملة كانت ١٥١ نداء catalogCheck متزامن —
 * ٥٦ من brainAllRender و٩٥ من catRefresh (catRowHtml + catBtns) — و٥١ ألف حرف JSON
 * بتعبر الجسر في الرسمة الواحدة. وأثناء التنزيل catPoll كان بيعيد الرسمة كل ثانية،
 * يعني ٥٦ نداء في الثانية.
 *
 * القاعدة اللي الملف ده بيقيسها بعدّاد حقيقي على الجسر:
 *   الرسمة الأولى = نداء واحد لكل صف قابل للتنزيل.
 *   أي رسمة بعدها = صفر.
 *   أثناء التنزيل = صفر (سطر التقدم بس).
 *
 * Run: node --test ai-agent/nova-cat-calls.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { world } from './catalog-test-world.mjs';

const checks = (calls) => calls.filter((c) => c[0] === 'check').length;

test('الرسمة الأولى: نداء واحد لكل صف قابل للتنزيل، مش ١٥١', () => {
  const w = world();
  w.ctx.brainAllRender('auto');
  const all = w.ctx.catB().rowsByStrength(w.ctx.catB().device({}));
  const want = all.filter((r) => {
    const m = w.ctx.catRaw(r.id);
    return w.ctx.catDesc(m) && !(m && m.download && m.download.mmproj);
  }).length;
  const first = checks(w.calls);
  assert.ok(first > 0, 'الرسمة ماسألتش الجسر أصلًا');
  assert.equal(first, want, 'عدد نداءات الحالة مش قد عدد الصفوف القابلة للتنزيل: ' + first + ' مقابل ' + want + ' من ' + all.length);
});

test('أي رسمة بعدها: صفر نداء على الجسر', () => {
  const w = world();
  w.ctx.brainAllRender('auto');
  const after = checks(w.calls);
  w.ctx.brainAllRender('auto');
  w.ctx.brainAllRender('auto');
  assert.equal(checks(w.calls), after, 'الرسمة التانية رجعت تسأل الجسر تاني');
});

test('أثناء التنزيل: صفر نداء، وسطر تقدم في الصف', () => {
  const w = world({ status: { state: 'DOWNLOADING', percent: 42, tiers: [] } });
  w.ctx.brainAllRender('auto');
  const before = checks(w.calls);
  w.ctx.nvCatPollProgress({ state: 'DOWNLOADING', percent: 42 });
  w.ctx.catPoll();
  assert.equal(checks(w.calls), before, 'الـpoll رجع يسأل الجسر عن الحالة');
});

test('الصف اللي مالوش ملف قابل للتنزيل مابيسألش الجسر', () => {
  const w = world();
  const vision = w.ctx.catB().rowsByStrength(w.ctx.catB().device({})).find((r) => {
    const m = w.ctx.catRaw(r.id);
    return m && m.download && m.download.mmproj;
  });
  assert.ok(vision, 'مفيش موديل صور في الكتالوج');
  const before = checks(w.calls);
  w.ctx.catRowHtml(vision);
  assert.equal(checks(w.calls), before, 'موديل الصور اتدفعله نداء حالة');
});

/* الهنج: النص بيظهر وهو بيتكتب في نفس فقاعة الرد، والفقاعة بتفضل هي الرد النهائي. */
test('الرد بيتكتب في الفقاعة وهو جاي، ومابيتكررش', async () => {
  const { PAGE: page2 } = await import('./catalog-test-world.mjs');
  const at = page2.indexOf('function offlineJob(');
  assert.ok(at > 0, 'offlineJob مش موجودة');
  const body = page2.slice(at, page2.indexOf('function abandonJob(', at));
  assert.match(body, /livePaint\(p\.partial\)/, 'النص الجزئي مابيوصلش للفقاعة');
  assert.match(body, /addMsg\('bot',''\)/, 'الفقاعة الحيّة مابتتعملش');
  assert.match(body, /liveDone\(\)/, 'الفقاعة الحيّة مابتتشالش بعد الرد النهائي');
  assert.match(body, /اتوقف/, 'الإلغاء مابيسيبش أثر في الفقاعة');
});
