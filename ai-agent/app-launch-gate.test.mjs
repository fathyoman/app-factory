// One gate for opening apps. Every path — the agent, the direct commands, the router, the page
// bridge — goes through AppLaunchGate, and the rules are the user's own allow list plus the
// money ban. An empty list opens nothing.
//
// Run: node --test ai-agent/app-launch-gate.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const HERE = path.dirname(fileURLToPath(import.meta.url));
const src = (p) => fs.readFileSync(path.join(HERE, '..', p), 'utf8');
const gate = src('app/src/main/java/com/builder/htmlapp/engine/AppLaunchGate.kt');
const policy = src('app/src/main/java/com/builder/htmlapp/engine/AppPolicy.kt');
const ui = src('app/src/main/java/com/builder/htmlapp/NovaUiController.java');
const commands = src('app/src/main/java/com/builder/htmlapp/NovaCommands.java');
const activity = src('app/src/main/java/com/builder/htmlapp/MainActivity.java');
const router = src('app/src/main/java/com/builder/htmlapp/ArabicRouter.kt');

test('the gate reads the same list the control screen writes', () => {
  assert.ok(gate.includes('const val PREFS = "nova_policy"'), 'a different prefs file would see an empty list');
  assert.ok(gate.includes('const val KEY = "allowed"'), 'a different key would see an empty list');
  const control = src('app/src/main/java/com/builder/htmlapp/NovaControlActivity.java');
  assert.ok(control.includes('PREFS = "nova_policy"'), 'the control screen writes somewhere else');
  assert.ok(control.includes('getString("allowed"'), 'the control screen writes a different key');
});

test('the gate refuses everything when the list is empty, and money apps always', () => {
  assert.ok(gate.includes('candidates.filter { AppPolicy.isAllowed(allowed, it.pkg) }'), 'the pick ignores the allow list');
  assert.ok(gate.includes('if (!may(ctx, pkg)) return false'), 'launch does not check the list');
  assert.ok(policy.includes('fun isAllowed(allowed: Set<String>, pkg: String): Boolean = pkg in allowed && !isSensitive(pkg)'),
    'the money ban is not part of isAllowed any more');
});

test('no path opens an app without the gate', () => {
  for (const [name, text] of [['NovaUiController', ui], ['NovaCommands', commands], ['MainActivity', activity], ['ArabicRouter', router]]) {
    assert.ok(text.includes('AppLaunchGate'), name + ' does not use the gate');
  }
  assert.ok(!/startActivity\(li\)/.test(ui), 'NovaUiController still starts an intent itself');
  assert.ok(!commands.includes('ctx.startActivity(i);'), 'NovaCommands still starts an intent itself');
  assert.ok(!router.includes('getLaunchIntentForPackage(cmd.pkg)'), 'the router still resolves a launch intent itself');
  const now = activity.slice(activity.indexOf('private boolean openAppNow'), activity.indexOf('private boolean openAppNow') + 600);
  assert.ok(!now.includes('startActivity(i)'), 'the page bridge still starts an intent itself');
});

test('the page bridge says why it refused', () => {
  const now = activity.slice(activity.indexOf('private boolean openAppNow'), activity.indexOf('private boolean openAppNow') + 700);
  assert.ok(now.includes('AppLaunchGate'), 'the bridge bypasses the gate');
  assert.ok(now.includes('مش مسموح'), 'a refusal looks like a missing app');
});

test('picking by name never returns an app outside the list', () => {
  const pick = gate.slice(gate.indexOf('fun pick('), gate.indexOf('fun launch('));
  assert.ok(pick.includes('candidates.filter { AppPolicy.isAllowed(allowed, it.pkg) }'), 'the filter is missing');
  assert.ok(pick.indexOf('isAllowed') < pick.indexOf('firstOrNull'), 'the match runs before the filter');
  assert.ok(pick.includes('if (q.isEmpty()) return null'), 'an empty name would open something');
});
