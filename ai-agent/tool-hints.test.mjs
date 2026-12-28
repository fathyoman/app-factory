/* إشارة صريحة في الطلب لازم تضيف الأداة، مهما كانت النية.
 *
 * العيب اللي التست ده بيقفله: «اقرا persona.json» رجعت «read_file مش متاحة في الطلب ده»،
 * و«احفظ ملاحظة» رجعت نفس الرد على save_note، وopen_url قبل كده. السبب إن التوجيه بالنية
 * كان بيختار مجموعة النية بس، والأداة الواضحة من نص الطلب مكانتش بتتضاف.
 *
 *   node --test ai-agent/tool-hints.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const here = dirname(fileURLToPath(import.meta.url));
const page = readFileSync(join(here, 'index.html'), 'utf8');
const CAP = Number(/var NV_ROUTE_CAP=(\d+);/.exec(page)[1]);

function varArray(name) {
  const at = page.indexOf('var ' + name + '=');
  assert.ok(at >= 0, 'no var ' + name);
  const i = page.indexOf('=', at) + 1;
  const open = page[i];
  const close = open === '[' ? ']' : '}';
  let depth = 0;
  for (let j = i; j < page.length; j++) {
    if (page[j] === open) { depth++; }
    else if (page[j] === close) { depth--; if (depth === 0) { return page.slice(i, j + 1); } }
  }
  throw new Error('unbalanced ' + name);
}
function fn(from, to) {
  const a = page.indexOf('function ' + from + '(');
  const b = page.indexOf('function ' + to + '(');
  assert.ok(a >= 0 && b > a, 'no ' + from + '..' + to);
  return page.slice(a, b);
}

const route = new Function(
  'var NV_ROUTE_ALWAYS=' + varArray('NV_ROUTE_ALWAYS') + ';' +
  'var NV_ROUTE_CAP=' + CAP + ';' +
  'var NV_ROUTE_GROUPS=' + varArray('NV_ROUTE_GROUPS') + ';' +
  'var NV_ROUTE_GENERAL=' + varArray('NV_ROUTE_GENERAL') + ';' +
  'var TOOLS=' + varArray('TOOLS') + ';' +
  'var window={};\n' +
  fn('nvRouteNorm', 'nvRouteHit') + '\n' + fn('nvRouteHit', 'nvRoutePick') + '\n' +
  fn('nvRoutePick', 'nvToolRoute') + '\n' +
  fn('nvToolRoute', 'nvNotComposeName') + '\n' +
  'return {route:nvToolRoute, always:NV_ROUTE_ALWAYS};'
)();

test('أدوات الملفات أساسية في كل دور', () => {
  assert.ok(route.always.includes('read_file'), 'read_file مش في NV_ROUTE_ALWAYS');
  assert.ok(route.always.includes('create_file'), 'create_file مش في NV_ROUTE_ALWAYS');
});

test('نص الطلب اللي فيه أداة واضحة بيجيبها مهما كانت النية', () => {
  const cases = [
    ['اقرا persona.json', 'read_file'],
    ['اقرا الملف ده /sdcard/Download/x.txt', 'read_file'],
    ['read file app/src/main/index.kt', 'read_file'],
    ['افتح اللينك ده https://example.com/a', 'open_url'],
    ['احفظ ملاحظة إن الكهربا اتقفلت', 'save_note'],
    ['وريني ملاحظاتي', 'list_notes'],
    ['افتكر اللي قلتلك عليه امبارح', 'recall'],
    ['دوّر على الفيزا', 'search_web'],
    ['اكتب ملف فيه قايمة المشتريات', 'create_file'],
    ['اعمل ملف اسمه todo.md', 'create_file']
  ];
  for (const [q, want] of cases) {
    const r = route.route(q, []);
    assert.ok(r.names.includes(want), '«' + q + '» مش فيها ' + want + ' — القايمة: ' + r.names.join(','));
    assert.ok(r.names.length <= CAP, '«' + q + '» فوق السقف: ' + r.names.length);
  }
});

test('المسار النصي لوحده كفاية من غير كلمة اقرا', () => {
  assert.ok(route.route('شوف persona.json', []).names.includes('read_file'), 'اسم ملف من غير فعل ماجابش read_file');
  assert.ok(route.route('افتح https://x.dev', []).names.includes('open_url'), 'اللينك ماجابش open_url');
  const plain = route.route('ازيك عامل ايه', []).names;
  assert.ok(!plain.includes('open_url'), 'كلام عادي جاب open_url');
  assert.ok(!plain.includes('search_web'), 'كلام عادي جاب search_web');
});
