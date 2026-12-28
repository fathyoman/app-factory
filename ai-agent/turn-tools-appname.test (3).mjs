/* تست قايمة أدوات الدور واسم التطبيق:
 *  - أداة أساسية (في NV_ROUTE_ALWAYS) ما تترفضش أبدًا.
 *  - القايمة اللي بتتعرض في رسالة الرفض هي نفسها اللي القرار اتاخد بيها.
 *  - «افتح يا عم» ما بتدوّرش على تطبيق، و«افتح يوتيوب» لسه بتشتغل.
 * التشغيل:  node --test ai-agent/turn-tools-appname.test.mjs
 */
import { readFileSync } from 'node:fs';
import vm from 'node:vm';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';
import test from 'node:test';
import assert from 'node:assert';

const here = dirname(fileURLToPath(import.meta.url));
const PAGE = readFileSync(join(here, 'index.html'), 'utf8');

function sliceBraced(startMarker) {
  const i = PAGE.indexOf(startMarker);
  if (i < 0) return '';
  let depth = 0, started = false;
  for (let p = PAGE.indexOf('{', i); p < PAGE.length; p++) {
    if (PAGE[p] === '{') { depth++; started = true; }
    else if (PAGE[p] === '}') { depth--; if (started && depth === 0) return PAGE.slice(i, p + 1); }
  }
  return '';
}

const tStart = PAGE.indexOf('var TOOLS=[{function_declarations:[');
const tEnd = PAGE.indexOf('\n];', tStart);
const TOOLS_SRC = PAGE.slice(tStart, tEnd + 3);
const alwaysLine = (PAGE.split('\n').filter(l => l.indexOf('var NV_ROUTE_ALWAYS=') === 0)[0] || '');
const constLine = (PAGE.split('\n').filter(l => l.indexOf('var NV_LOCAL_ONLY_TOOLS=') === 0)[0] || '');
const wrapStart = PAGE.indexOf('var NV_TOOL_CODES=');
const wrapEnd = PAGE.indexOf('function nvToolWire(');
const failSrc = sliceBraced('function nvToolFail(') + '\n' + sliceBraced('function nvToolRes(');
const guardSrc = failSrc + '\n' + PAGE.slice(wrapStart, wrapEnd) + '\n' + constLine + '\n' + sliceBraced('function nvKnownToolNames(){') + '\n' + sliceBraced('function nvToolNameGuard(name,opts){');
const fillerLine = (PAGE.split('\n').filter(l => l.indexOf('var NV_APN_FILLER=') === 0)[0] || '');
const addrLine = (PAGE.split('\n').filter(l => l.indexOf('var NV_APN_ADDR=') === 0)[0] || '');
const appSrc = fillerLine + '\n' + addrLine + '\n' + sliceBraced('function nvAppAskNeeded(txt){') + '\n' + sliceBraced('function nvAppName(txt){');

function sandboxOf(src) {
  const box = {};
  box.window = box;
  box.console = console;
  vm.createContext(box);
  vm.runInContext(src, box);
  return box;
}

test('الأساسيات في ALWAYS من غير ما تاكل سقف النية', () => {
  assert.ok(alwaysLine, 'NV_ROUTE_ALWAYS مش في الصفحة');
  const box = sandboxOf(alwaysLine + '\nthis.__a=NV_ROUTE_ALWAYS;');
  const always = box.__a;
  for (const n of ['capabilities', 'send_whatsapp', 'send_email', 'self_check', 'net_check', 'save_note', 'open_app', 'read_file']) {
    assert.ok(always.indexOf(n) >= 0, n + ' مش في NV_ROUTE_ALWAYS');
  }
  assert.ok(always.indexOf('list_notes') < 0, 'list_notes المفروض تتبع النية مش ALWAYS');
  assert.ok(always.indexOf('open_url') < 0, 'open_url المفروض تتضاف لما فيه رابط بس');
  assert.ok(always.length <= 12, 'NV_ROUTE_ALWAYS كبرت لـ' + always.length);
});

test('طلب فتح من غير اسم تطبيق بيتحوّل لسؤال', () => {
  const box = sandboxOf(appSrc + '\nthis.__ask=nvAppAskNeeded;');
  const ask = box.__ask;
  assert.strictEqual(ask('افتح يا عم'), true);
  assert.strictEqual(ask('افتح'), true);
  assert.strictEqual(ask('افتح بليز'), true);
  assert.strictEqual(ask('افتح يوتيوب'), false);
  assert.strictEqual(ask('افتح يا عم يوتيوب'), false);
});

test('أداة أساسية ما تترفضش حتى لو القايمة العامة اتغيّرت', () => {
  const box = sandboxOf(TOOLS_SRC + '\n' + guardSrc + '\nthis.__g={nvToolNameGuard};');
  box.__nvTurnAllowed = ['capabilities']; // القايمة العامة القديمة/المتغيّرة
  const r = box.__g.nvToolNameGuard('save_note', { fromModel: true, allowed: ['save_note', 'capabilities'] });
  assert.strictEqual(r, null, 'save_note اترفضت وهي في قايمة الدور');
});

test('رسالة الرفض بتعرض نفس القايمة اللي القرار اتاخد بيها', () => {
  const box = sandboxOf(TOOLS_SRC + '\n' + guardSrc + '\nthis.__g={nvToolNameGuard};');
  box.__nvTurnAllowed = ['open_url', 'save_note', 'capabilities']; // قايمة تانية خالص
  const allowed = ['capabilities', 'search_web'];
  const r = box.__g.nvToolNameGuard('open_url', { fromModel: true, allowed });
  assert.ok(r && r.ok === false && r.code === 'bad_args', 'المفروض ترفض');
  const listed = r.text.split('المتاح دلوقتي:')[1] || '';
  assert.strictEqual(listed.replace(/\.$/, '').trim(), allowed.join('، '), 'قايمة الرسالة مش هي قايمة القرار');
  assert.ok(listed.indexOf('save_note') < 0, 'الرسالة عرضت القايمة العامة القديمة');
});

test('من غير opts.allowed الحارس بيرجع للمتغير العام', () => {
  const box = sandboxOf(TOOLS_SRC + '\n' + guardSrc + '\nthis.__g={nvToolNameGuard};');
  box.__nvTurnAllowed = ['capabilities'];
  const r = box.__g.nvToolNameGuard('save_note', { fromModel: true });
  assert.ok(r && r.code === 'bad_args', 'المفروض ترفض من القايمة العامة');
});

test('كلام الحشو مش اسم تطبيق', () => {
  const box = sandboxOf(appSrc + '\nthis.__n=nvAppName;this.__ask=nvAppAskNeeded;');
  const n = box.__n;
  assert.strictEqual(n('افتح يا عم'), '', '«يا عم» اتعاملت كاسم تطبيق');
  assert.strictEqual(n('افتح يا باشا'), '');
  assert.strictEqual(n('افتح بليز'), '');
  assert.strictEqual(n('افتح لو سمحت'), '');
  assert.strictEqual(n('افتح من فضلك'), '');
  assert.strictEqual(n('افتح يلا'), '');
  assert.strictEqual(n('افتح بسرعة'), '');
});

test('اسم التطبيق الحقيقي لسه بيطلع', () => {
  const box = sandboxOf(appSrc + '\nthis.__n=nvAppName;this.__ask=nvAppAskNeeded;');
  const n = box.__n;
  assert.strictEqual(n('افتح يوتيوب'), 'يوتيوب');
  assert.strictEqual(n('افتح يوتيوب بليز'), 'يوتيوب');
  assert.strictEqual(n('افتح يا عم يوتيوب'), 'يوتيوب');
  assert.strictEqual(n('open whatsapp'), 'whatsapp');
  assert.strictEqual(n('ممكن تفتح كلرنوت؟'), 'كلرنوت');
});
