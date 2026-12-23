/* التحكم في الموبايل من الشات، مش من الإعدادات (فتحي، 229399288).
 *
 * «ليه أنا مطلبش منها في الشات وهي تعمل، ليه أخش في الإعدادات؟»
 * التست ده بيثبت إن الأداتين موجودتين، وإن الإقران بيتنفّذ فعليًا من الشات من غير سؤال،
 * وإن التبويب مابقاش الطريق الأساسي.
 *
 *   node ai-agent/chat-control.test.mjs
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import vm from 'node:vm';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');

let failures = 0;
const check = (c, m) => { if (c) { console.log('PASS: ' + m); } else { failures++; console.log('FAIL: ' + m); } };

function sliceFn(name) {
  const isAsync = page.indexOf('async function ' + name + '(') >= 0;
  const at = page.indexOf('function ' + name + '(');
  if (at < 0) { throw new Error('no function ' + name); }
  let i = page.indexOf('{', at);
  let depth = 0;
  for (; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { i++; break; } }
  }
  return (isAsync ? 'async ' : '') + page.slice(at, i);
}

/* ---- ١) الأداتين معلنتين للبرومبت ---- */
check(/name:'connect_phone'/.test(page), 'أداة connect_phone معلنة');
check(/name:'phone_control'/.test(page), 'أداة phone_control معلنة');
check(/'connect_phone','phone_control'/.test(page), 'والاتنين في مجموعة الموبايل في جدول الأدوات');
check(/connect_phone:'change',phone_control:'change'/.test(page), 'ومصنّفين change مش مجهولين');

/* ---- ٢) الإقران بيتنفّذ من الشات، والمراحل بتتقال ---- */
const fn = sliceFn('phoneConnectFromChat');
check(/pairOneTap\(\)/.test(fn), 'بينادي نفس إقران الشاشة (pairOneTap)');
check(/pairStatusJson\(\)/.test(fn), 'وبيقرا حالة الإقران مرحلة بمرحلة');
check(!/confirmCard\(/.test(fn), 'ومابيسألش قبل ما يقرن — الإقران بيترجع بالنسيان');
check(/الجسر مش في النسخة دي/.test(fn), 'ولو الجسر مش موجود بيقول كده بدل ما يفضل ساكت');

/* ---- ٣) الأداة بتشتغل فعلًا على جسر مستعار ---- */
const box = { console, Date, Promise, setTimeout, JSON, String };
vm.createContext(box);
const calls = [];
let polls = 0;
const android = {
  pairOneTap: () => { calls.push('pairOneTap'); return 'بدأت: بشوف التصحيح اللاسلكي'; },
  pairStatusJson: () => {
    polls++;
    return JSON.stringify(polls < 2
      ? { running: true, stage: 'بدور على البورت' }
      : { paired: true, connected: true, stage: 'اتوصل' });
  }
};
box.window = { Android: android };
box.Android = android;
vm.runInContext(sliceFn('phoneConnectFromChat'), box);
const out = await vm.runInContext('phoneConnectFromChat()', box);
check(/بدأت: بشوف التصحيح اللاسلكي/.test(out), 'الرد فيه أول مرحلة');
check(/بدور على البورت/.test(out), 'والمراحل اللي حصلت في النص');
check(/اتقرن واتوصل/.test(out), 'وبيقول لما يوصل');
check(calls.includes('pairOneTap'), 'والنداء حصل فعلًا مش اتحاكى');

/* ---- ٤) باقي التبويب له أدوات ---- */
const handler = page.slice(page.indexOf("if(name==='phone_control')"), page.indexOf("if(name==='phone_control')") + 1600);
['openDevSettings', 'openNotifAccess', 'labsRun', 'labsUndo', 'capStatus'].forEach((call) => {
  check(handler.includes(call), 'phone_control بيوصّل لـ' + call);
});

/* ---- ٥) القاعدة في البرومبت: نفّذ من الشات، والتبويب للطوارئ ---- */
const lead = sliceFn('personaLead');
check(/تتنفّذ من الشات بأداة/.test(lead), 'القاعدة بتقول التنفيذ من الشات');
check(/التبويب للعرض والطوارئ/.test(lead), 'والتبويب مش الطريق الأساسي');
check(/ماتقولش له «افتح الإعدادات»/.test(lead), 'وبتمنع إحالته للإعدادات');

console.log(failures ? 'FAILURES: ' + failures : 'كل التستات نجحت');
process.exit(failures ? 1 : 0);
