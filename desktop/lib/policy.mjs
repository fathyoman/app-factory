// Nova Desktop Agent - path jail and op classification.
// Read-only ops need no approval but only work inside the paired roots.
// Effect ops always need an explicit approval, whatever the path.
import fs from 'node:fs';
import path from 'node:path';
import { APP_DIR } from './config.mjs';

export const READ_OPS = new Set(['fs.list', 'fs.read', 'fs.stat', 'sys.info', 'log.tail', 'ping']);
export const EFFECT_OPS = new Set(['fs.write', 'fs.mkdir', 'fs.delete', 'proc.run', 'pkg.install']);

export class PolicyError extends Error {
  constructor(code, message) { super(message); this.code = code; }
}

function realpathOrNull(p) {
  try { return fs.realpathSync.native ? fs.realpathSync.native(p) : fs.realpathSync(p); } catch { return null; }
}

function normForCompare(p) {
  const resolved = path.resolve(p);
  return process.platform === 'win32' ? resolved.toLowerCase() : resolved;
}

export function isInside(root, target) {
  const rel = path.relative(normForCompare(root), normForCompare(target));
  return rel === '' || (!rel.startsWith('..') && !path.isAbsolute(rel));
}

// Resolve a requested path against the roots. Symlinks and '..' are resolved
// first, so a link inside a root cannot be used to reach outside it.
export function resolveInRoots(roots, requested) {
  if (typeof requested !== 'string' || requested.trim() === '') {
    throw new PolicyError('bad_path', 'path is required');
  }
  const abs = path.resolve(requested);
  const realRoots = roots.map((r) => realpathOrNull(r) || path.resolve(r));

  // Protect our own secrets even if the home directory is a root.
  const secretDir = realpathOrNull(APP_DIR) || path.resolve(APP_DIR);

  const existing = realpathOrNull(abs);
  let candidate = existing;
  if (!candidate) {
    // Target does not exist yet (write/mkdir): resolve the deepest existing parent.
    let parent = path.dirname(abs);
    const rest = [path.basename(abs)];
    let guard = 0;
    while (guard++ < 64) {
      const real = realpathOrNull(parent);
      if (real) { candidate = path.join(real, ...rest); break; }
      const up = path.dirname(parent);
      if (up === parent) break;
      rest.unshift(path.basename(parent));
      parent = up;
    }
  }
  if (!candidate) throw new PolicyError('bad_path', 'cannot resolve path');

  if (isInside(secretDir, candidate) || isInside(secretDir, abs)) {
    throw new PolicyError('denied_path', 'the agent data folder is not reachable');
  }
  for (const root of realRoots) {
    if (isInside(root, candidate)) return candidate;
  }
  throw new PolicyError('outside_roots', `path is outside the allowed folders: ${roots.join(', ')}`);
}

export function classify(op) {
  if (READ_OPS.has(op)) return 'read';
  if (EFFECT_OPS.has(op)) return 'effect';
  return 'unknown';
}

export function quoteArg(a) {
  const s = String(a);
  if (process.platform === 'win32') return /[\s"&|<>^]/.test(s) ? `"${s.replace(/"/g, '\\"')}"` : s;
  return /[^\w@%+=:,./-]/.test(s) ? `'${s.replace(/'/g, `'\\''`)}'` : s;
}

export function displayCommand(argv) {
  return argv.map(quoteArg).join(' ');
}

// A short, human summary that the phone shows before approving. It names the
// exact command, not a description of one.
export function summarize(op, args = {}) {
  switch (op) {
    case 'fs.write':
      return `write ${args.path} (${Buffer.byteLength(String(args.content ?? ''), args.encoding === 'base64' ? 'base64' : 'utf8')} bytes)`;
    case 'fs.mkdir':
      return `create folder ${args.path}`;
    case 'fs.delete':
      return `delete ${args.path}${args.recursive ? ' (recursively)' : ''}`;
    case 'proc.run':
      return `run: ${displayCommand(Array.isArray(args.argv) ? args.argv : [])}`;
    case 'pkg.install':
      return `install packages: ${(Array.isArray(args.packages) ? args.packages : []).join(' ')}`;
    default:
      return op;
  }
}
