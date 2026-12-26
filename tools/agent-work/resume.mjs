#!/usr/bin/env node
/**
 * agent-work resume — what a new session runs before it touches anything.
 *
 * It reads docs/agent-work/ACTIVE.json, checks it against the repository, and
 * decides whether the session may continue. It never writes: every check is a
 * read. The one thing it refuses to do is assume.
 *
 *   node tools/agent-work/resume.mjs check [--active <path>] [--json]
 *
 * Exit codes (deliberately not "0 unless something is wrong"):
 *   0  clear to continue (proceed / effect already landed / safe+authorized re-apply)
 *   2  stop: conflicting evidence, blocked task, wrong branch, unrecorded edits
 *   3  cannot verify: a missing field, an unreadable target, a stale `running`
 *      state. Never treated as "fine".
 *
 * The effect rule (why this file exists at all): a repeated effect is worse
 * than a pause. After an interruption the question is not "where was I" but
 * "did it happen". So a task records, *before* acting, an operation id, the
 * target reference and the expected result. On resume the evidence is checked:
 *   match    -> done, do not repeat
 *   absent   -> re-apply with the same operation id, only when re-apply is safe
 *               AND authorized (safety is not permission)
 *   conflict -> stop, do not repeat
 */
import { createHash } from 'node:crypto';
import { readFileSync, existsSync, statSync } from 'node:fs';
import { execFileSync } from 'node:child_process';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

export const STATES = ['idle', 'running', 'paused', 'blocked', 'completed', 'unknown'];
export const VERDICTS = ['proceed', 'done', 'reapply', 'stop', 'cannot-verify'];

const REQUIRED = [
  'schema',
  'task_id',
  'goal',
  'branch',
  'baseline_commit',
  'last_safe_commit',
  'phase',
  'state',
  'updated_at',
  'next_step',
];

/** A record with a field missing is not a record we can resume from. */
export function validateActive(active) {
  const problems = [];
  if (!active || typeof active !== 'object' || Array.isArray(active)) {
    return ['ACTIVE.json is not a JSON object'];
  }
  for (const key of REQUIRED) {
    const v = active[key];
    if (v === undefined || v === null || (typeof v === 'string' && v.trim() === '')) {
      problems.push(`missing required field: ${key}`);
    }
  }
  if (active.schema !== undefined && active.schema !== 1) {
    problems.push(`unknown schema version: ${JSON.stringify(active.schema)}`);
  }
  if (active.state !== undefined && !STATES.includes(active.state)) {
    problems.push(`state is not one of ${STATES.join('/')}: ${JSON.stringify(active.state)}`);
  }
  if (active.state === 'running' && !active.pending_effect && active.schema === 1) {
    // `running` with nothing in flight is a lie the next session cannot check.
    problems.push('state is `running` but no effect is recorded as in flight');
  }
  const eff = active.pending_effect;
  if (eff !== undefined && eff !== null) {
    if (typeof eff !== 'object' || Array.isArray(eff)) {
      problems.push('pending_effect is not an object');
    } else {
      for (const key of ['operation_id', 'kind', 'target_ref', 'expected', 'started_at']) {
        if (eff[key] === undefined || eff[key] === null || eff[key] === '') {
          problems.push(`pending_effect is missing ${key}`);
        }
      }
      if (eff.kind !== undefined && eff.kind !== 'local' && eff.kind !== 'external') {
        problems.push(`pending_effect.kind is not local/external: ${JSON.stringify(eff.kind)}`);
      }
      if (eff.kind === 'local' && eff.expected && typeof eff.expected.sha256 !== 'string') {
        problems.push('a local effect needs expected.sha256');
      }
      if (eff.kind === 'external' && eff.expected && typeof eff.expected.sha !== 'string') {
        problems.push('an external effect needs expected.sha');
      }
    }
  }
  return problems;
}

/** sha256 of a file: `{kind:'match'|'absent'|'unreadable', sha}`. */
export function localEvidence(absPath) {
  if (!existsSync(absPath)) return { kind: 'absent', sha: null, detail: 'not found' };
  try {
    if (statSync(absPath).isDirectory()) {
      return { kind: 'unreadable', sha: null, detail: 'target is a directory' };
    }
    const sha = createHash('sha256').update(readFileSync(absPath)).digest('hex');
    return { kind: 'present', sha, detail: null };
  } catch (err) {
    return { kind: 'unreadable', sha: null, detail: String(err && err.message) };
  }
}

/** Resolve a git ref to a commit sha, or null when it does not exist. */
export function refSha(repo, ref) {
  try {
    const out = execFileSync('git', ['rev-parse', '--verify', '--quiet', `${ref}^{commit}`], {
      cwd: repo,
      encoding: 'utf8',
      stdio: ['ignore', 'pipe', 'ignore'],
    }).trim();
    return out || null;
  } catch {
    return null;
  }
}

export function gitState(repo) {
  const run = (args) =>
    execFileSync('git', args, { cwd: repo, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] });
  const branch = run(['rev-parse', '--abbrev-ref', 'HEAD']).trim();
  const head = run(['rev-parse', 'HEAD']).trim();
  // -uall: list untracked files one by one, so a new directory is not one opaque entry.
  const dirty = run(['status', '--porcelain=v1', '-uall'])
    .split('\n')
    .map((l) => l.slice(3).trim())
    .filter(Boolean);
  const hasCommit = (sha) => {
    try {
      execFileSync('git', ['cat-file', '-e', `${sha}^{commit}`], { cwd: repo, stdio: 'ignore' });
      return true;
    } catch {
      return false;
    }
  };
  return { branch, head, dirty, hasCommit };
}

function sameSha(a, b) {
  if (!a || !b) return false;
  const x = String(a).toLowerCase();
  const y = String(b).toLowerCase();
  return x === y || x.startsWith(y) || y.startsWith(x);
}

/**
 * The single reconciliation cycle. Local and external effects differ only in
 * how the evidence is read; the decision is the same code.
 */
export function reconcile(active, opts = {}) {
  const repo = opts.repo || process.cwd();
  const reasons = [];
  const warnings = [];
  const out = (verdict, exit, extra = {}) => ({
    verdict,
    exit,
    reasons,
    warnings,
    operation_id: extra.operation_id ?? null,
    state: active && active.state,
  });

  const problems = validateActive(active);
  if (problems.length) {
    reasons.push(...problems);
    return out('cannot-verify', 3);
  }

  let git;
  try {
    git = gitState(repo);
  } catch (err) {
    reasons.push(`cannot read git state: ${err && err.message}`);
    return out('cannot-verify', 3);
  }
  if (!git.hasCommit(active.baseline_commit)) {
    reasons.push(`baseline_commit ${active.baseline_commit} is not in this repository`);
    return out('cannot-verify', 3);
  }

  // 1. An effect was in flight: check the evidence before anything else.
  const eff = active.pending_effect;
  if (eff) {
    let evidence;
    if (eff.kind === 'local') {
      const abs = resolve(repo, eff.target_ref);
      const got = localEvidence(abs);
      if (got.kind === 'unreadable') {
        reasons.push(`cannot read ${eff.target_ref}: ${got.detail}`);
        return out('cannot-verify', 3, { operation_id: eff.operation_id });
      }
      if (got.kind === 'absent') evidence = 'absent';
      else evidence = sameSha(got.sha, eff.expected.sha256) ? 'match' : 'conflict';
      if (evidence === 'conflict') {
        reasons.push(
          `local evidence conflicts: ${eff.target_ref} is ${got.sha.slice(0, 12)}, recorded ${String(
            eff.expected.sha256,
          ).slice(0, 12)}`,
        );
      }
    } else {
      const sha = refSha(repo, eff.target_ref);
      if (sha === null) evidence = 'absent';
      else evidence = sameSha(sha, eff.expected.sha) ? 'match' : 'conflict';
      if (evidence === 'conflict') {
        reasons.push(
          `external evidence conflicts: ${eff.target_ref} is ${sha.slice(0, 12)}, recorded ${String(
            eff.expected.sha,
          ).slice(0, 12)}`,
        );
      }
    }

    if (evidence === 'match') {
      reasons.push(`effect ${eff.operation_id} landed: evidence matches. Do not repeat it.`);
      return out('done', 0, { operation_id: eff.operation_id });
    }
    if (evidence === 'conflict') {
      reasons.push('conflicting evidence: stop without re-applying.');
      return out('stop', 2, { operation_id: eff.operation_id });
    }
    // absent
    if (!eff.reapply_safe) {
      reasons.push(`effect ${eff.operation_id} is absent and re-apply is not marked safe: stop.`);
      return out('stop', 2, { operation_id: eff.operation_id });
    }
    if (!eff.authorized) {
      reasons.push(
        `effect ${eff.operation_id} is absent and safe to repeat, but it is not authorized: stop and ask.`,
      );
      return out('stop', 2, { operation_id: eff.operation_id });
    }
    reasons.push(
      `effect ${eff.operation_id} is absent, safe and authorized: re-apply with the same operation id.`,
    );
    return out('reapply', 0, { operation_id: eff.operation_id });
  }

  // 2. No effect in flight: the state decides.
  if (active.state === 'completed') {
    reasons.push('task is completed; nothing to resume.');
    return out('done', 0);
  }
  if (active.state === 'running') {
    reasons.push(
      'state is `running` with no effect recorded: the session ended mid-work. Mark `unknown` and reconcile before continuing.',
    );
    return out('cannot-verify', 3);
  }
  if (active.state === 'unknown') {
    reasons.push(
      'state is `unknown`: the last session could not confirm its last step. Record what was in flight, then reconcile.',
    );
    return out('cannot-verify', 3);
  }
  if (active.state === 'blocked') {
    reasons.push(`task is blocked: ${active.stop_reason || 'no reason recorded'}`);
    return out('stop', 2);
  }

  // paused / idle: compare the tree with what the record says.
  if (git.branch !== active.branch) {
    reasons.push(`on branch ${git.branch}, the record says ${active.branch}: wrong branch, stop.`);
    return out('stop', 2);
  }
  const listed = new Set((active.changed_files || []).map((p) => String(p)));
  const unrecorded = git.dirty.filter((p) => !listed.has(p));
  if (unrecorded.length) {
    reasons.push(
      `uncommitted changes the record does not list: ${unrecorded.slice(0, 5).join(', ')}${
        unrecorded.length > 5 ? ` (+${unrecorded.length - 5})` : ''
      }. Re-evaluate them before writing over them.`,
    );
    return out('stop', 2);
  }
  if (git.dirty.length) {
    warnings.push(
      `${git.dirty.length} changed file(s) are recorded; re-read them before editing.`,
    );
  }
  if (!sameSha(git.head, active.last_safe_commit) && !git.hasCommit(active.last_safe_commit)) {
    warnings.push(`last_safe_commit ${active.last_safe_commit} is not in this repository`);
  }
  reasons.push(`on ${git.branch} at ${git.head.slice(0, 12)}; record matches the tree.`);
  return out('proceed', 0);
}

export function loadActive(path) {
  return JSON.parse(readFileSync(path, 'utf8'));
}

function main(argv) {
  const args = argv.slice(2);
  const cmd = args[0] && !args[0].startsWith('-') ? args[0] : 'check';
  if (cmd !== 'check') {
    console.error(`unknown command: ${cmd}\nusage: resume.mjs check [--active <path>] [--json]`);
    return 3;
  }
  const repo = process.cwd();
  const activeIdx = args.indexOf('--active');
  const activePath = resolve(
    repo,
    activeIdx >= 0 ? args[activeIdx + 1] : 'docs/agent-work/ACTIVE.json',
  );
  const asJson = args.includes('--json');
  if (!existsSync(activePath)) {
    const res = {
      verdict: 'cannot-verify',
      exit: 3,
      reasons: [`no record at ${activePath}`],
      warnings: [],
      operation_id: null,
      state: null,
    };
    console.log(asJson ? JSON.stringify(res, null, 2) : `CANNOT-VERIFY\n- ${res.reasons[0]}`);
    return 3;
  }
  let active;
  try {
    active = loadActive(activePath);
  } catch (err) {
    console.log(`CANNOT-VERIFY\n- ACTIVE.json is not valid JSON: ${err && err.message}`);
    return 3;
  }
  const res = reconcile(active, { repo });
  if (asJson) {
    console.log(JSON.stringify(res, null, 2));
  } else {
    console.log(`${res.verdict.toUpperCase()} (exit ${res.exit}) state=${res.state ?? '-'}`);
    for (const r of res.reasons) console.log(`- ${r}`);
    for (const w of res.warnings) console.log(`! ${w}`);
  }
  return res.exit;
}

const invokedDirectly =
  process.argv[1] && resolve(process.argv[1]) === resolve(fileURLToPath(import.meta.url));
if (invokedDirectly) {
  process.exitCode = main(process.argv);
}
