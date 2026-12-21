// الحقائق: النموذج بيسجّلها لما فتحي يقولها، وبتتحقن في السياق، والقديمة بتتعلّم superseded.
//
// Run: node --test ai-agent/facts-wiring.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import vm from 'node:vm';

const page = fs.readFileSync(new URL('./index.html', import.meta.url), 'utf8');

function fn(name) {
  const at = page.indexOf('function ' + name + '(');
  assert.ok(at > 0, name + ' is missing');
  let d = 0, i = page.indexOf('{', at);
  for (; i < page.length; i++) { if (page[i] === '{') d++; else if (page[i] === '}') { d--; if (!d) break; } }
  return page.slice(at, i + 1);
}

test('the tool exists and says it is only for what he stated', () => {
  assert.match(page, /name:'fact_add'/, 'fact_add is not declared');
  const decl = page.slice(page.indexOf("name:'fact_add'"), page.indexOf("name:'recall'"));
  assert.match(decl, /never for something you inferred/, 'the tool does not forbid inferred facts');
  assert.match(decl, /marks the old one as changed instead of deleting it/, 'the tool does not state the supersede rule');
});

test('without the local memory the answer says so instead of claiming it saved', () => {
  const body = page.slice(page.indexOf("if(name==='fact_add')"), page.indexOf("if(name==='list_notes')"));
  assert.match(body, /factAdd/, 'the handler does not call the bridge');
  assert.match(body, /مش في النسخة دي/, 'a missing bridge would still report success');
  assert.match(body, /ok:/, 'the handler does not read the bridge result');
});

test('the facts reach the context above the recalled snippets, and an absent bridge adds nothing', () => {
  const block = fn('nvFactsBlock');
  assert.match(block, /factActive/, 'the block does not read the facts');
  assert.match(block, /تغيّرش فيها/, 'the block does not tell the model to keep them as stated');
  assert.match(block, /catch\(e\)\{return '';\}/, 'a bridge failure would escape into the prompt');
  assert.ok(page.includes("(typeof nvFactsBlock==='function'?nvFactsBlock(last):'')+nvRecallBlock(last)"), 'the facts are not in the prompt, or come after the snippets');
});

test('the assembled prompt really carries the facts, and an empty memory adds nothing', () => {
  const { createContext, runInContext } = vm;
  function assemble(bridge) {
    const ctx = {
      console, JSON, String, Number,
      localStorage: { getItem: () => null, setItem() {} },
      NovaRecall: bridge
    };
    ctx.window = ctx;
    createContext(ctx);
    /* الملخص والمقاطع لهم بلوكاتهم؛ التست ده عن الحقائق بس. */
    runInContext(["function nvSummaryBlock(){return '';}", "function nvRecallBlock(){return '';}",
      "function nvRecallBridge(){return (window.NovaRecall&&typeof window.NovaRecall.add==='function')?window.NovaRecall:null;}",
      fn('nvFactsBlock'), fn('nvWithRecall'), 'window.__out = nvWithRecall;'].join('\n'), ctx);
    return ctx.__out('SYS', [{ role: 'user', text: 'سؤال' }]);
  }
  /* nvRecallBridge بيسأل عن add الأول: من غيره الجسر مش جسر. */
  const withFacts = assemble({
    add: () => true,
    factActive: () => JSON.stringify([{ k: 'pref:السرعة', v: '0.9 أهدى', i: 5, ts: 1 }]),
    search: () => '[]'
  });
  assert.match(withFacts, /حقائق قالها فتحي بنفسه/, 'the facts are not in the prompt');
  assert.match(withFacts, /0.9 أهدى/, 'the fact text is missing');
  assert.match(withFacts, /السرعة/, 'the fact key is missing');

  const empty = assemble({ add: () => true, factActive: () => '[]', search: () => '[]' });
  assert.equal(empty, 'SYS', 'an empty memory changed the prompt');

  const broken = assemble({ add: () => true, factActive: () => { throw new Error('boom'); }, search: () => '[]' });
  assert.equal(broken, 'SYS', 'a failing bridge leaked into the prompt');
});

test('the facts that answer this question come first, and an unrelated question still gets the newest', () => {
  const { createContext, runInContext } = vm;
  function block(text, facts) {
    const ctx = {
      console, JSON, String, Number,
      localStorage: { getItem: () => null, setItem() {} },
      NovaRecall: { add: () => true, factActive: () => JSON.stringify(facts) }
    };
    ctx.window = ctx;
    createContext(ctx);
    runInContext([
      "function nvRecallBridge(){return (window.NovaRecall&&typeof window.NovaRecall.add==='function')?window.NovaRecall:null;}",
      /var NV_MEM_STOP=\{[^}]*\};/.exec(page)[0], fn('nvMemNorm'), fn('nvMemTerms'),
      fn('nvFactsBlock'), 'window.__f = nvFactsBlock;'
    ].join('\n'), ctx);
    return ctx.__f(text);
  }
  const facts = [
    { k: 'pref:القهوة', v: 'من غير سكر', i: 5, ts: 3 },
    { k: 'pref:العربية', v: 'محتاجة كاوتش', i: 5, ts: 2 },
    { k: 'note:الشغل', v: 'تسليم يوم الخميس', i: 5, ts: 1 }
  ];
  const aboutCar = block('فاكر العربية محتاجة إيه؟', facts);
  const carLine = aboutCar.indexOf('محتاجة كاوتش');
  const coffeeLine = aboutCar.indexOf('من غير سكر');
  assert.ok(carLine > 0, 'the relevant fact is missing');
  assert.ok(coffeeLine < 0 || carLine < coffeeLine, 'the relevant fact is not first');

  const unrelated = block('حاجة مالهاش علاقة', facts);
  assert.match(unrelated, /من غير سكر/, 'an unrelated question should still get the newest facts');

  const many = block('', Array.from({ length: 20 }, (_, i) => ({ k: 'k' + i, v: 'قيمة ' + i, i: 5, ts: i })));
  assert.equal((many.match(/^- /gm) || []).length, 8, 'the block is not capped at eight facts');
});
