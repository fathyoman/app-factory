/* Test: v164 — التذكير من غير إذن المنبه الدقيق مايتوعدش بميعاد مظبوط.
 * فتحي (٢٦ ديسمبر): «لما canScheduleExactAlarms() false، نوفا تقول للمستخدم إن التذكير تقريبي مش
 * دقيق، وتديه زرار واحد يفتح شاشة إذن المنبهات الدقيقة. ومتسيبش الحالة مخبّية.»
 * Run: node --test ai-agent/exact-alarm-note.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function grab(name) {
  const start = page.indexOf('function ' + name + '(');
  assert.ok(start > 0, name + ' مش موجودة');
  let depth = 0;
  for (let i = page.indexOf('{', start); i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(start, i + 1); }
  }
  throw new Error(name + ' مش مقفولة');
}

function world(state) {
  const sb = { console, String, Object, Number };
  sb.window = sb;
  sb.globalThis = sb;
  sb.exactState = () => state;
  vm.createContext(sb);
  vm.runInContext(grab('nvExactWarnLine') + '\nglobalThis.__x={warn:nvExactWarnLine};', sb);
  return sb.__x;
}

test('المنبه الدقيق مقفول: السطر بيقول «تقريبي» وبيوجّه لزرار الإذن', () => {
  const w = world('denied').warn();
  assert.match(w, /تقريبي/, 'مفيش كلمة تقريبي: ' + w);
  assert.match(w, /إذن المنبه الدقيق/, 'مفيش اسم الإذن: ' + w);
  assert.match(w, /اسمح بالمنبه الدقيق/, 'مفيش الزرار: ' + w);
});

test('الإذن ممنوح: مفيش تحذير (مش بنكدّر على الفاضي)', () => {
  assert.equal(world('granted').warn(), '');
  assert.equal(world('na').warn(), '');
});

test('التذكير بيرجّع السطر ده في نص نتيجته (الحالة مش مخبّية)', () => {
  const i = page.indexOf("if(name==='schedule_reminder')");
  assert.ok(i > 0, 'schedule_reminder مش موجودة');
  const body = page.slice(i, page.indexOf("if(name==='open_link'", i));
  assert.ok(body.includes('nvExactWarnLine()'), 'نتيجة schedule_reminder مابتضيفش التحذير');
});

test('الزرار موجود في الرسالة اللي فيها التحذير وبيفتح شاشة الإذن', () => {
  const i = page.indexOf('function msgActions(');
  const body = page.slice(i, i + 2500);
  assert.ok(/اسمح بالمنبه الدقيق/.test(body), 'الزرار مش موجود في الرسالة');
  assert.ok(/exactAsk\(\)/.test(body), 'الزرار مابيفتحش شاشة الإذن');
});
