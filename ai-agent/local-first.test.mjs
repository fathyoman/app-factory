/* الرد المحلي: السؤال العادي بيروح للموديل المحلي الأول، والبرومبت بيشيل آخر ٣ أدوار كاملة وأسماء
 * الأدوات، ولو المحلي رجّع فاضي أو unknown السحابة بتكمّل.
 * اللي بيتأكد منه: الشروط دي في الصفحة فعلًا، والدالة اللي بتبني البرومبت بتضم السياق والأدوات.
 * اللي مش بيتأكد منه: جودة رد الموديل نفسه — ده بيتقاس على جهاز. */
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const PAGE = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function grab(marker) {
  const i = PAGE.indexOf(marker);
  assert.ok(i > 0, 'مش لاقي ' + marker);
  const j = PAGE.indexOf('\n}\n', i);
  assert.ok(j > i, 'الدالة مفتوحة من غير قفل: ' + marker);
  return PAGE.slice(i, j + 3);
}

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

test('البرومبت المحلي فيه آخر ٣ أدوار كاملة وأسماء الأدوات', () => {
  const fn = grab('function nvLocalSys(');
  assert.match(fn, /turns\.length<6/, 'مفيش حد ٣ أدوار كاملة');
  /* ٣١ ديسمبر: السؤال بقى يتبعت كامل (بسقف NV_ASK_CHARS) بدل ٢٠٠/٣٠٠ حرف، ورد نوفا فضل ٣٠٠. */
  assert.match(fn, /nvAskText\(m\.text\)/, 'السؤال لازم يتبعت كامل مش مقطوع');
  assert.match(fn, /nvModelText\(m\.text,300\)/, 'رد نوفا لازم يكون له حد ٣٠٠ حرف');
  assert.match(fn, /HIST\[i\]/, 'مفيش قراءة من سجل المحادثة');
  assert.match(fn, /فتحي|نوفا/, 'الأدوار مش موسومة بمين قالها');
  assert.match(fn, /function nvLocalSys\(base,names\)/, 'مفيش وسيط لقايمة أدوات الدور');
  assert.ok(!/window\.TOOLS/.test(fn), 'قايمة تانية من TOOLS جانب قايمة الدور');
  assert.match(fn, /tool/, 'مفيش تعليم للموديل إزاي يطلب أداة');
});

test('الدالة بتشتغل فعلًا وبتحط السياق والأدوات في نص واحد', () => {
  const ctx = vm.createContext({
    HIST: [
      { role: 'user', text: 'سؤالي الأول' },
      { role: 'model', text: 'ردي الأول' },
      { role: 'user', text: 'سؤالي التاني' },
      { role: 'model', text: 'ردي التاني' },
      { role: 'user', text: 'سؤالي التالت' },
      { role: 'model', text: 'ردي التالت' },
      { role: 'user', text: 'سؤالي الرابع' },
      { role: 'model', text: 'ردي الرابع' },
    ],
    TOOLS: [{ function_declarations: [{ name: 'now' }, { name: 'calc' }, { name: 'search_web' }] }],
  });
  ctx.window = ctx;
  /* nvLocalSys بقى بينادي nvIsUiText (فلتر نصوص الواجهة)، فلازم تتحمّل معاه في نفس السياق. */
  vm.runInContext('var NV_ASK_CHARS=2500,NV_ASK_SLOW=1200;\n' + grab('function nvIsUiText(') + '\n' +
    grab('function nvModelText(') + '\n' + grab('function nvAskNote(') + '\n' + grab('function nvAskText(') + '\n' +
    grab('function nvLocalSys('), ctx);
  const out = ctx.nvLocalSys('أنت نوفا.', ['now', 'calc', 'search_web']);
  assert.match(out, /^أنت نوفا\./);
  assert.match(out, /فتحي: سؤالي التاني/);
  assert.match(out, /نوفا: ردي التالت/);
  assert.match(out, /فتحي: سؤالي الرابع/);
  assert.match(out, /نوفا: ردي الرابع/);
  assert.ok(!/سؤالي الأول/.test(out), 'أكتر من ٣ أدوار: ' + out);
  assert.match(out, /now/);
  assert.match(out, /search_web/);
});
