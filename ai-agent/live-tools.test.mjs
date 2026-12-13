/* تست أدوات المكالمة الصوتية الحية.
 * التشغيل:  node ai-agent/live-tools.test.mjs
 *
 * اللي بيتأكد منه فعليًا: إن كل اسم في قايمة أدوات المكالمة موجود فعلًا في جدول الأدوات، وإن القايمة
 * اتوسّعت مش فضلت أربعة، وإن الأدوات اللي مش مناسبة في مكالمة (طويلة أو بتفتح شاشة أو بتطلّع صوت)
 * بره القايمة، وإن الرفض بيقول السبب الحقيقي بدل «مش موجودة».
 * اللي مابيتأكدش منه: إن جوجل بترجع نداء الأداة في مكالمة حقيقية — ده محتاج مكالمة حقيقية.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');

let failed = 0;
const ok = m => console.log('PASS: ' + m);
const bad = m => { failed++; console.log('FAIL: ' + m); };
const eq = (a, b, m) => (a === b ? ok(m) : bad(m + ' (expected ' + JSON.stringify(b) + ', got ' + JSON.stringify(a) + ')'));

const li = PAGE.indexOf('var GL_TOOLNAMES=[');
const lj = PAGE.indexOf('];', li);
if (li < 0 || lj < 0) { bad('the live-call tool list is not in the page'); process.exit(1); }
const names = [...PAGE.slice(li, lj).matchAll(/'([a-z_0-9]+)'/g)].map(m => m[1]);

const ti = PAGE.indexOf('var TOOLS=[{function_declarations:[');
const tj = PAGE.indexOf(']}];', ti);
const declared = [...PAGE.slice(ti, tj).matchAll(/\{name:'([a-z_0-9]+)'/g)].map(m => m[1]);

/* ---------- 1) the list is real ---------- */
eq(names.length > 4, true, 'the live list is longer than the four it used to have (' + names.length + ' tools)');
{
  const missing = names.filter(n => !declared.includes(n));
  eq(missing.length, 0, 'every name in the live list exists in the tool table' + (missing.length ? ': ' + missing.join(',') : ''));
  eq(new Set(names).size, names.length, 'no name appears twice in the live list');
}

/* ---------- 2) what a call can carry is in, what it cannot is out ---------- */
{
  const shouldBeIn = ['play_music', 'open_app', 'now', 'calc', 'save_note', 'add_task', 'schedule_reminder', 'notify', 'flashlight', 'set_volume', 'adhan'];
  const gone = shouldBeIn.filter(n => !names.includes(n));
  eq(gone.length, 0, 'short actions that answer in a second are usable in a call' + (gone.length ? ': ' + gone.join(',') : ''));
}
{
  const tooHeavy = ['research', 'phone_task', 'build_app', 'voice_note', 'speak', 'read_file', 'create_file', 'send_whatsapp', 'backup_data', 'restore_data'];
  const wrong = tooHeavy.filter(n => names.includes(n));
  eq(wrong.length, 0, 'the long, screen-opening and audio-output tools stay out of a call' + (wrong.length ? ': ' + wrong.join(',') : ''));
}

/* ---------- 3) the refusal says the real reason ---------- */
{
  const ref = PAGE.slice(PAGE.indexOf('الأداة دي مش متاحة في المحادثة الصوتية'), PAGE.indexOf('الأداة دي مش متاحة في المحادثة الصوتية') + 260);
  eq(ref.indexOf('الشات') > 0, true, 'the refusal points him at the chat');
  eq(ref.indexOf('بتاخد وقت') > 0 || ref.indexOf('بتفتح شاشة') > 0 || ref.indexOf('بتطلّع صوت') > 0, true, 'the refusal names the reason a call cannot run it');
  eq(ref.indexOf('مش موجودة') > 0, true, 'and it tells the model not to claim the tool does not exist');
}

/* ---------- 4) the call path is the same shape as chat, not a second implementation ---------- */
{
  eq(PAGE.indexOf('function glDecls()') > 0, true, 'the call builds its declarations from the one tool table');
  eq(PAGE.indexOf('TOOLS[0].function_declarations.forEach') > 0, true, 'it reads the same declarations the chat sends');
  eq(PAGE.indexOf('function glTool(calls)') > 0, true, 'tool calls come back and are run through the one dispatcher');
  eq(PAGE.indexOf('await runTool(c.name,c.args||{})') > 0, true, 'every live call goes through runTool, so gates and steps still apply');
}

/* ---------- 5) the text prompt the model hears matches the list ---------- */
{
  const tn = PAGE.slice(PAGE.indexOf("var GL_TN='"), PAGE.indexOf("';", PAGE.indexOf("var GL_TN='")) + 2);
  const missing = names.filter(n => tn.indexOf(n) < 0);
  eq(missing.length, 0, 'the spoken prompt names every tool that is in the list' + (missing.length ? ': ' + missing.join(',') : ''));
}

console.log(failed ? ('\n' + failed + ' FAILED') : '\nALL PASS');
process.exit(failed ? 1 : 0);
