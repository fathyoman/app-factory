// أداة جديدة بتدخل نظام الأدوات والخريطة والتوجيه لوحدها.
//
// التشغيل: node --test ai-agent/nova-forge-wiring.test.mjs
//
// اللي بيتأكد منه: الأداة اللي بتتصنع وقت التشغيل بتظهر في نفس جدول TOOLS اللي الموديل بيشوفه،
// وبتدخل التوجيه بالنية (وحد الـ١٢ ما بيزقهاش بره)، والكلام اللي معناه «اصنع أداة» بيفتح مجموعة
// make_tool، والخريطة المتولّدة فيها القوالب السبعة — و`gen-selfmap --check` (اللي البناء بيشغّله)
// بعدّي. ومسح أداة بيرجّع الجدول زي ما كان، والأدوات المدمجة ما بتتلمسش.
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const HERE = dirname(fileURLToPath(import.meta.url));
const ROOT = join(HERE, '..');
const PAGE = fs.readFileSync(join(HERE, 'index.html'), 'utf8');
const FORGE = fs.readFileSync(join(HERE, 'nova-forge.js'), 'utf8');

function slice(from, to) {
  const a = PAGE.indexOf(from);
  const b = PAGE.indexOf(to, a);
  assert.ok(a > 0, 'missing anchor: ' + from);
  assert.ok(b > a, 'missing end anchor: ' + to);
  return PAGE.slice(a, b + to.length);
}

/* الصفحة بتشغّل قطع الكود دي بالترتيب ده؛ التست بيشغّل نفس القطع في نفس الترتيب. */
function page() {
  const store = new Map();
  const ctx = vm.createContext({ console });
  ctx.window = ctx;
  ctx.localStorage = {
    getItem: (k) => (store.has(k) ? store.get(k) : null),
    setItem: (k, v) => store.set(k, String(v)),
    removeItem: (k) => store.delete(k)
  };
  ctx.__novaForgeStore = ctx.localStorage;
  ctx.document = { getElementById: () => null, createElement: () => ({ style: {}, appendChild() {} }), body: { appendChild() {} } };
  ctx.addEventListener = () => {};
  ctx.navOpen = () => {};
  ctx.navClose = () => {};
  ctx.addMsg = () => {};
  ctx.confirmCard = () => Promise.resolve(false);
  ctx.closeDrawer = () => {};

  vm.runInContext(FORGE + '\n;globalThis.NovaForge=NovaForge;', ctx);
  vm.runInContext(slice('var TOOLS=[{function_declarations:[', ']}];') + '\n;globalThis.TOOLS=TOOLS;', ctx);
  vm.runInContext(slice('var NV_ROUTE_ALWAYS=', 'window.nvToolCount=nvToolCount;'), ctx);
  const fs0 = PAGE.indexOf('/* ===== أدوات نوفا اللي بتصنعها بنفسها');
  const fs1 = PAGE.lastIndexOf('try{forgeSync();}catch(e){}') + 'try{forgeSync();}catch(e){}'.length;
  assert.ok(fs0 > 0 && fs1 > fs0, 'the forge block anchors moved');
  vm.runInContext(PAGE.slice(fs0, fs1), ctx);
  return ctx;
}

test('أداة جديدة بتدخل جدول الأدوات اللي الموديل بيشوفه', () => {
  const ctx = page();
  const before = ctx.nvToolCount();
  const made = ctx.NovaForge.create({ template: 'counter', description: 'اعملي عدّاد للقهوة', now: 11 });
  assert.ok(made.ok);
  ctx.forgeSync();
  assert.equal(ctx.nvToolCount(), before + 1, 'the tool did not reach the tool table');
  const decl = ctx.NovaForge.declName(made.tool);
  const names = ctx.TOOLS[0].function_declarations.map((d) => d.name);
  assert.ok(names.includes(decl), 'the new tool has no declaration: ' + decl);
  assert.ok(names.includes('make_tool') && names.includes('my_tools'), 'the built-in forge tools are missing');
  assert.ok(names.includes('send_whatsapp'), 'a built-in tool was dropped');
});

test('الأداة بتدخل التوجيه بالنية، وحد الـ١٢ ما بيزقهاش بره', () => {
  const ctx = page();
  const made = ctx.NovaForge.create({ template: 'counter', description: 'اعملي عدّاد للقهوة', now: 12 });
  ctx.forgeSync();
  const decl = ctx.NovaForge.declName(made.tool);

  const hit = ctx.nvToolRoute('هات أداة القهوة');
  assert.ok(hit.names.includes(decl), 'the tool is not routed for its own name: ' + hit.names.join(','));
  assert.ok(hit.names.length <= Number(/var NV_ROUTE_CAP=(\d+);/.exec(PAGE)[1]), 'the routing cap was broken: ' + hit.names.length);

  const decls = ctx.nvToolDecls([{ text: 'هات أداة القهوة' }])[0].function_declarations.map((d) => d.name);
  assert.ok(decls.includes(decl), 'the declaration is not sent with the request');

  const other = ctx.nvToolRoute('ابعت رسالة لماما');
  assert.ok(!other.names.includes(decl), 'the tool was routed for an unrelated sentence');

  const pick = ctx.nvRoutePick('اعملي أداة جديدة');
  assert.ok(pick.tools.includes('make_tool'), 'the make-tool sentence does not open the forge group');
  assert.ok(pick.tools.includes('my_tools'));
});

test('مسح أداة بيرجّع الجدول زي ما كان، والأدوات المدمجة ما بتتلمسش', () => {
  const ctx = page();
  const before = ctx.nvToolCount();
  const made = ctx.NovaForge.create({ template: 'checklist', description: 'اعملي قايمة مشتريات', now: 13 });
  ctx.forgeSync();
  assert.equal(ctx.nvToolCount(), before + 1);
  ctx.NovaForge.remove(made.tool.id);
  ctx.forgeSync();
  assert.equal(ctx.nvToolCount(), before, 'the declaration stayed after the tool was deleted');
  assert.ok(ctx.TOOLS[0].function_declarations.some((d) => d.name === 'send_whatsapp'));
  assert.equal(ctx.NovaForge.list().length, 0);
});

test('أداة محفوظة من فتحة سابقة بتتحمّل في الجدول أول ما الصفحة تقوم', () => {
  const store = new Map();
  const seed = vm.createContext({ console });
  seed.window = seed;
  seed.localStorage = { getItem: (k) => (store.has(k) ? store.get(k) : null), setItem: (k, v) => store.set(k, String(v)), removeItem: (k) => store.delete(k) };
  seed.__novaForgeStore = seed.localStorage;
  vm.runInContext(FORGE + '\n;globalThis.NovaForge=NovaForge;', seed);
  seed.NovaForge.create({ template: 'notes', description: 'اعملي دفتر', now: 14 });

  const ctx = page();
  ctx.localStorage.setItem('nova.forge.tools.v1', seed.localStorage.getItem('nova.forge.tools.v1'));
  // نفس الشيء اللي بيحصل عند فتح التطبيق: forgeSync بعد تحميل السجل
  const n = ctx.forgeSync();
  const names = ctx.TOOLS[0].function_declarations.map((d) => d.name);
  assert.ok(names.some((x) => x.indexOf('forge_notes_') === 0), 'a saved tool did not load into the table');
  assert.equal(n, names.length);
});

test('الخريطة المتولّدة فيها القوالب السبعة ومكان السجل، والبناء بيعّدّي', () => {
  const map = JSON.parse(fs.readFileSync(join(HERE, 'selfmap.json'), 'utf8'));
  assert.ok(map.customTools, 'the self-map has no customTools section');
  assert.equal(map.customTools.storage, 'nova.forge.tools.v1');
  assert.equal(map.customTools.state, 'nova.forge.state.v1');
  assert.equal(map.customTools.madeBy, 'نوفا');
  const ids = map.customTools.templates.map((t) => t.id).join(',');
  assert.equal(ids, 'counter,checklist,timer,calc,notes,tracker,reminder');
  assert.ok(map.customTools.templates.every((t) => t.label && t.for && t.where === 'ai-agent/nova-forge.js'));

  // الفحص اللي بيشتغل في البناء: الخريطة مطابقة للكود
  const out = execFileSync(process.execPath, [join(ROOT, 'scripts/gen-selfmap.mjs'), '--check'], { cwd: ROOT, encoding: 'utf8', stdio: 'pipe' });
  assert.match(out + '', /self-map ok/);
});

test('الصفحة موصّلة: الشات بينادي forge، والودجت مقفولة، ومفيش شبكة', () => {
  assert.ok(PAGE.includes('NovaForge.turn(_t,Date.now())'), 'the chat does not hand the turn to the forge');
  /* nvForgeMake بقت async (اقتراح قبل البناء بيسأل)، فالنداء لازم يستنى النتيجة. */
  assert.ok(PAGE.includes("if(name==='make_tool'){return nvToolOk(await nvForgeMake(args||{}));}"), 'make_tool has no handler');
  assert.ok(PAGE.includes('async function nvForgeMake('), 'make_tool handler is not async');
  assert.ok(PAGE.includes("if(name==='my_tools'){return nvToolOk(nvForgeMyTools(args||{}));}"), 'my_tools has no handler');
  assert.ok(PAGE.includes('id="forgePage"') && PAGE.includes('id="toolPage"'), 'the tools screens are missing');
  assert.ok(PAGE.includes('sandbox="allow-scripts"'), 'the tool frame is not sandboxed');
  assert.ok(FORGE.includes("default-src 'none'"), 'the tool pages have no network-blocking CSP');
  assert.ok(PAGE.includes('try{forgeSync();}catch(e){}'), 'the table is never synced at load');
  assert.ok(PAGE.includes("name:'make_tool'") && PAGE.includes("name:'my_tools'"), 'the tools are not declared to the model');
  // ما فيش شبكة في المسار: الملف ولا صفحة الأداة ما فيهمش عنوان بره
  assert.ok(!/https?:\/\//.test(FORGE), 'nova-forge.js carries a network URL');
});
