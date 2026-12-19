// «افتح يوتيوب والكاميرا» is two commands. The router splits it and runs both by the rules instead of
// paying for a model call on a word the rules already understand.
//
// Run: node --test ai-agent/nova-compound.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const here = new URL('.', import.meta.url);
const router = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/ArabicRouter.kt', here), 'utf8');
const splitter = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/engine/CompoundCommand.kt', here), 'utf8');

test('the router asks the splitter before it gives up', () => {
  const i = router.indexOf('if (parsed == null) {');
  assert.ok(i >= 0, 'the null branch is gone');
  const b = router.slice(i, i + 900);
  assert.ok(b.includes('CompoundCommand.parts(text)'), 'the compound sentence is not split');
  assert.ok(b.includes('ArabicParser.parse(it, appList(ctx)) != null'), 'the parts are not checked against the parser');
});

test('each part runs, and the answers are joined', () => {
  const i = router.indexOf('if (parts.size > 1)');
  assert.ok(i >= 0, 'the parts are never run');
  const b = router.slice(i, i + 700);
  assert.ok(b.includes('execute(ctx, one.cmd)'), 'a part is not executed');
  assert.ok(b.includes('replies.joinToString'), 'the answers are not joined');
});

test('a part that needs confirmation is not run silently', () => {
  const i = router.indexOf('if (parts.size > 1)');
  const b = router.slice(i, i + 700);
  assert.ok(b.includes('one.needsConfirm'), 'a call or a message would be sent without asking');
});

test('the splitter splits on the joining words and nothing else', () => {
  assert.ok(splitter.includes('" و"'), 'the waw joiner is missing');
  assert.ok(splitter.includes('" ثم "'), 'the then joiner is missing');
  assert.ok(splitter.includes('if (pieces.all { parses(it) }) pieces else listOf(whole)'),
    'a sentence with a waw in it would be treated as commands');
});
