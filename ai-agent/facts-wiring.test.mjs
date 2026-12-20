// الحقائق: النموذج بيسجّلها لما فتحي يقولها، وبتتحقن في السياق، والقديمة بتتعلّم superseded.
//
// Run: node --test ai-agent/facts-wiring.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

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
  assert.ok(page.includes("(typeof nvFactsBlock==='function'?nvFactsBlock():'')+nvRecallBlock(last)"), 'the facts are not in the prompt, or come after the snippets');
});
