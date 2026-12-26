/* Test: تقرير فحص الكود مايطلعش في الشات على كلام عادي.
 * ٢٦ ديسمبر (فتحي): «وفي الصفحة 9 اسم معرّف جوه بلوك ملفوف…» ظهر وسط الشات من غير ما يطلبه.
 * السبب: نمط التشغيل كان بيقبل «الاخطاء» و«اخر خطا» و«ايه الغلط».
 * Run: node --test ai-agent/code-report-chat.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const html = readFileSync(join(here, 'index.html'), 'utf8');

function grab(name) {
  const i = html.indexOf('function ' + name + '(');
  assert.ok(i > 0, 'مش موجود: ' + name);
  let j = html.indexOf('{', i);
  let depth = 0;
  for (; j < html.length; j++) {
    if (html[j] === '{') { depth++; } else if (html[j] === '}') { depth--; if (depth === 0) { j++; break; } }
  }
  return html.slice(i, j);
}
const box = { DG: { add() {} }, console };
vm.createContext(box);
vm.runInContext(grab('nvProjNorm') + '\n' + grab('nvCodeLine') + '\n' + grab('nvCodeCmd') +
  '\n;globalThis.__c=nvCodeCmd;' +
  '\n;globalThis.NovaCode={reportLog:function(){return "تقرير";},find:function(){return [];}};', box);
const cmd = box.__c;

test('كلام عادي فيه «الغلط» أو «أخطاء» مايشغّلش فحص الكود', () => {
  for (const t of ['إيه الغلط في الرد ده؟', 'فيه أخطاء كتير النهاردة', 'آخر خطأ حصل إمتى؟', 'ده غلط', 'الأخطاء دي مضايقاني']) {
    assert.equal(cmd(t), null, 'شغّل الفحص على: ' + t);
  }
});

test('الطلب الصريح عن الكود أو السجل بيشغّله', () => {
  for (const t of ['افحص الكود', 'افحص السجل', 'إيه المشكلة في السجل؟', 'راجع الكود', 'في مشكلة في الكود']) {
    const r = cmd(t);
    assert.ok(r && r.action === 'log', 'مشغّلش على الطلب الصريح: ' + t);
  }
});

/* التقرير كله بقى في السجل: nvCodeCmd بيعدّي على nvCodeLine، وهي اللي بتسجّل في السجل
 * وترجّع سطر واحد قصير للشات. (التست القديم كان بيدوّر على DG.add جوّه nvCodeCmd نفسها.) */
test('التقرير بيتكتب في سجل التشخيص كل مرة', () => {
  assert.ok(grab('nvCodeCmd').includes('nvCodeLine('), 'nvCodeCmd مش بيمرّر على nvCodeLine');
  assert.ok(grab('nvCodeLine').includes("DG.add('code'"), 'التقرير مش بيتسجّل في السجل');
});
