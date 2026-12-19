// Guide mode: Nova finds the control, marks it, and the person presses. Nothing is pressed by the app.
//
// Run: node --test ai-agent/nova-guide-mode.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const here = new URL('.', import.meta.url);
const service = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/NovaAccessibilityService.java', here), 'utf8');
const overlay = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/GuideOverlay.kt', here), 'utf8');
const main = fs.readFileSync(new URL('../app/src/main/java/com/builder/htmlapp/MainActivity.java', here), 'utf8');

test('the press asks the mode before it presses', () => {
  const i = service.indexOf('public synchronized boolean tap(int index, long version)');
  const b = service.slice(i, service.indexOf('\n    }', i));
  const ask = b.indexOf('GuideMode.presses(guide)');
  const click = b.indexOf('ACTION_CLICK');
  assert.ok(ask >= 0, 'the press never asks the mode');
  assert.ok(click > ask, 'the press happens before the mode is looked at');
  assert.ok(/if \(!GuideMode\.presses\(guide\)\) \{[\s\S]{0,400}return false;/.test(b),
    'guide mode would still press');
});

test('the mark is drawn around the control that was found', () => {
  assert.ok(service.includes('GuideOverlay.show(this, box, GuideMode.hint(guide, want.getText()))'),
    'the control is not marked');
  assert.ok(overlay.includes('TYPE_ACCESSIBILITY_OVERLAY'), 'the mark is not in an overlay this service may add');
  assert.ok(overlay.includes('FLAG_NOT_TOUCHABLE'), 'the mark would eat the person\'s own press');
});

test('the mode comes from settings, through the bridge', () => {
  assert.ok(main.includes('public void setGuideMode(String mode)'), 'the page cannot set the mode');
  assert.ok(main.includes('public String guideMode()'), 'the page cannot read the mode back');
  assert.ok(main.includes('putString("mode", m)'), 'the choice is not stored where the service reads it');
});
