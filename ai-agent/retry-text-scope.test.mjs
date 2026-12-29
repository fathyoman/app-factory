/* تست بنيوي حقيقي: النص اللي بيتحفظ للـ«حاول تاني» لازم يكون متغير مش دالة.
   عيب حقيقي كان بيحصل هنا: send() فيها var nvTurnPrompt='' وفي نفس الدالة تعريف
   function nvTurnPrompt(p){} جوه بلوك. في سلوپ مود (Annex B) التعريف بيكسب الاسم،
   فـnvFailedTurnFinalize كانت بتستلم كود الدالة (5856 حرف) بدل كلام فتحي، والـ«حاول تاني»
   كان بيعيد إرسال الكود للموديل. التست ده بيمنع رجوع نفس الغلطة. */
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

test('the text handed to the retry snapshot is a variable, never a function name', () => {
  const m = page.match(/nvFailedTurnFinalize\(([A-Za-z0-9_$]+),reply,nvTurnFailed/);
  assert.ok(m, 'مفيش نداء لـnvFailedTurnFinalize بالنص الأصلي');
  const name = m[1];
  const asFunction = new RegExp('function\\s+' + name + '\\s*\\(');
  assert.ok(!asFunction.test(page),
    'اسم المتغير ' + name + ' متعارض مع دالة في نفس الملف — النص الأصلي هيتمسح بكود الدالة');
});

test('no local text variable in send() shadows a function declared in the page', () => {
  const decl = page.match(/var turnGen=CHATGEN,([A-Za-z0-9_$]+)='';/);
  assert.ok(decl, 'مفيش تعريف لمتغير نص الدور');
  const name = decl[1];
  assert.ok(!new RegExp('function\\s+' + name + '\\s*\\(').test(page),
    'المتغير ' + name + ' بياخد اسم دالة موجودة');
  assert.ok(page.includes('window.__nvActiveUserText=' + name + ';'),
    'النص النشط مش متسجل من نفس المتغير');
});

test('the in-flight snapshot saves the user text, not a code blob', () => {
  assert.match(page, /nvFailedTurnSave\(window\.__nvActiveUserText,'in-flight'\)/);
  assert.ok(!/nvFailedTurnSave\(nvTurnPrompt[,)]/.test(page), 'بنحفظ الدالة نفسها');
});
