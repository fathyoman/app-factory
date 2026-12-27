/* اختيار الموديل: بيتحفظ، والتنزيل بيروح للمختار، والسطر بيقول الحقيقة عن الرام.
 * التشغيل:  node ai-agent/brain-tier-honest.test.mjs
 *
 * اللي بيتأكد منه فعليًا: إن الصفحة بتحفظ الاختيار قبل ما تنادي setTier (عشان التحديث بعد 250 مللي
 * يقرا الجديد)، وإن الصف بيميّز تلات حالات رام مش حالة واحدة، وإن السطر بيقول «مش هيتشغّل» لما
 * المطلوب أكبر من رام الموبايل. اللي مابيتأكدش منه: إن الاختيار بيثبت على جهاز فتحي — ده محتاج جهاز.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');

let failed = 0;
const ok = (m) => console.log('PASS: ' + m);
const bad = (m) => { failed++; console.log('FAIL: ' + m); };

/* 1. the tap saves the choice before the bridge is asked, so the 250 ms refresh reads the new tier */
/* the whole function, not a fixed 400 characters: the tap handler got longer when it started
   saying why, and a slice that stops short would fail for the wrong reason */
const pickStart = PAGE.indexOf('function brainPick(');
const pick = PAGE.slice(pickStart, PAGE.indexOf('\nfunction ', pickStart + 1));
/* ٢٧ ديسمبر: الحفظ بقى من مكان واحد (nvBrainSetSel) — الشرط هو الترتيب مش اسم السطر. */
const saveAt = pick.indexOf("nvBrainSetSel(t)");
const callAt = pick.indexOf('b.setTier('); // the call itself: the guard above mentions the name too
if (saveAt >= 0 && callAt > saveAt) ok('brainPick saves the choice before it calls setTier');
else bad('brainPick calls setTier before saving the choice');

/* 2. three RAM verdicts, not one "slower" */
const row = PAGE.slice(PAGE.indexOf('function brainTierRow('), PAGE.indexOf('function brainRefresh('));
if (row.includes("v==='never'")) ok('the row knows a tier that cannot run on this phone');
else bad('the row still treats every RAM shortfall as "slower"');
if (row.includes("v==='short'")) ok('the row knows a tier that cannot run right now');
else bad('the row has no "not right now" case');
if (row.includes('مش هيتشغّل على الجهاز ده')) ok('the row says it in words');
else bad('the row does not say "not on this phone"');

/* 3. the line under the list says the same, for the chosen tier */
const refresh = PAGE.slice(PAGE.indexOf('function brainRefresh('), PAGE.indexOf('function brainDl('));
if (refresh.includes("j.ramVerdict==='never'") && refresh.includes('مش هيتشغّل على الجهاز ده'))
  ok('the note says the chosen tier will not run here');
else bad('the note still promises a slower answer for a tier the phone cannot hold');
if (!/هيشتغل، بس بيقرأ من المساحة/.test(refresh)) ok('the old "it will run, slower" promise is gone');
else bad('the old promise is still there');

process.exit(failed ? 1 : 0);
