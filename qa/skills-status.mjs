/* What each tool actually does, read off its handler: a bridge call, a network call, or only local
 * storage and strings.
 *
 *   node qa/skills-status.mjs [out.md]
 *
 * This is a reading aid, not a verdict machine: it looks at the code path a tool's handler takes and
 * names the strongest thing it finds. A tool whose handler only returns text is the shape Fathy
 * called "simulation", and that is worth seeing in a list instead of discovering one at a time.
 */
import { readFileSync, writeFileSync } from 'node:fs';

const page = readFileSync('ai-agent/index.html', 'utf8');
const toolsAt = page.indexOf('var TOOLS=[{function_declarations:[');
const block = page.slice(toolsAt, page.indexOf('}]};', toolsAt));
const declared = [...block.matchAll(/\{name:'([a-z0-9_]+)',description:'((?:[^'\\]|\\.)*)'/g)]
  .map((m) => ({ name: m[1], desc: m[2] }));

/** The handler body for a tool: from its `if(name==='x'){` to the matching brace. */
function handler(name) {
  const at = page.indexOf("name==='" + name + "'");
  if (at < 0) { return ''; }
  const open = page.indexOf('{', at);
  if (open < 0) { return page.slice(at, at + 400); }
  let depth = 0;
  for (let i = open; i < page.length; i++) {
    if (page[i] === '{') { depth++; }
    else if (page[i] === '}') { depth--; if (depth === 0) { return page.slice(open, i + 1); } }
  }
  return page.slice(open, open + 400);
}

const rows = [];
for (const t of declared) {
  const body = handler(t.name);
  const bridges = [...body.matchAll(/Android\.([A-Za-z]+)/g)].map((m) => m[1]);
  const natives = [...body.matchAll(/(Native[A-Za-z]+)\.[A-Za-z]+/g)].map((m) => m[1]);
  const net = /fetch\(|XMLHttpRequest|gSpeak|nvResearch|WebSocket/.test(body);
  const store = /localStorage|lsSet|lsGet/.test(body);
  let kind;
  let how;
  if (bridges.length) { kind = 'جسر التطبيق'; how = 'Android.' + [...new Set(bridges)].slice(0, 3).join('/'); }
  else if (natives.length) { kind = 'جسر التطبيق'; how = [...new Set(natives)].slice(0, 3).join('/'); }
  else if (net) { kind = 'محتاجة نت'; how = 'fetch/مزود'; }
  else if (store) { kind = 'محلية'; how = 'تخزين على الجهاز'; }
  else {
    /* No bridge, no network, no storage: the handler may still delegate to a helper. Naming the
       helper is the honest answer -- "delegates to nvAdhan" is a lead, "nothing" is a wrong verdict. */
    const call = [...body.matchAll(/\b(nv[A-Za-z]+|[a-z][A-Za-z]{3,})\s*\(/g)]
      .map((m) => m[1])
      .filter((n) => ['if','for','while','switch','catch','return','function','Number','String','Math','JSON','parseInt','parseFloat'].indexOf(n) < 0);
    if (call.length) { kind = 'غير مباشر'; how = 'بيستدعي ' + [...new Set(call)].slice(0, 2).join('/'); }
    else { kind = 'مراجعة'; how = body.length < 40 ? 'سطر واحد' : 'مفيش نداء'; }
  }
  rows.push({ ...t, kind, how, len: body.length });
}

const order = { 'جسر التطبيق': 0, 'محتاجة نت': 1, 'محلية': 2, 'غير مباشر': 3, 'مراجعة': 4 };
rows.sort((a, b) => (order[a.kind] - order[b.kind]) || a.name.localeCompare(b.name));

let md = '# حالة تنفيذ كل أداة (مقروءة من الكود، 20 ديسمبر 2026)\n\n';
md += 'الطريقة: لكل أداة، اتقرأ جسم الـhandler بتاعها في ai-agent/index.html وتصنّف على أقوى حاجة فيها:\n';
md += 'نداء جسر أندرويد (Android.x أو Native*) ← «جسر التطبيق»؛ fetch/مزود ← «محتاجة نت»؛ تخزين محلي فقط ← «محلية»؛\n';
md += 'بيستدعي دالة مساعدة بدون أي نداء مباشر ← «غير مباشر» (دليل للمراجعة مش حكم)؛ مفيش أي نداء ← «مراجعة».\n';
md += 'التصنيف ده قراءة كود، مش اختبار على جهاز: «غير مباشر» معناه إن الحكم محتاج تتبع الدالة اللي بيستدعيها.\n\n';
md += '| الأداة | التصنيف | الدليل من الكود |\n|---|---|---|\n';
for (const r of rows) {
  md += `| ${r.name} | ${r.kind} | ${r.how} |\n`;
}
const counts = {};
for (const r of rows) { counts[r.kind] = (counts[r.kind] || 0) + 1; }
md += '\n**الإجمالي:** ' + Object.entries(counts).map(([k, v]) => k + ' ' + v).join(' · ') + ' — من ' + rows.length + ' أداة.\n';

const out = process.argv[2];
if (out) { writeFileSync(out, md); console.log('wrote ' + out); }
console.log(Object.entries(counts).map(([k, v]) => k + ': ' + v).join(', '));
for (const r of rows.filter((r) => r.kind === 'مراجعة').slice(0, 12)) { console.log('  review: ' + r.name + ' (' + r.how + ')'); }
