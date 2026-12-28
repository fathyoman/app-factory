/* تست شامل: كل أداة معلنة للموديل لازم تعلن نتيجتها — نجاح بنجاح، وفشل بفشل.
 * التشغيل:  node ai-agent/tool-result-declared-all.test.mjs
 *
 * اللي بيتأكد منه فعليًا:
 *   ١) كل أداة من الـTOOLS ليها فرع تنفيذ معروف (مكتوب هنا بالاسم لو مكانها موديول).
 *   ٢) كل return على المستوى الأعلى جوه الفرع بيعلن نتيجة (nvToolOk / nvToolFail / nvToolAsk /
 *      nvToolDegraded / nvToolNeutral / nvToolRes) — مفيش نص حر.
 *   ٣) أداة بتفشل فعلًا بترجّع nvToolFail: project_new بيتنادى مرتين بنفس الاسم، والتاني لازم يكون
 *      فشل معلن، مش نجاح ومش نص.
 *   ٤) أداة جديدة تتضاف للـTOOLS من غير إعلان → التست يقع.
 *
 * اللي مابيتأكدش منه: إن كل مسار فشل جوه كل أداة اتغطى — ده محتاج تشغيل على الجهاز. اللي هنا
 * بيمنع رجوع النمط: نص حر على المستوى الأعلى، وأداة جديدة من غير إعلان.
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');

let failed = 0;
const ok = m => console.log('PASS: ' + m);
const bad = m => { failed++; console.log('FAIL: ' + m); };

/* ---------- أسماء الأدوات المعلنة ---------- */
const tStart = PAGE.indexOf('var TOOLS=[{function_declarations:[');
if (tStart < 0) { console.log('FAIL: TOOLS مش في الصفحة'); process.exit(1); }
const tSeg = PAGE.slice(tStart, PAGE.indexOf('\n];', tStart));
const tools = [...tSeg.matchAll(/\{name:'([a-z0-9_]+)'/g)].map(m => m[1]);
if (tools.length < 50) { bad('عدد الأدوات المقروء غريب: ' + tools.length); }

/* ---------- الأدوات اللي تنفيذها في موديول منفصل (مش في سلسلة runToolInner) ----------
   كل اسم هنا لازم يكون له سبب: الأداة بتتنفذ في nova-*.js وبتلف نتيجتها هناك. */
const MODULE_HANDLED = {
  notify: 'nova-tasks.js',
  toast: 'nova-tasks.js',
  open_link: 'nova-tasks.js',
  share_text: 'nova-tasks.js',
  copy_text: 'nova-tasks.js',
  device_info: 'nova-tasks.js',
  send_whatsapp: 'nova-tasks.js',
  send_sms: 'nova-tasks.js',
  send_email: 'nova-tasks.js',
  open_app: 'nova-tasks.js',
  play_music: 'nova-tasks.js',
  stop_music: 'nova-tasks.js',
  project_status: 'index.html (فرع مشترك project_task/project_status/project_log)',
  kb_search: 'nova-knowledge.js',
  decision_search: 'nova-knowledge.js',
};

const DECLARED = ['nvToolOk(', 'nvToolFail(', 'nvToolAsk(', 'nvToolSent(', 'nvToolDegraded(', 'nvToolNeutral(', 'nvToolRes('];

function blockAfter(pos) {
  const b = PAGE.indexOf('{', pos);
  if (b < 0) return '';
  let depth = 0;
  for (let p = b; p < PAGE.length; p++) {
    const c = PAGE[p];
    if (c === '{') depth++;
    else if (c === '}') { depth--; if (depth === 0) return PAGE.slice(b, p + 1); }
  }
  return '';
}

/* بيرجّع تعبيرات الـreturn على المستوى الأعلى بس (مش جوه callbacks) */
function topReturns(block) {
  const out = [];
  let d = 0, q = 0;
  while (q < block.length) {
    const c = block[q];
    if (c === '{') d++;
    else if (c === '}') d--;
    else if (c === "'" || c === '"' || c === '`') {
      const qq = c; q++;
      while (q < block.length && block[q] !== qq) { if (block[q] === '\\') q++; q++; }
    } else if (d === 1 && block.startsWith('return', q) && (q === 0 || !/[A-Za-z0-9_$]/.test(block[q - 1]))) {
      let r0 = q + 6;
      while (r0 < block.length && (block[r0] === ' ' || block[r0] === '\t')) r0++;
      let dd = d, p = r0;
      while (p < block.length) {
        const ch = block[p];
        if (ch === "'" || ch === '"' || ch === '`') {
          const qq = ch; p++;
          while (p < block.length && block[p] !== qq) { if (block[p] === '\\') p++; p++; }
        } else if (ch === '{') dd++;
        else if (ch === '}') { dd--; if (dd < d) break; }
        else if (ch === ';' && dd === d) break;
        p++;
      }
      out.push(block.slice(r0, p));
      q = p;
    }
    q++;
  }
  return out;
}

/* ---------- ١+٢: كل أداة إما ليها فرع بيعّلن، أو مكتوبة هنا بالاسم ---------- */
const rawTools = [];
const unknownTools = [];
/* كل مكان بيتنفذ فيه اسم الأداة: الفرع المفرد، الفرع المركّب (a||b)، والفرع المشروط
   (name==='notify'&&Android.notify). من غير ده ١٥ أداة كانت بتتحسب «مش موجودة» وهي موجودة. */
function sitesFor(name) {
  const out = [];
  const re = /if\(\s*name===?'/g;
  let m;
  while ((m = re.exec(PAGE))) {
    const condEnd = PAGE.indexOf(')', m.index);
    const cond = PAGE.slice(m.index, condEnd < 0 ? m.index + 200 : condEnd);
    const names = [...cond.matchAll(/name===?'([a-z0-9_]+)'/g)].map(x => x[1]);
    if (names.includes(name)) out.push(m.index);
  }
  return out;
}

for (const name of tools) {
  const sites = sitesFor(name);
  if (!sites.length) {
    if (!MODULE_HANDLED[name]) unknownTools.push(name);
    continue;
  }
  const raw = [];
  for (const pos of sites) {
    const block = blockAfter(pos);
    for (const r of topReturns(block)) {
      if (!DECLARED.some(d => r.includes(d))) raw.push(r);
    }
  }
  if (raw.length) rawTools.push(name + ' → ' + raw[0].trim().slice(0, 70));
}
if (unknownTools.length) {
  bad('أدوات مالهاش فرع ولا مكتوبة في MODULE_HANDLED: ' + unknownTools.join(', '));
} else ok('كل أداة من ' + tools.length + ' ليها مكان تنفيذ معروف');

if (rawTools.length) {
  bad('أدوات بترجّع نص حر على المستوى الأعلى (' + rawTools.length + '):\n  ' + rawTools.join('\n  '));
} else ok('كل فرع أداة بيعلن نتيجته (مفيش نص حر على المستوى الأعلى)');

/* ---------- ٣: أداة بتفشل فعلًا بترجع nvToolFail ---------- */
const pn = PAGE.search(/if\(name==='project_new'\)/);
const pnBlock = pn >= 0 ? blockAfter(pn) : '';
if (!pnBlock) { bad('فرع project_new مش موجود'); }
else {
  const store = {};
  const sandbox = {
    console,
    nvNeedArg: (a, key, label) => (a && String(a[key] || '').trim() ? null : { ok: false, code: 'bad_args', text: 'محتاج ' + label }),
    nvToolOk: t => ({ ok: true, code: 'ok', text: String(t) }),
    nvToolFail: (c, t) => ({ ok: false, code: c || 'tool_error', text: String(t) }),
    L: k => JSON.parse(store[k] || '[]'),
    S: (k, v) => { store[k] = JSON.stringify(v); },
  };
  sandbox.window = sandbox;
  vm.createContext(sandbox);
  const call = vm.runInContext('(function(a){' + pnBlock.replace(/^\{/, '').replace(/\}$/, '') + '})', sandbox);
  const first = call({ name: 'مشروع تجريبي' });
  const second = call({ name: 'مشروع تجريبي' });
  const missing = call({});
  if (!first || first.ok !== true) bad('project_new: المشروع الجديد مش نجاح معلن (' + JSON.stringify(first && first.code) + ')');
  else ok('project_new: مشروع جديد → نجاح معلن');
  if (!second || second.ok !== false || !second.code) bad('project_new: الاسم المكرر رجع ' + JSON.stringify(second && second.code) + ' — لازم فشل معلن');
  else ok('project_new: اسم مكرر → فشل معلن (' + second.code + ')');
  if (!missing || missing.ok !== false || missing.code !== 'bad_args') bad('project_new: من غير اسم مش bad_args');
  else ok('project_new: من غير اسم → bad_args');
}

if (failed) { console.log('\n' + failed + ' FAILED'); process.exit(1); }
console.log('\nكل أدوات نوفا بتعلن نتيجتها، والفشل بيتعلن فشل');
