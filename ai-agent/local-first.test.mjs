/* الرد المحلي: السؤال العادي بيروح للموديل المحلي الأول، ولو رجّع فاضي أو unknown السحابة بتكمّل.
 * اللي بيتأكد منه: الشروط دي في الصفحة فعلًا (ترتيب المحلي/السحابة والاحتياطي بعد فشل المزوّدين).
 * اللي مش بيتأكد منه: جودة رد الموديل نفسه — ده بيتقاس على جهاز.
 * ١ يناير: تستات الباني الطويل (nvLocalSys) اتشالت مع الدالة نفسها — مفيش حاجة بتناديها. */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';

const PAGE = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

test('المحلي بيبدأ الأول لما مفيش مفتاح سحابي', () => {
  /* الشرط اتغيّر بقرار من فتحي: المحلي-first للأوفلاين/مفيش-مفتاح بس. قبل كده كان بيبدأ على
     كل سؤال، فسؤال عادي مع مفتاح ونت قعد ٢٥+ ثانية على «بيفكر». */
  const at = PAGE.indexOf('if(!att&&!bookRefused&&reply===null&&window.NovaBrain&&NovaBrain.ready&&!nvCloudKeyReady()){');
  assert.ok(at > 0, 'شرط المحلي الأول مش مربوط بغياب المفتاح');
  const seg = PAGE.slice(at, at + 1200);
  assert.match(seg, /localAnswer\(lsys,text\)/, 'المحلي مش بيتنادى في المسار ده');
});

test('وفيه مفتاح: السحابة الأول، والمحلي بعدها', () => {
  const gate = PAGE.indexOf('!nvCloudKeyReady()');
  const cloud = PAGE.indexOf('nvAskProvider(', PAGE.indexOf('async function send(source){'));
  assert.ok(gate > 0 && cloud > 0);
  assert.ok(gate < cloud, 'بلوك المحلي لسه قبل السحابة في المسار');
  /* والاحتياطي المحلي لسه موجود بعد فشل المزوّدين. */
  const fallback = PAGE.indexOf("if(reply===null&&lastErr!=='__nvConsent'&&lastErr!=='__nvDeadline'&&!nvTurnAborted()&&!OFF.on&&window.NovaBrain){");
  assert.ok(fallback > cloud, 'مفيش احتياطي محلي بعد السحابة');
});

test('لو المحلي رجّع فاضي أو unknown، الرد بيفضل مفتوح للسحابة', () => {
  const at = PAGE.indexOf("if(_lr&&_lr.ok&&!_lr.unknown&&_lr.text){");
  assert.ok(at > 0);
  const seg = PAGE.slice(at, at + 700);
  assert.match(seg, /dbgBrain='local:/, 'مفيش تسجيل لسبب تخطّي المحلي');
  assert.ok(!/return;/.test(seg.slice(0, 200)), 'المسار بيقف عند فشل المحلي بدل ما يكمّل');
});
