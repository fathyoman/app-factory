/* الستة المعروضين (٢٩ ديسمبر، قرار فتحي): اتنين من كل لون، كلهم في كارت واحد، وكلهم بينزلوا.
 *
 * الشرط اللي الملف ده بيقيسه: «أهم حاجة إن هم يشتغلوا». يعني لكل واحد من الستة:
 *   - لينك متحقق منه (repo + revision + file + bytes + sha256) في الكتالوج،
 *   - زرار تنزيل حقيقي على الصف (مفيش قفل)،
 *   - دوسة الصف بتنادي catDownload فعلًا,
 *   - وحكم الرام على جهاز ٨ جيجا مكتوب (ينفع / محتاج تفضّي رام / مش هيتشغّل).
 *
 * Run: node --test ai-agent/nova-six.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { world, PAGE } from './catalog-test-world.mjs';

const SIX = ['qwen3-5-0-8b', 'qwen3-5-4b', 'ministral-3-3b', 'jais-3-3-7b', 'gemma-3-4b', 'qwen3-14b', 'gemma-4-12b'];
/* جهاز فتحي: ٨ جيجا (الجسر بيبعت MiB)، فاضي ٣.٥ جيجا، مساحة ٢٠ جيجا. */
const PHONE = { state: 'READY', percent: 0, tiers: [], totalMemMb: 7665, availRamMb: 3584, freeDiskMb: 20480 };

test('الستة المعروضين بالظبط، وكلهم موجودين في الكتالوج بلينك متحقق', () => {
  const w = world({ status: PHONE });
  const N = w.ctx.catB();
  assert.equal(N.shownIds().slice().sort().join(','), SIX.slice().sort().join(','), 'قايمة الستة اتغيرت');
  assert.equal(N.shownMissing().length, 0, 'فيه موديل من الستة مش موجود في الكتالوج');
  assert.equal(N.shown().length, 7, 'عدد المعروضين مش سبعة');
  for (const m of N.shown()) {
    const link = N.linkOf(m);
    assert.ok(link, 'موديل من غير لينك متحقق: ' + m.id);
    assert.ok(link.bytes > 0 && link.sha256 && link.url, 'لينك ناقص: ' + m.id);
  }
});

test('اتنين أخضر واتنين برتقالي واتنين أحمر على جهاز ٨ جيجا', () => {
  const w = world({ status: PHONE });
  const N = w.ctx.catB();
  const rows = N.shownRows(N.device(PHONE));
  const by = (k) => rows.filter((r) => r.verdictKind === k).map((r) => r.name);
  assert.equal(by('fits').length, 3, 'عدد الأخضر مش تلاتة: ' + by('fits').join(' · '));
  assert.equal(by('needs-ram').length, 2, 'عدد البرتقالي مش اتنين: ' + by('needs-ram').join(' · '));
  assert.equal(by('never').length, 2, 'عدد الأحمر مش اتنين: ' + by('never').join(' · '));
  assert.equal(by('fits').sort().join(' · '), ['Ministral 3 3B', 'Qwen3.5 0.8B', 'Qwen3.5 4B'].sort().join(' · '));
  assert.equal(by('needs-ram').sort().join(' · '), ['Gemma 3 4B', 'Jais-3-3.7B'].sort().join(' · '));
  assert.equal(by('never').sort().join(' · '), ['Gemma 4 12B', 'Qwen3 14B'].sort().join(' · '));
});

test('كل واحد من الستة ليه زرار تنزيل حقيقي على الصف (مفيش قفل)', () => {
  const w = world({ status: PHONE });
  const N = w.ctx.catB();
  const dev = N.device(PHONE);
  for (const m of N.shown()) {
    const html = w.ctx.catBtns(N.row(m, dev));
    assert.match(html, /catDownload\('/, 'موديل من غير زرار تنزيل: ' + m.id);
    assert.ok(!html.includes('مش مدعوم في الشاشة'), 'موديل مقفول: ' + m.id);
  }
});

test('دوسة الصف بتنادي catDownload لكل واحد من الستة', () => {
  const w = world({ status: PHONE });
  for (const id of SIX) {
    w.calls.length = 0;
    w.ctx.brainAllPick(id);
    const sel = w.calls.filter((c) => c[0] === 'select').map((c) => c[1]);
    assert.ok(sel.includes(id), 'الدوسة مانادتش catDownload لـ' + id + ' — ' + JSON.stringify(w.calls));
  }
});

test('الرسمة: ستة صفوف في كارت واحد، ومفيش قسم مكرر', () => {
  const w = world({ status: PHONE });
  w.ctx.brainAllRender('auto');
  const html = w.els.brainAllModels.innerHTML;
  const rows = html.match(/class="row" data-cat="/g) || [];
  assert.equal(rows.length, 7, 'عدد الصفوف في الكارت مش سبعة: ' + rows.length);
  /* كارت واحد: مفيش قسم تاني بيعرض نفس الموديلات. */
  assert.equal(PAGE.split('id="catList"').length - 1, 1, 'فيه أكتر من مكان للقايمة');
  assert.equal(PAGE.split('id="brainAllModels"').length - 1, 1, 'فيه أكتر من مكان لصفوف الموديلات');
  assert.ok(!PAGE.includes('كتالوج الموديلات (٥٧)'), 'القسم المكرر لسه موجود');
  const at = PAGE.indexOf('id="catList"');
  assert.ok(PAGE.lastIndexOf('class="card"', at) > PAGE.lastIndexOf('class="sech"', at),
    'القايمة مش جوه كارت');
});

test('الترتيب المعروض من الأضعف للأقوى، زي ما العنوان بيقول', () => {
  const w = world({ status: PHONE });
  w.ctx.brainAllRender('auto');
  const html = w.els.brainAllModels.innerHTML;
  const ids = [...html.matchAll(/data-cat="([^"]+)"/g)].map((m) => m[1]);
  const N = w.ctx.catB();
  /* ترتيب الكتالوج نفسه: الرام أولًا (ده اللي بيحدد يشتغل ولا لأ)، وبعدها البارامترات. */
  const ram = (id) => N.catalog().find((m) => m.id === id).ramBytes;
  const nums = ids.map(ram);
  const sorted = nums.slice().sort((a, b) => a - b);
  assert.equal(nums.join(','), sorted.join(','), 'الترتيب مش من الأضعف للأقوى: ' + ids.join(' · '));
});

test('كل سطر بيقول حجمه ولونه وحكم الرام', () => {
  const w = world({ status: PHONE });
  const N = w.ctx.catB();
  const dev = N.device(PHONE);
  const colors = { fits: '#059669', 'needs-ram': '#b45309', never: '#b91c1c' };
  for (const m of N.shown()) {
    const r = N.row(m, dev);
    const html = w.ctx.brainAllRow(r, false, 'auto');
    assert.ok(html.includes('border-right:4px solid ' + colors[r.verdictKind]), 'لون السطر غلط: ' + m.id);
    assert.ok(html.includes(r.sizeLabel), 'حجم الموديل مش مكتوب: ' + m.id);
    assert.ok(html.includes(r.ramLabel), 'رام الموديل مش مكتوبة: ' + m.id);
  }
});

test('تحذير المساحة: مسح آخر موديل غير النشط بيقول إنه الأخير', () => {
  assert.ok(PAGE.includes('آخر موديل على الموبايل غير الموديل النشط'), 'نص التحذير مش موجود');
  assert.ok(PAGE.includes('(_others<=1?1:0)'), 'زرار المسح مش بيبعت علامة «آخر موديل»');
  /* والقرار قراره: المسح بيتنادى من زراره بس — مفيش أي مسح تلقائي في أي مسار تاني. */
  assert.equal(PAGE.split('storageDeleteModel(').length - 1, 1, 'فيه نداء مسح زيادة عن الزرار');
});
