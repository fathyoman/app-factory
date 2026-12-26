/* Test: كل نداء جسر في الصفحة لازم يروح على الجسر اللي فيه الدالة فعلًا.
 *
 * ٢٦ ديسمبر: البوابة لقت ١٢ نداء مش لاقي دواله في 1360. الدوال موجودة، بس على جسر تاني:
 *   Android = MainActivity · NovaBridge = AccessApi · NovaBrain = NovaBrain
 * الدرس: النداء الحقيقي بيمرّ عبر متغيّر (`A.catalogSelect(js)`)، فتست بيدور على نص
 * `Android.NAME(` مابيمسكش العيب. القواعد هنا:
 *   ١) أي `X=window.BRIDGE` في دالة → كل `X.method(` في نفس الدالة لازم تكون على BRIDGE.
 *   ٢) أي `nvB('name').method(` → الاسم لازم يطابق method.
 *   ٣) أي نداء مباشر على اسم جسر (`Android.x(`, `NovaBrain.x(`) → x لازم تكون عليه.
 * وقايمة الجسور ودوالها بتتطلع من الكود النيتف (@JavascriptInterface + addJavascriptInterface)
 * مش مكتوبة بالإيد.
 *
 * Run: node --test ai-agent/bridge-names.test.mjs
 */
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync, readdirSync, statSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join, relative } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, '..');
const html = readFileSync(join(here, 'index.html'), 'utf8');
const nativeDir = join(root, 'app/src/main/java');

function walk(dir, out = []) {
  for (const name of readdirSync(dir)) {
    const p = join(dir, name);
    if (statSync(p).isDirectory()) { walk(p, out); } else if (/\.(java|kt)$/.test(name)) { out.push(p); }
  }
  return out;
}
const sources = new Map(walk(nativeDir).map((f) => [
  relative(nativeDir, f).replace(/\.(java|kt)$/, '').replace(/\//g, '.'), readFileSync(f, 'utf8')
]));

function bridgeMethods(code) {
  const out = new Set();
  const re = /@JavascriptInterface\b([\s\S]{0,300}?)\b(\w+)\s*\(/g;
  let m;
  while ((m = re.exec(code))) {
    if (!/\b(fun|public|protected)\b/.test(m[1])) { continue; }
    out.add(m[2]);
  }
  return out;
}

const mainSrc = sources.get('com.builder.htmlapp.MainActivity') || '';
const bridges = new Map();
const addBridge = (name, methods) => {
  if (!bridges.has(name)) { bridges.set(name, new Set()); }
  for (const x of methods) { bridges.get(name).add(x); }
};
addBridge('Android', bridgeMethods(mainSrc));
{
  const regRe = /addJavascriptInterface\(\s*(new\s+([\w.]+)\s*\(|(\w+))\s*,?\s*([\s\S]{0,400}?)"(\w+)"/g;
  let rm;
  while ((rm = regRe.exec(mainSrc))) {
    const [, , cls, varName, , jsName] = rm;
    let className = cls;
    if (!className && varName) {
      const decl = new RegExp('\\b' + varName + '\\s*=\\s*new\\s+([\\w.]+)\\s*\\(').exec(mainSrc);
      className = decl ? decl[1] : '';
    }
    if (!className) { continue; }
    const src = sources.get(className.replace(/^com\.builder\.htmlapp\./, 'com.builder.htmlapp.'));
    if (src) { addBridge(jsName, bridgeMethods(src)); }
  }
}
const ownersOf = (method) => [...bridges.entries()].filter(([, s]) => s.has(method)).map(([n]) => n);

/* حدود الدوال في الصفحة: من `function name(` لحد القوس اللي بيقفلها */
function fnRanges(code) {
  const out = [];
  const re = /function\s+(\w+)\s*\(/g;
  let m;
  while ((m = re.exec(code))) {
    let i = code.indexOf('{', m.index);
    let depth = 0;
    for (; i < code.length; i++) {
      if (code[i] === '{') { depth++; } else if (code[i] === '}') { depth--; if (depth === 0) { i++; break; } }
    }
    out.push({ name: m[1], start: m.index, end: i, body: code.slice(m.index, i) });
  }
  return out;
}

test('قايمة الجسور ودوالها مطلوعة من الكود النيتف مش مكتوبة بالإيد', () => {
  assert.ok(bridges.size >= 5, 'عدد الجسور قليل: ' + bridges.size);
  for (const n of ['Android', 'NovaBridge', 'NovaBrain']) {
    assert.ok(bridges.has(n) && bridges.get(n).size > 3, 'الجسر مش موجود أو فاضي: ' + n);
  }
  for (const m of ['catalogSelect', 'catalogCheck', 'catalogRam', 'catalogDelete']) {
    assert.deepEqual(ownersOf(m), ['NovaBrain'], m + ' المفروض على NovaBrain بس');
  }
  for (const m of ['appsJson', 'capabilitiesJson', 'labsRun', 'labsUndo', 'memoryCommand', 'openDevSettings', 'openNotifAccess']) {
    assert.deepEqual(ownersOf(m), ['NovaBridge'], m + ' المفروض على NovaBridge بس');
  }
  assert.ok(ownersOf('statusJson').includes('NovaBrain'), 'statusJson لازم تكون على NovaBrain');
});

test('أي X=window.BRIDGE: كل X.method( في نفس الدالة لازم تكون على BRIDGE', () => {
  const bad = [];
  for (const fn of fnRanges(html)) {
    const assign = /(\w+)\s*=\s*window\.(\w+)\s*\|\|\s*null/g;
    let a;
    while ((a = assign.exec(fn.body))) {
      const [, v, bridge] = a;
      if (!bridges.has(bridge)) { continue; }
      const callRe = new RegExp('\\b' + v + '\\s*\\.\\s*(\\w+)\\s*\\(', 'g');
      let c;
      while ((c = callRe.exec(fn.body))) {
        const method = c[1];
        if (method === 'call' || method === 'apply') { continue; }
        if (!bridges.get(bridge).has(method)) {
          bad.push(`${fn.name}: ${v}=window.${bridge} بينادي ${v}.${method} — الدالة على ${ownersOf(method).join('/') || 'مفيش جسر'}`);
        }
      }
    }
  }
  assert.deepEqual(bad, [], 'نداءات على جسر غلط:\n' + bad.join('\n'));
});

test("nvB('name').method( — الاسم لازم يطابق الدالة", () => {
  const bad = [];
  const re = /nvB\('(\w+)'\)\s*\.\s*(\w+)\s*\(/g;
  let m;
  while ((m = re.exec(html))) {
    if (m[1] !== m[2]) { bad.push(`nvB('${m[1]}').${m[2]}(`); }
  }
  assert.deepEqual(bad, [], 'أسماء مش مطابقة:\n' + bad.join('\n'));
});

test('النداء المباشر على اسم جسر: الدالة لازم تكون عليه', () => {
  const bad = [];
  for (const [name, methods] of bridges) {
    const re = new RegExp('\\b' + name + '\\s*\\.\\s*(\\w+)\\s*\\(', 'g');
    let m;
    while ((m = re.exec(html))) {
      if (methods.has(m[1])) { continue; }
      const owners = ownersOf(m[1]);
      if (!owners.length) { continue; }   /* مش دالة جسر أصلًا */
      bad.push(`${name}.${m[1]} — الدالة على ${owners.join('/')}`);
    }
  }
  assert.deepEqual(bad, [], 'نداءات مباشرة على الجسر الغلط:\n' + bad.join('\n'));
});
