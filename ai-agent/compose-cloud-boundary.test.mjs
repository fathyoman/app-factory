// الحد بين الأدوات المركّبة والسحابة. القدرة ١ محلية بالكامل: تعريف الأداة واسمها ونتيجتها
// مايطلعوش لأي مزوّد — ولا حتى إشارة إن القدرة موجودة.
// التست ده بيقفل التلات مسارات اللي بتبني قوايم الأدوات للسحابة (Gemini/OpenAI-compatible/Live)،
// وبيشغّل الفلتر نفسه على أسماء حقيقية.
//
// Run: node --test ai-agent/compose-cloud-boundary.test.mjs
import fs from 'node:fs';
import path from 'node:path';
import test from 'node:test';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = path.resolve(HERE, '..');
const page = fs.readFileSync(path.join(ROOT, 'ai-agent/index.html'), 'utf8');

function grab(name) {
  const start = page.indexOf('function ' + name + '(');
  assert.ok(start > 0, name + ' مش موجودة');
  let depth = 0;
  for (let i = page.indexOf('{', start); i < page.length; i++) {
    if (page[i] === '{') depth++;
    else if (page[i] === '}') { depth--; if (depth === 0) return page.slice(start, i + 1); }
  }
  throw new Error('مفيش قفل لـ' + name);
}

const notCompose = new Function(grab('nvNotComposeName') + '\nreturn nvNotComposeName;')();

test('أسماء نوفا المركّبة مابتعديش', () => {
  for (const n of ['comp_wird_streak', 'comp_x', 'define_tool', 'make_tool', 'my_tools']) {
    assert.equal(notCompose(n), false, n + ' عدّى للسحابة');
  }
});

test('الأدوات العادية بتعدي زي ما هي', () => {
  for (const n of ['now', 'calc', 'schedule_reminder', 'list_tasks', 'search_web']) {
    assert.equal(notCompose(n), true, n + ' اتمنع بالغلط');
  }
});

test('التلات مسارات كلهم بيستخدموا نفس الفلتر', () => {
  assert.match(page, /route\.names\.indexOf\(f\.name\)>=0&&nvNotComposeName\(f\.name\)/, 'nvToolDecls مش مفلتر');
  assert.match(page, /\(!names\|\|names\.indexOf\(f\.name\)>=0\)&&nvNotComposeName\(f\.name\)/, 'oaiTools مش مفلتر');
  assert.match(page, /GL_TOOLNAMES\.indexOf\(d\.name\)<0\|\|!nvNotComposeName\(d\.name\)/, 'glDecls مش مفلتر');
});

test('الموديول المحلي بيتحمّل في الصفحة، ومفيش أداة مركّبة في TOOLS', () => {
  assert.match(page, /<script src="nova-compose\.js"><\/script>/, 'nova-compose.js مش متحمّل');
  assert.ok(!/TOOLS\[0\]\.function_declarations\.push\([^)]*comp_/.test(page), 'فيه تسجيل مركّب في جدول السحابة');
  assert.ok(!/composeSync\s*\(/.test(page), 'فيه نداء مزامنة للسحابة');
});

test('define_tool مش موجود في أي قايمة أدوات سحابية', () => {
  assert.ok(!/function_declarations\s*=\s*\[[^\]]*define_tool/.test(page), 'define_tool دخل قايمة الأدوات');
  assert.ok(!/CAP_GROUPS[^\n]*define_tool/.test(page), 'define_tool دخل CAP_GROUPS');
});
