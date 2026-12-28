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

/* ===== الميزانية على اللي بيتبعت فعلًا، مش على الكتالوج =====
   السقف ٢٦ ألف كان على اللي بيتبعت في الدور. بعد توجيه الأدوات اللي بيتبعت بقى مجموعة صغيرة،
   فالسقف يفضل على اللي بيتبعت. الكتالوج كله بيسيب سلك إنذار برقم أعلى بكتير (٣٠ ألف): لو عدّاه
   يبقى فيه حاجة غلط كبيرة، مش أداة زيادة.

   واللي بيثبت إن التوجيه شغال: نفس اللي بيتحسب هنا هو اللي الصفحة بتبعته (nvToolRoute + الفلترة
   على TOOLS). لو التوجيه رجع الكتالوج كله، الرقم بيقفز فوق السقف والتست يفشل. */
const PER_TURN_BUDGET = 26000;
/* السلك ٣٠٠٠٠ كان تقدير مش قياس. الـ٩٦ أداة وصلوا ٢٩٩٥١، والهامش ٤٩ حرف يعني أي أداة جديدة
   تكسره. رفعناه لـ٣٢٠٠٠ عشان يفضل حارس على التمدد مش مانع للإضافات. السقف الحقيقي مش هنا —
   السقف الحقيقي إن المحلي بياخد الأدوات الموجّهة بس، والسحابي هو اللي بياخد الكتالوج كامل.
   (قرار الأب، ٢٦ ديسمبر ٨:٠٤ص.) */
const CATALOG_ALARM = 32000;

function routeBox() {
  const sliceTo = (from, openAt) => {
    const open = page[openAt];
    const close = open === '{' ? '}' : ']';
    let depth = 0;
    for (let i = openAt; i < page.length; i++) {
      if (page[i] === open) depth++;
      else if (page[i] === close) { depth--; if (depth === 0) return page.slice(from, i + 1); }
    }
    assert.fail('unclosed ' + open + ' at ' + openAt);
  };
  const fnSource = (name) => {
    const at = page.indexOf('function ' + name + '(');
    assert.ok(at > 0, name + ' is gone from the page');
    return sliceTo(at, page.indexOf('{', at));
  };
  const varArray = (name) => {
    const at = page.indexOf('var ' + name + '=');
    assert.ok(at > 0, name + ' is gone from the page');
    const br = page.indexOf('[', at);
    return sliceTo(br, br);
  };
  return new Function(
    'var NV_ROUTE_ALWAYS=' + varArray('NV_ROUTE_ALWAYS') + ';\n' +
    'var NV_ROUTE_CAP=' + (/var NV_ROUTE_CAP=(\d+);/.exec(page)[1]) + ';\n' +
    'var NV_ROUTE_GROUPS=' + varArray('NV_ROUTE_GROUPS') + ';\n' +
    'var NV_ROUTE_GENERAL=' + varArray('NV_ROUTE_GENERAL') + ';\n' +
    'var TOOLS=' + varArray('TOOLS') + ';\n' +
    'var window={};\n' +
    fnSource('nvRouteNorm') + '\n' + fnSource('nvRouteHit') + '\n' +
    fnSource('nvRoutePick') + '\n' + fnSource('nvToolRoute') + '\n' +
    'return {route:nvToolRoute,tools:TOOLS,cap:NV_ROUTE_CAP};'
  )();
}

/* طلبات بأسلوب فتحي + حالات ملهاش نية خالص، عشان الـfallback كمان يتقاس. */
const ROUTE_CASES = [
  'فكرني بعد ساعة', 'ابحث عن سعر الدولار', 'اتصل بماما', 'صور', 'اقرا كتاب',
  'عايز حاجة أعدّ بيها القهوة', 'الطقس النهارده', 'احسب ٢٥ × ٤', 'افتح يوتيوب',
  'إيه اللي حصل امبارح', 'نبهني للصلاة', 'اكتبلي ملاحظة', 'شغل أغنية',
  '', 'هه', 'ايه', 'طب والثاني؟', 'زرافة بنفسجية على القمر',
];

function routedDecls(route, tools, q) {
  const names = route(q, []).names;
  const decls = tools[0].function_declarations.filter((d) => names.indexOf(d.name) >= 0);
  return { names, size: JSON.stringify(decls).length };
}

test('the set that goes out every turn stays inside its budget', () => {
  const box = routeBox();
  const all = box.tools[0].function_declarations;
  const worst = { q: null, size: 0, n: 0 };
  for (const q of ROUTE_CASES) {
    const r = routedDecls(box.route, box.tools, q);
    if (r.size > worst.size) { worst.q = q; worst.size = r.size; worst.n = r.names.length; }
    assert.ok(r.names.length <= box.cap, '«' + q + '» بيبعت ' + r.names.length + ' أداة، فوق الحد ' + box.cap);
  }
  assert.ok(
    worst.size <= PER_TURN_BUDGET,
    'اللي بيتبعت في الدور وصل ' + worst.size + ' حرف على «' + worst.q + '» (' + worst.n + ' أداة)، فوق السقف ' + PER_TURN_BUDGET + ' — يا إما الأدوات كترت، يا إما التوجيه رجّع الكتالوج كله'
  );
  /* الحالة الصريحة: لو التوجيه رجع الكتالوج كله، التست لازم يفشل. بنقيس الفرق بنفسنا. */
  const everything = JSON.stringify(all).length;
  const none = routedDecls(box.route, box.tools, 'هه').names.length;
  assert.ok(none < all.length, 'التوجيه رجّع الكتالوج كله على مدخل مالوش نية (' + none + ' من ' + all.length + ')');
  assert.ok(everything > worst.size * 3, 'المجموعة المفلترة قريبة من الكتالوج كله — التوجيه مش بيفلتر');
});

test('the whole catalogue has an alarm wire, not a per-turn ceiling', () => {
  const size = block().length;
  const count = declarations().length;
  console.log('  الكتالوج: ' + count + ' أداة · ' + size + ' حرف (سلك الإنذار ' + CATALOG_ALARM + '، مش تكلفة دور)');
  assert.ok(
    size <= CATALOG_ALARM,
    'الكتالوج كله وصل ' + size + ' حرف، فوق سلك الإنذار ' + CATALOG_ALARM + '. ده **كتالوج مش تكلفة دور**: اللي بيتبعت في الدور هو المجموعة المفلترة اللي فوق. لو وصل هنا، فيه حاجة غلط كبيرة مش أداة زيادة.'
  );
});

test('the compact form exists and is what the tight paths use', () => {
  assert.match(page, /function oaiTools\(slim,names\)/, 'the slim tool builder is gone');
  /* Gemini بياخد تعريفات مفلترة بتوجيه الأدوات (nvToolDecls)، مش الـ٨١ كلهم. البلوك الكامل لسه
     بيتقاس فوق، والسطر هنا بيثبت إن اللي بيتبعت فعلا هو المفلتر. */
  assert.match(page, /tools:\(window\.__nvQuick&&!liveOn\?undefined:nvToolDecls\(msgs\)\)/, 'the Gemini tools line changed shape');
  assert.match(page, /function nvToolDecls\(msgs\)/, 'the routed declarations builder is gone');
  assert.match(page, /body\.tools=oaiTools\(p==='groq'\|\|p==='openrouter',nvToolRoute\(/, 'the OAI-compatible path no longer filters by the route');
});
