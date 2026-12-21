// ميزانية تعريفات الأدوات: إيه اللي بيتبعت للموديل في كل دور، وأد إيه.
//
// ٧٩ أداة بتتبعت بوصفها وبارامتراتها في كل دور على مسار Gemini، والبلوك كله ٢٣ ألف حرف تقريبًا.
// التست ده مش بيمنع النمو، بيمنعه إنه يحصل في صمت: الرقم معروف، والسقف مكتوب، وأي أداة جديدة
// بتزوده لازم حد يشوفه. والتست التاني بيتأكد إن كل أداة ليها وصف، عشان أي تقصير للتعريفات بعد كده
// ما يخفاش أداة من غير شرح.
//
// التشغيل: node --test ai-agent/tool-budget.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function block() {
  const at = page.indexOf('var TOOLS=[{function_declarations:[');
  assert.ok(at > 0, 'TOOLS is missing');
  const end = page.indexOf('\nvar ', at + 10);
  return page.slice(at, end);
}

/* نفس شكل النداء اللي التطبيق بيبعته: TOOLS[0].function_declarations */
function declarations() {
  const src = block().replace('var TOOLS=', 'return ');
  return new Function(src)()[0].function_declarations;
}

test('every declared tool has a name and a description a model can use', () => {
  const decls = declarations();
  assert.ok(decls.length >= 50, 'the tool list shrank unexpectedly: ' + decls.length);
  const bad = decls.filter((d) => !d.name || !d.description || String(d.description).trim().length < 10);
  assert.deepEqual(bad.map((d) => d.name || '(no name)'), [], 'tools without a usable description');
  const dupes = decls.map((d) => d.name).filter((n, i, a) => a.indexOf(n) !== i);
  assert.deepEqual(dupes, [], 'duplicate tool names');
});

test('the block that goes out every turn stays inside its budget', () => {
  /* السقف الحالي ٢٦ ألف حرف، والبلوك عنده ٢٣ ألف. الزيادة مش ممنوعة، بس لازم تبان هنا الأول
     وتتقرر، مش تتسلل في كوميت. */
  const BUDGET = 26000;
  const size = block().length;
  assert.ok(size <= BUDGET, 'the tool block grew to ' + size + ' chars, past the ' + BUDGET + ' budget');
});

test('the compact form exists and is what the tight paths use', () => {
  assert.match(page, /function oaiTools\(slim,names\)/, 'the slim tool builder is gone');
  /* Gemini بياخد تعريفات مفلترة بتوجيه الأدوات (nvToolDecls)، مش الـ٨١ كلهم. البلوك الكامل لسه
     بيتقاس فوق، والسطر هنا بيثبت إن اللي بيتبعت فعلا هو المفلتر. */
  assert.match(page, /tools:\(window\.__nvQuick&&!liveOn\?undefined:nvToolDecls\(msgs\)\)/, 'the Gemini tools line changed shape');
  assert.match(page, /function nvToolDecls\(msgs\)/, 'the routed declarations builder is gone');
  assert.match(page, /body\.tools=oaiTools\(p==='groq'\|\|p==='openrouter',nvToolRoute\(/, 'the OAI-compatible path no longer filters by the route');
});
