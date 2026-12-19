// «دوس على إرسال» is answered from the screen's own labels, and an unclear screen is shown, not guessed.
//
// Run: node --test ai-agent/nova-tap-by-text.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const here = new URL('.', import.meta.url);
const service = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/NovaAccessibilityService.java', here), 'utf8');
const main = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', here), 'utf8');

function body() {
  const i = service.indexOf('public synchronized String tapByText(String query)');
  assert.ok(i >= 0, 'there is no local pick');
  return service.slice(i, service.indexOf('\n    private static String jsonString', i));
}

test('the service reads the screen and asks the picker', () => {
  const b = body();
  assert.ok(b.includes('ButtonPick.INSTANCE.pick(cands'), 'the picker is not used');
  assert.ok(b.includes('awaitSettle(Settle.MAX_WAIT_MS)'), 'the screen is read while it is still moving');
  assert.ok(b.includes('new ButtonPick.Cand(pkg, label, n.isClickable())'), 'the labels are not read from the nodes');
});

test('a clear winner is pressed through the same path as any press', () => {
  assert.ok(body().includes('tap(hit.getIndex(), version)'), 'the pick does not go through tap (and so ignores guide mode)');
});

test('an unclear screen is shown to the person, not pressed', () => {
  const b = body();
  assert.ok(b.includes('ambiguous'), 'there is no answer for two close buttons');
  const tail = b.slice(b.indexOf('Pick.Ambiguous'));
  assert.ok(!tail.includes('tap('), 'an ambiguous pick is pressed anyway');
});

test('the page can ask for it', () => {
  assert.ok(main.includes('public String a11yTapByText(String query)'), 'the page has no way in');
  assert.ok(main.includes('svc.tapByText(query)'), 'the bridge does not call the service');
});
