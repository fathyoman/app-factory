/* سلمى (٢٧ ديسمبر): مسار «مشاركة» كان بيرمي الـmime اللي أندرويد بيبعته، فسكرين شوت PNG جاي
 * بالمشاركة كان بيتسمّى image/jpeg. البايتات ما كانتش بتتغير — الاسم بس. والاتنين (المشاركة
 * والمنتقي) لازم يطلعوا نفس النوع لنفس الملف.
 * وكمان: الرد المرفوض ما ياخدش فقاعة نجاح، والفحص قبل الرسم وقبل الحفظ.
 * Run: node --test ai-agent/share-mime.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function grab(name) {
  const i = page.indexOf('function ' + name + '(');
  assert.ok(i > 0, name + ' مش موجودة');
  let d = 0;
  for (let j = page.indexOf('{', i); j < page.length; j++) {
    if (page[j] === '{') d++;
    else if (page[j] === '}') { d--; if (!d) return page.slice(i, j + 1); }
  }
  return '';
}

const meta = new Function('return (' + grab('nvAttachMeta') + ')')();

test('مشاركة PNG من برّه: النوع png والاسم png', () => {
  const m = meta('shared.png', 'image/png');
  assert.equal(m.mime, 'image/png');
  assert.ok(m.name.endsWith('.png'), 'الاسم لسه مش png: ' + m.name);
});

test('منتقي الملفات PNG: نفس النتيجة بالحرف', () => {
  const m = meta('shot.png', 'image/png');
  assert.equal(m.mime, 'image/png');
  assert.equal(m.name, 'shot.png');
});

test('صورة من غير اسم: الاسم يتبع النوع مش .jpg ثابت', () => {
  assert.ok(meta('', 'image/png').name.endsWith('.png'));
  assert.ok(meta('', 'image/jpeg').name.endsWith('.jpg'));
});

test('المسارين بيستخدموا نفس الدالة — مفيش نسخة تانية', () => {
  /* الـmime اللي أندرويد بعته بيفضل هو الاحتياطي، والبايتس بتحكم الأول (nvSniffMime). */
  assert.match(page, /pendingAttach=\{name:_am\.name,image:o\.image,mime:nvSniffMime\(o\.image,_am\.mime\)\}/, 'مسار المشاركة مش بياخد mime');
  assert.match(page, /pendingAttach=\{name:_am2\.name,image:data,mime:nvSniffMime\(data,_am2\.mime\)\}/, 'مسار المنتقي مش بياخد mime');
});

test('الرد المرفوض ما بياخدش فقاعة نجاح', () => {
  const line = new Function('return (' + grab('nvEmptyReplyLine') + ')')();
  assert.notEqual(line(), 'خلصت الخطوات.', 'لسه بيقول «خلصت الخطوات» على رد مرفوض');
  assert.doesNotMatch(page, /if\(!_final\)\{_final='خلصت الخطوات\.';\}/, 'لسه بيحوّل الرد الفاضي لنجاح');
});

test('الفحص قبل الرسم وقبل الحفظ', () => {
  const guard = 'if(nvTurnStale(turnGen,CHATGEN)){novaSetBusy(false);return;}';
  const iRender = page.indexOf('window.nvShapeRender(thinking,_final)');
  const iSave = page.indexOf("DB.add('model',reply)");
  const iGuard = page.lastIndexOf(guard, iRender);
  assert.ok(iRender > 0 && iSave > 0, 'مفيش رسم أو حفظ');
  assert.ok(iGuard > 0 && iGuard < iRender, 'الحارس مش قبل الرسم');
  const iGuard2 = page.lastIndexOf(guard, iSave);
  assert.ok(iGuard2 > 0 && iGuard2 < iSave, 'الحارس مش قبل الحفظ');
});
