#!/usr/bin/env node
/**
 * Tests for tools/agent-work/resume.mjs.
 *
 * Every case is a synthetic interruption: the record says a step was in flight,
 * the repository is in some state, and the checker has to decide without
 * repeating an effect. The three evidence outcomes (match / absent / conflict)
 * are run for a local effect and for an external one, on the same cycle.
 *
 *   node tools/agent-work/resume.test.mjs
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { createHash } from 'node:crypto';
import { mkdtempSync, writeFileSync, mkdirSync, rmSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join, dirname } from 'node:path';
import { execFileSync, spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { reconcile, validateActive, localEvidence } from './resume.mjs';

const HERE = dirname(fileURLToPath(import.meta.url));
const CLI = join(HERE, 'resume.mjs');

function sh(cwd, ...args) {
  return execFileSync('git', args, { cwd, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] });
}

/** A throwaway repo with one commit, and a directory beside it for ACTIVE.json. */
function fixture(t) {
  const root = mkdtempSync(join(tmpdir(), 'agent-work-'));
  const repo = join(root, 'repo');
  const rec = join(root, 'rec');
  mkdirSync(repo);
  mkdirSync(rec);
  sh(repo, 'init', '-q');
  sh(repo, 'config', 'user.email', 'test@example.invalid');
  sh(repo, 'config', 'user.name', 'test');
  writeFileSync(join(repo, 'seed.txt'), 'seed\n');
  sh(repo, 'add', '-A');
  sh(repo, 'commit', '-q', '-m', 'seed');
  sh(repo, 'checkout', '-q', '-b', 'work/test');
  const head = sh(repo, 'rev-parse', 'HEAD').trim();
  t.after(() => rmSync(root, { recursive: true, force: true }));
  const active = (over = {}) => ({
    schema: 1,
    task_id: 'task-1',
    goal: 'test the resume cycle',
    branch: 'work/test',
    baseline_commit: head,
    last_safe_commit: head,
    phase: 'phase-0',
    state: 'paused',
    updated_at: '2026-12-26T14:00:00Z',
    next_step: 'continue',
    changed_files: [],
    pending_effect: null,
    ...over,
  });
  const writeActive = (obj, name = 'ACTIVE.json') => {
    const p = join(rec, name);
    writeFileSync(p, JSON.stringify(obj, null, 2));
    return p;
  };
  return { root, repo, rec, head, active, writeActive };
}

const sha256 = (s) => createHash('sha256').update(s).digest('hex');

// ---------------------------------------------------------------- local effect

test('local effect: evidence matches -> done, never repeated', (t) => {
  const f = fixture(t);
  writeFileSync(join(f.repo, 'out.txt'), 'landed\n');
  const a = f.active({
    state: 'unknown',
    pending_effect: {
      operation_id: 'op-42',
      kind: 'local',
      target_ref: 'out.txt',
      expected: { sha256: sha256('landed\n') },
      started_at: '2026-12-26T13:59:00Z',
      reapply_safe: true,
      authorized: true,
    },
  });
  const r = reconcile(a, { repo: f.repo });
  assert.equal(r.verdict, 'done');
  assert.equal(r.exit, 0);
  assert.equal(r.operation_id, 'op-42');
});

test('local effect: absent + safe + authorized -> re-apply with the same operation id', (t) => {
  const f = fixture(t);
  const a = f.active({
    state: 'unknown',
    pending_effect: {
      operation_id: 'op-7',
      kind: 'local',
      target_ref: 'out.txt',
      expected: { sha256: sha256('never written\n') },
      started_at: '2026-12-26T13:59:00Z',
      reapply_safe: true,
      authorized: true,
    },
  });
  const r = reconcile(a, { repo: f.repo });
  assert.equal(r.verdict, 'reapply');
  assert.equal(r.operation_id, 'op-7');
});

test('local effect: absent and not authorized -> stop (safety is not permission)', (t) => {
  const f = fixture(t);
  const a = f.active({
    state: 'unknown',
    pending_effect: {
      operation_id: 'op-8',
      kind: 'local',
      target_ref: 'out.txt',
      expected: { sha256: sha256('x') },
      started_at: '2026-12-26T13:59:00Z',
      reapply_safe: true,
      authorized: false,
    },
  });
  const r = reconcile(a, { repo: f.repo });
  assert.equal(r.verdict, 'stop');
  assert.equal(r.exit, 2);
});

test('local effect: absent and not marked safe -> stop', (t) => {
  const f = fixture(t);
  const a = f.active({
    state: 'unknown',
    pending_effect: {
      operation_id: 'op-9',
      kind: 'local',
      target_ref: 'out.txt',
      expected: { sha256: sha256('x') },
      started_at: '2026-12-26T13:59:00Z',
      reapply_safe: false,
      authorized: true,
    },
  });
  assert.equal(reconcile(a, { repo: f.repo }).verdict, 'stop');
});

test('local effect: conflicting evidence -> stop without re-applying', (t) => {
  const f = fixture(t);
  writeFileSync(join(f.repo, 'out.txt'), 'something else\n');
  const a = f.active({
    state: 'unknown',
    pending_effect: {
      operation_id: 'op-10',
      kind: 'local',
      target_ref: 'out.txt',
      expected: { sha256: sha256('what we meant to write\n') },
      started_at: '2026-12-26T13:59:00Z',
      reapply_safe: true,
      authorized: true,
    },
  });
  const r = reconcile(a, { repo: f.repo });
  assert.equal(r.verdict, 'stop');
  assert.equal(r.exit, 2);
});

test('local effect: unreadable target -> cannot verify, not "absent"', (t) => {
  const f = fixture(t);
  mkdirSync(join(f.repo, 'out.txt'));
  const a = f.active({
    state: 'unknown',
    pending_effect: {
      operation_id: 'op-11',
      kind: 'local',
      target_ref: 'out.txt',
      expected: { sha256: sha256('x') },
      started_at: '2026-12-26T13:59:00Z',
      reapply_safe: true,
      authorized: true,
    },
  });
  const r = reconcile(a, { repo: f.repo });
  assert.equal(r.verdict, 'cannot-verify');
  assert.equal(r.exit, 3);
  assert.equal(localEvidence(join(f.repo, 'out.txt')).kind, 'unreadable');
});

// ------------------------------------------------------------- external effect

test('external effect: ref matches the recorded sha -> done', (t) => {
  const f = fixture(t);
  const a = f.active({
    state: 'unknown',
    pending_effect: {
      operation_id: 'op-ext-1',
      kind: 'external',
      target_ref: 'refs/heads/work/test',
      expected: { sha: f.head },
      started_at: '2026-12-26T13:59:00Z',
      reapply_safe: true,
      authorized: true,
    },
  });
  const r = reconcile(a, { repo: f.repo });
  assert.equal(r.verdict, 'done');
  assert.equal(r.operation_id, 'op-ext-1');
});

test('external effect: ref missing + safe + authorized -> re-apply with the same id', (t) => {
  const f = fixture(t);
  const a = f.active({
    state: 'unknown',
    pending_effect: {
      operation_id: 'op-ext-2',
      kind: 'external',
      target_ref: 'refs/heads/not-pushed-yet',
      expected: { sha: f.head },
      started_at: '2026-12-26T13:59:00Z',
      reapply_safe: true,
      authorized: true,
    },
  });
  const r = reconcile(a, { repo: f.repo });
  assert.equal(r.verdict, 'reapply');
  assert.equal(r.operation_id, 'op-ext-2');
});

test('external effect: ref points somewhere else -> stop', (t) => {
  const f = fixture(t);
  const a = f.active({
    state: 'unknown',
    pending_effect: {
      operation_id: 'op-ext-3',
      kind: 'external',
      target_ref: 'refs/heads/work/test',
      expected: { sha: '0123456789abcdef0123456789abcdef01234567' },
      started_at: '2026-12-26T13:59:00Z',
      reapply_safe: true,
      authorized: true,
    },
  });
  assert.equal(reconcile(a, { repo: f.repo }).verdict, 'stop');
});

// -------------------------------------------------------------- state handling

test('a missing required field fails closed', (t) => {
  const f = fixture(t);
  const a = f.active();
  delete a.goal;
  const problems = validateActive(a);
  assert.ok(problems.some((p) => p.includes('goal')));
  assert.equal(reconcile(a, { repo: f.repo }).verdict, 'cannot-verify');
});

test('a stale `running` state is not trusted on resume', (t) => {
  const f = fixture(t);
  const r = reconcile(f.active({ state: 'running' }), { repo: f.repo });
  assert.equal(r.verdict, 'cannot-verify');
  assert.equal(r.exit, 3);
});

test('`unknown` is its own state, not paused', (t) => {
  const f = fixture(t);
  const r = reconcile(f.active({ state: 'unknown' }), { repo: f.repo });
  assert.equal(r.verdict, 'cannot-verify');
});

test('a different branch is a stop', (t) => {
  const f = fixture(t);
  const r = reconcile(f.active({ branch: 'main' }), { repo: f.repo });
  assert.equal(r.verdict, 'stop');
});

test('unrecorded uncommitted changes are a stop', (t) => {
  const f = fixture(t);
  writeFileSync(join(f.repo, 'surprise.txt'), 'work in progress\n');
  const r = reconcile(f.active(), { repo: f.repo });
  assert.equal(r.verdict, 'stop');
  assert.ok(r.reasons.join(' ').includes('surprise.txt'));
});

test('recorded uncommitted changes are allowed but flagged', (t) => {
  const f = fixture(t);
  writeFileSync(join(f.repo, 'known.txt'), 'work in progress\n');
  const r = reconcile(f.active({ changed_files: ['known.txt'] }), { repo: f.repo });
  assert.equal(r.verdict, 'proceed');
  assert.ok(r.warnings.length >= 1);
});

test('paused, clean tree, right branch -> proceed', (t) => {
  const f = fixture(t);
  const r = reconcile(f.active(), { repo: f.repo });
  assert.equal(r.verdict, 'proceed');
  assert.equal(r.exit, 0);
});

test('blocked reports its reason and stops', (t) => {
  const f = fixture(t);
  const r = reconcile(f.active({ state: 'blocked', stop_reason: 'waiting on approval' }), {
    repo: f.repo,
  });
  assert.equal(r.verdict, 'stop');
  assert.ok(r.reasons.join(' ').includes('waiting on approval'));
});

test('completed is done', (t) => {
  const f = fixture(t);
  assert.equal(reconcile(f.active({ state: 'completed' }), { repo: f.repo }).verdict, 'done');
});

// ----------------------------------------------------------------------- CLI

test('CLI: proceed exits 0 and prints JSON', (t) => {
  const f = fixture(t);
  const p = f.writeActive(f.active());
  const out = spawnSync(process.execPath, [CLI, 'check', '--active', p, '--json'], {
    cwd: f.repo,
    encoding: 'utf8',
  });
  assert.equal(out.status, 0);
  assert.equal(JSON.parse(out.stdout).verdict, 'proceed');
});

test('CLI: a missing record exits 3, never 0', (t) => {
  const f = fixture(t);
  const out = spawnSync(process.execPath, [CLI, 'check', '--active', join(f.rec, 'nope.json')], {
    cwd: f.repo,
    encoding: 'utf8',
  });
  assert.equal(out.status, 3);
});

test('CLI: a conflict exits 2', (t) => {
  const f = fixture(t);
  writeFileSync(join(f.repo, 'out.txt'), 'other\n');
  const p = f.writeActive(
    f.active({
      state: 'unknown',
      pending_effect: {
        operation_id: 'op-cli',
        kind: 'local',
        target_ref: 'out.txt',
        expected: { sha256: sha256('mine\n') },
        started_at: '2026-12-26T13:59:00Z',
        reapply_safe: true,
        authorized: true,
      },
    }),
  );
  const out = spawnSync(process.execPath, [CLI, 'check', '--active', p, '--json'], {
    cwd: f.repo,
    encoding: 'utf8',
  });
  assert.equal(out.status, 2);
  assert.equal(JSON.parse(out.stdout).verdict, 'stop');
});
