// «مش عندي أداة» وهي عندها — التست ده بيشغّل التوجيه نفسه وبيتأكد إن الأداة اللي الطلب محتاجها
// بتوصل للموديل فعلًا.
//
// فتحي شكا منها أكتر من مرة: سألها عن حاجة جوه التطبيق فردّت إن مفيش عندها أداة (المذكرات،
// التذكيرات، الكتب، فتح التطبيقات، الذاكرة، المهارات، الرسايل الصوتية، البحث في ملفات التطبيق).
// السبب المقاس: التوجيه كان بيختار مجموعة بكلمة عامة («اعمل» في مجموعة المشاريع) والأداة
// الصح (save_note) مش في المجموعة — فالموديل عمره ما شافها.
//
// التشغيل: node --test ai-agent/capabilities-honest.test.mjs
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import vm from 'node:vm';

const page = readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function fnSource(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at >= 0, name + ' مش موجودة');
  let i = page.indexOf('{', at);
  let d = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') d++;
    else if (page[i] === '}') {
      d--;
      if (d === 0) return page.slice(at, i + 1);
    }
  }
  throw new Error(name + ' مش مقفولة');
}

function varSource(name) {
  const at = page.indexOf('var ' + name + '=');
  assert.ok(at >= 0, name + ' مش موجودة');
  const end = page.indexOf(';', at);
  return page.slice(at, end + 1);
}

/* أدوات وهمية بأسماء حقيقية: التست مش محتاج الـ٨٩ كلهم، محتاج يتأكد إن اللي موجود بيوصل. */
const FAKE = ['save_note', 'list_notes', 'schedule_reminder', 'open_app', 'kb_search', 'study_doc',
  'selfmap', 'read_file', 'recall', 'send_whatsapp', 'capabilities', 'voice_note', 'play_music', 'health_log'];

function box() {
  const src = [
    varSource('NV_ROUTE_ALWAYS'),
    varSource('NV_ROUTE_CAP'),
    varSource('NV_ROUTE_MIN'),
    varSource('NV_ROUTE_GENERAL'),
    varSource('NV_ROUTE_GROUPS'),
    fnSource('nvRouteNorm'),
    fnSource('nvRouteHit'),
    fnSource('nvRoutePick'),
    fnSource('nvAllToolNames'),
    'var TOOLS=[{function_declarations:[' + FAKE.map((n) => "({name:'" + n + "'})").join(',') + ']}];',
    'function nvNotComposeName(n){return String(n||"").indexOf("comp_")!==0;}',
    fnSource('nvToolRoute'),
    '(function(){return {route:nvToolRoute,all:nvAllToolNames};})()',
  ].join('\n');
  /* آخر سطر لازم يكون تعبير: runInContext بيرجّع قيمة آخر تعبير. */
  const sb = { console, String, Number, Object, Math };
  vm.createContext(sb);
  return vm.runInContext(src, sb);
}

const ctx = box();
const names = (text) => ctx.route(text, []).names;

test('the four requests from the complaint call a real tool, not «مش عندي»', () => {
  assert.ok(names('اعمللي مذكرة').includes('save_note'), 'مذكرة → مفيش save_note: ' + names('اعمللي مذكرة'));
  assert.ok(names('فكرني بكرة').includes('schedule_reminder'), 'تذكير → مفيش schedule_reminder');
  assert.ok(names('افتح التطبيق الفلاني').includes('open_app'), 'فتح تطبيق → مفيش open_app');
  assert.ok(names('دوّر في كتبي').includes('kb_search'), 'بحث في الكتب → مفيش kb_search');
  assert.ok(names('دوّر في ملفات التطبيق').includes('selfmap'), 'ملفات التطبيق → مفيش selfmap');
});

test('the rest of the complaints too: voice notes, memory, skills', () => {
  assert.ok(names('ابعت رسالة صوتية').includes('voice_note'), 'رسالة صوتية → مفيش voice_note');
  assert.ok(names('احفظ ملاحظة').includes('save_note'), 'ملاحظة → مفيش save_note');
  assert.ok(names('فاكر عملنا ايه').includes('recall'), 'الذاكرة → مفيش recall');
  assert.ok(names('سجلت دوائي').includes('health_log'), 'الدوا → مفيش health_log');
});

test('an unclear request still gets the daily tools instead of a guessed group', () => {
  /* مش كل الـ٨٩ (السقف مقصود: طلب أكبر بيغلو الموديل)، لكن كل حاجة فتحي بيطلبها في الكلام
     اليومي لازم تكون في المجموعة العامة — مش خمسة بس. */
  const r = ctx.route('عامل ايه النهارده', []);
  assert.equal(r.weak, true, 'النية المش واضحة مش معروضة كواضحة');
  /* الرسايل الصوتية بتروح لمجموعتها بكلمتها («صوت») في النية الواضحة، فمش شرط في العامة. */
  for (const n of ['save_note', 'schedule_reminder', 'kb_search', 'open_app', 'selfmap', 'recall']) {
    assert.ok(r.names.includes(n), 'أداة يومية مش معروضة على نية مش واضحة: ' + n);
  }
  const cap = Number(/var NV_ROUTE_CAP=(\d+);/.exec(page)[1]);
  assert.ok(r.names.length <= cap, 'النية المش واضحة فوق السقف: ' + r.names.length);
});

test('capabilities is shown in every turn, so the model can find the rest', () => {
  for (const q of ['اعمللي مذكرة', 'عامل ايه النهارده', 'دوّر في كتبي', 'شغل يوتيوب']) {
    assert.ok(names(q).includes('capabilities'), 'capabilities مش معروضة في: ' + q);
  }
});

test('a clear intent keeps its own tools and is not truncated by the always-list', () => {
  const r = names('فكرني بكرة');
  for (const t of ['schedule_reminder', 'list_reminders', 'cancel_reminder', 'add_task', 'list_tasks', 'complete_task']) {
    assert.ok(r.includes(t), 'أداة تذكير اتقطعت بالسقف: ' + t);
  }
});

test('the prompt tells the model it has more tools, and how to be honest', () => {
  assert.match(page, /وفي أدوات تانية موجودة في التطبيق ومش معروضة في الطلب ده/, 'مفيش سطر بيقول إن فيه أدوات تانية');
  assert.match(page, /متقولش «مش عندي أداة»/, 'مفيش منع صريح لـ«مش عندي أداة»');
  assert.match(page, /نادي capabilities الأول/, 'مفيش طريق يعرف بيه الباقي');
  /* والصدق لما الأداة فعلًا مش موجودة: قايمة صريحة باللي مش موجود. */
  assert.match(page, /var CAP_MISSING=/, 'مفيش قايمة باللي مش موجود');
  assert.match(page, /مش موجود دلوقتي، ولو طلبها قول كده بصراحة وما تخترعش/, 'مفيش تعليم يقول الحقيقة');
});

test('the prompt is built from the tools actually sent in this turn', () => {
  assert.match(page, /tools:capBlock\(_nvRt\.names\)/, 'البرومبت مش مبني على أدوات الدور');
  assert.match(page, /var _nvRt=nvToolRoute\(/, 'التوجيه مش بيتنادى قبل البرومبت');
});
