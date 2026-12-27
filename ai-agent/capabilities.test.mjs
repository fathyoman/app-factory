/* تستات خريطة القدرات: مصدر واحد، وكل أداة ليها سطر، والبرومبت بيشيلها.
 * التشغيل:  node ai-agent/capabilities.test.mjs
 *
 * اللي بيتأكد منه فعليًا: إن قايمة الأدوات اللي الموديل بيشوفها (TOOLS) والخريطة اللي
 * البرومبت بيقولها له (CAP_GROUPS) ما اختلفوش، وإن البرومبت فعلا بيركّبها، وإن كل حاجة
 * مقفولة ليها شرط مكتوب، وإن أسماء معاملات بوابة الالتزام مطابقة للمخطط.
 * اللي مابيتأكدش منه: إن الموديل بيفهمها — ده محتاج جهاز ورد حقيقي.
 */
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');

let failed = 0;
const ok = m => console.log('PASS: ' + m);
const bad = m => { failed++; console.log('FAIL: ' + m); };

/* ---------- 1) the map block, evaluated the way the page runs it ---------- */
const A = '/* ===== خريطة القدرات =====';
const B = '/* ===== نهاية خريطة القدرات ===== */';
const i = PAGE.indexOf(A), j = PAGE.indexOf(B);
if (i < 0 || j < 0) { bad('the capability map block is not in the page'); process.exit(1); }
const BLOCK = PAGE.slice(i, j);

const store = new Map([
  ['geminiKey', 'AIzaLEAKCANARY1234567890'],
  ['ghPat', 'ghp_LEAKCANARY1234567890'],
]);
globalThis.window = globalThis;
globalThis.localStorage = {
  getItem: k => (store.has(k) ? store.get(k) : null),
  setItem: (k, v) => store.set(k, String(v)),
  removeItem: k => store.delete(k),
};
Object.defineProperty(globalThis, 'navigator', { value: { onLine: true }, configurable: true });
globalThis.personaName = () => 'نوفا';
globalThis.gkey = () => store.get('geminiKey');
globalThis.exactState = () => 'denied';
globalThis.OFF = { on: false };
globalThis.Android = { sufiPackStatus: () => JSON.stringify({ state: 'downloading', pct: 40 }) };
(0, eval)(BLOCK);

if (!Array.isArray(globalThis.CAP_GROUPS) || !globalThis.CAP_GROUPS.length) { bad('CAP_GROUPS is not an array'); process.exit(1); }

/* ---------- 2) the map and the declared tools must be the same set ---------- */
const toolsAt = PAGE.indexOf('var TOOLS=[{function_declarations:[');
const toolsEnd = PAGE.indexOf(']}];', toolsAt);
if (toolsAt < 0 || toolsEnd < 0) { bad('the TOOLS block is not in the page'); process.exit(1); }
const declared = [...PAGE.slice(toolsAt, toolsEnd).matchAll(/\{name:'([a-z_0-9]+)'/g)].map(m => m[1]);

const mapped = [];
globalThis.CAP_GROUPS.forEach(g => { if (!Array.isArray(g.tools) || !g.tools.length) { bad('a group has no tools: ' + g.t); } g.tools.forEach(t => mapped.push(t)); });
const dupes = mapped.filter((t, n) => mapped.indexOf(t) !== n);
if (dupes.length) { bad('a tool is listed twice in the map: ' + [...new Set(dupes)].join(', ')); } else { ok('every tool appears in exactly one group (' + mapped.length + ' tools)'); }

const missing = declared.filter(t => mapped.indexOf(t) < 0);
const phantom = mapped.filter(t => declared.indexOf(t) < 0);
if (missing.length) { bad('declared to the model but absent from the map: ' + missing.join(', ')); }
if (phantom.length) { bad('in the map but not a real tool: ' + phantom.join(', ')); }
if (!missing.length && !phantom.length) { ok('the map and the declared tools are the same ' + declared.length + ' tools'); }

/* ---------- 3) every group says what it is for, and conditions are stated ---------- */
const noUse = globalThis.CAP_GROUPS.filter(g => !String(g.u || '').trim());
if (noUse.length) { bad('a group does not say what it is for: ' + noUse.map(g => g.t).join(', ')); } else { ok('every group says what it is for'); }

const conditional = globalThis.CAP_GROUPS.filter(g => String(g.n || '').trim());
if (conditional.length < 5) { bad('expected the blocked capabilities to carry a condition'); } else { ok(conditional.length + ' groups carry their real condition'); }

/* ---------- 4) the prompt really carries identity, map and rules ---------- */
/* البرومبت بياخد الخريطة على قد الأدوات اللي الموديل شايفها في الطلب ده (توجيه الأدوات)، مش الـ٨١. */
/* التجميع بقى جوّه الدالة النقية nvTurnPrompt (شقّ 22 ديسمبر): البرومبت لسه بيحط الهوية والخريطة
   والقواعد والبروفايل بنفس الترتيب وبمسافة بينهم، بس القطع بتوصل كـp.identity/p.tools/p.rules/p.profile.
   المقارنة بالحرف بين القديم والجديد في nova-turn-prompt.test.mjs. */
if (PAGE.indexOf("p.identity+' '+p.tools+' '+p.rules+' '+p.profile") < 0) { bad('the system prompt does not compose the map'); } else { ok('the system prompt composes identity, map and rules'); }
if (PAGE.indexOf('function capBlock(only){') < 0) { bad('capBlock() lost its routed form'); } else { ok('capBlock() can be narrowed to the routed tools'); }
if (PAGE.indexOf("'وفي أدوات تانية موجودة في التطبيق ومش معروضة في الطلب ده ('") < 0) { bad('the narrowed map does not say other tools exist'); } else { ok('the narrowed map still says other tools exist'); }
if (PAGE.indexOf("'عندك أدوات كتير جوه التطبيق وعلى الموبايل") < 0) { bad('the old narrow tool list is still in the prompt'); } else { ok('the narrow tool list is gone from the prompt'); }
if (PAGE.indexOf('(إشعارات، نطق، تنبيهات مجدولة، فتح روابط، مشاركة ونسخ نصوص)') >= 0) { bad('the old parenthetical enumeration survived'); } else { ok('the old enumeration is gone'); }

const block = globalThis.capBlock();
if (globalThis.CAP_GROUPS.some(g => block.indexOf(g.t) < 0)) { bad('capBlock() skips a group'); } else { ok('capBlock() lists every group'); }
if (block.indexOf('capabilities') < 0) { bad('the prompt block never names the capabilities tool'); } else { ok('the prompt block names the capabilities tool'); }

/* the gaps are stated, not hidden, and they are not dressed up as tools */
if (!Array.isArray(globalThis.CAP_MISSING) || !globalThis.CAP_MISSING.length) { bad('CAP_MISSING is missing'); }
else if (globalThis.CAP_MISSING.some(g => !String(g.t || '').trim() || !String(g.say || '').trim())) { bad('a missing capability has no name or no alternative'); }
else { ok(globalThis.CAP_MISSING.length + ' missing capabilities are stated with their real alternative'); }
if (block.indexOf('مش موجود دلوقتي') < 0) { bad('capBlock() does not state what is missing'); } else { ok('capBlock() states what is missing'); }
if (block.indexOf('فويس نوت') < 0) { bad('the voice note is not described in the prompt'); } else { ok('the voice note is described in the prompt as a real capability'); }
if (block.indexOf('رسالة صوتية من كلامك') >= 0) { bad('the voice note is still listed as missing'); } else { ok('the voice note is no longer listed as missing'); }
const gapNames = globalThis.CAP_MISSING.map(g => g.t).join(' ');
const claimed = declared.filter(t => gapNames.indexOf(t) >= 0);
if (claimed.length) { bad('a stated gap is named like a real tool: ' + claimed.join(', ')); } else { ok('no stated gap is named like a real tool'); }

const ident = globalThis.capIdentity();
if (ident.indexOf('نوفا') < 0 || !/Gemini/.test(ident)) { bad('identity line does not name Nova and the brain: ' + ident); } else { ok('identity names Nova and the Gemini brain'); }

const rules = globalThis.capRules();
['مفيش أداة', 'مقفولة', 'الكتب بتتفتح', 'قبل ما تطلع للنت'].forEach(s => {
  if (rules.indexOf(s) < 0) { bad('the rules are missing: ' + s); } else { ok('rule present: ' + s); }
});

/* ---------- 4b) his own profile: verbatim, separate, and never above the honesty rule ---------- */
const pA = '/* ===== ملف فتحي =====', pB = '/* ===== نهاية ملف فتحي ===== */';
const pi = PAGE.indexOf(pA), pj = PAGE.indexOf(pB);
if (pi < 0 || pj < 0) { bad('the profile block is not in the page'); }
else {
  (0, eval)(PAGE.slice(pi, pj));
  const approved = [
    'فتحي محمد، مصري من طنطا.',
    'بيشتغل على أكتر من تطبيق في نفس الوقت: نوفا، والأوراد، وحاجات تانية.',
    'بيكره الكلام الكتير — الإجابة في سطرين. ولو قال إن حاجة مش موجودة وهي موجودة، الصح يقول له إنها موجودة ومقفولة وازاي تتفتح.',
    'بيفضّل حاجة شغالة على شرح جميل. لو فيه اختيار بين كلام وتنفيذ، ينفّذ.',
    'يتكلم مصري، ويرد عليه مصري.',
    'لو فيه تحديث، مرة واحدة وكل حاجة مع بعض.',
    'لما يطلب حاجة، يعملها الأول وبعدين يقول عمل إيه.',
    'مش بيحب الكلام الحلو الفاضي.',
  ];
  const missingLines = approved.filter(l => String(globalThis.PROFILE_FATHY || '').indexOf(l) < 0);
  if (missingLines.length) { bad('his approved words were edited: ' + missingLines.length + ' line(s) changed'); }
  else { ok('his profile is his own words, all 8 lines verbatim'); }
  const pb = globalThis.profileBlock();
  if (pb.indexOf('ما يسمحش') < 0 || pb.indexOf('ما تقولش إنك عملتها') < 0) { bad('the profile does not carry the honesty guard'); }
  else { ok('the profile carries the honesty guard'); }
  if (PAGE.indexOf("p.rules+' '+p.profile+' '+p.skills") < 0) { bad('the prompt does not compose the profile'); } else { ok('the prompt composes the profile'); }
  if (pj < PAGE.indexOf('/* ===== العامل اللي بيجيب المعلومة')) { ok('the profile block sits on its own, outside the capability map'); }
  else { bad('the profile block is not separate from the map'); }
}

/* ---------- 5) the status block reports switches, never key material ---------- */
const st = globalThis.capStatus();
if (/AIzaLEAKCANARY|ghp_LEAKCANARY/.test(st)) { bad('capStatus() printed a key value'); } else { ok('capStatus() reports presence, not key values'); }
if (st.indexOf('مفتاح جوجل: محفوظ') < 0) { bad('capStatus() did not see the saved key: ' + st); } else { ok('capStatus() sees the saved Gemini key as a boolean'); }
if (st.indexOf('مقفول') < 0) { bad('capStatus() did not report the closed exact-alarm switch'); } else { ok('capStatus() reports the closed exact-alarm switch'); }

/* ---------- 6) the tool is declared, handled, read-only and labelled ---------- */
if (declared.indexOf('capabilities') < 0) { bad('capabilities is not declared to the model'); } else { ok('capabilities is declared to the model'); }
/* ٢٧ ديسمبر: الهاندلر بقى بيرجّع غلاف صريح — الشرط إنه موجود، مش إن الـreturn عريان. */
if (PAGE.indexOf("if(name==='capabilities'){return nvToolOk(capText()") < 0) { bad('capabilities has no handler'); } else { ok('capabilities has a handler'); }
if (PAGE.indexOf('var NV_RO={capabilities:1,') < 0) { bad('capabilities is not marked read-only for parallel calls'); } else { ok('capabilities is read-only'); }
if (PAGE.indexOf("capabilities:'read',") < 0) { bad('capabilities is not classified read in the commit gate'); } else { ok('capabilities is a read in the commit gate'); }
if (PAGE.indexOf('capabilities:function(){') < 0) { bad('capabilities has no step label'); } else { ok('capabilities has a step label'); }
if (PAGE.indexOf("var DGSKILLNAMES=['capabilities'") < 0) { bad('the diagnostics harness has no capabilities row'); } else { ok('the diagnostics harness reports the map'); }

/* ---------- 7) the books gate is untouched ---------- */
if (PAGE.indexOf('var BOOKS_WORD=/كتاب(?![') < 0) { bad('the books trigger regex changed'); } else { ok('the books trigger is unchanged'); }

/* ---------- 8) the commit gate accepts the arguments the schema declares ---------- */
const gA = PAGE.indexOf('var GATECHECK={');
const gB = PAGE.indexOf('var GATELOG=[];', gA);
if (gA < 0 || gB < 0) { bad('the GATECHECK block is not in the page'); process.exit(1); }
const GATE = (0, eval)('(function(){' + PAGE.slice(gA, gB) + ' return GATECHECK;})()');
const cases = [
  ['send_whatsapp', { phone: '+201552229503', text: 'hi' }],
  ['send_sms', { number: '+201552229503', text: 'hi' }],
  ['set_volume', { percent: 40 }],
];
cases.forEach(([name, args]) => {
  if (!GATE[name]) { bad('no gate check for ' + name); return; }
  const why = GATE[name](args);
  if (why) { bad('the gate refuses schema-shaped args for ' + name + ': ' + why); } else { ok('gate accepts schema-shaped args for ' + name); }
});
const refuse = GATE.send_whatsapp({});
if (!refuse) { bad('the gate accepts an empty send_whatsapp'); } else { ok('the gate still refuses an empty message'); }

console.log(failed ? ('FAILURES: ' + failed) : 'ALL PASS');
process.exit(failed ? 1 : 0);
