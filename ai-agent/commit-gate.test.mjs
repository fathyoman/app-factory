// The commit gate has to put the generated self-map in the commit it approves.
//
// 23 December: commit 35f6c47 passed this gate and turned CI red. The gate regenerated
// ai-agent/selfmap.json and SELF.md on disk and checked the fresh copies, but the commit took the
// stale copies that had been staged before the regeneration. The check was green and the commit was
// wrong, which is the worst shape a gate can have.
//
//   node --test ai-agent/commit-gate.test.mjs
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';

const gate = fs.readFileSync(new URL('../scripts/commit-if-green.sh', import.meta.url), 'utf8');

test('the gate stages the regenerated self-map before it checks and commits', () => {
  const gen = gate.indexOf('node scripts/gen-selfmap.mjs >/dev/null');
  const add = gate.indexOf('git add ai-agent/selfmap.json SELF.md');
  const check = gate.indexOf('gen-selfmap.mjs --check');
  const commit = gate.indexOf('git commit -m');
  assert.ok(gen > 0, 'the gate never regenerates the self-map');
  assert.ok(add > gen, 'the regenerated self-map is not staged, so the commit can carry the stale one');
  assert.ok(check > add, 'the check runs before the regenerated files are staged');
  assert.ok(commit > check, 'the commit is made before the check');
});

test('the gate still refuses to commit on a red suite', () => {
  assert.ok(gate.includes('exit 1'), 'a failing suite does not stop the commit');
  assert.ok(gate.includes('node --test'), 'the gate does not run the tests');
});
