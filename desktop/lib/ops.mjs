// Nova Desktop Agent - the operations themselves.
// Read ops are side-effect free. Effect ops never run here without an approval:
// the caller (server) only reaches this file after a decision.
import fs from 'node:fs';
import fsp from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { spawn } from 'node:child_process';
import { resolveInRoots, PolicyError, displayCommand } from './policy.mjs';

const MAX_READ = 4 * 1024 * 1024;
const MAX_OUTPUT = 256 * 1024;

function needString(value, name) {
  if (typeof value !== 'string' || value === '') throw new PolicyError('bad_args', `${name} must be a non-empty string`);
  return value;
}

export async function runReadOp(op, args, ctx) {
  const roots = ctx.cfg.roots;
  switch (op) {
    case 'ping':
      return { pong: true, at: new Date().toISOString() };
    case 'sys.info': {
      const info = {
        platform: process.platform,
        arch: process.arch,
        release: os.release(),
        hostname: os.hostname(),
        node: process.version,
        uptimeSec: Math.round(os.uptime()),
        cpus: os.cpus().length,
        totalMemMB: Math.round(os.totalmem() / 1048576),
        freeMemMB: Math.round(os.freemem() / 1048576),
        home: os.homedir(),
        roots,
        deviceName: ctx.cfg.deviceName,
        deviceId: ctx.cfg.deviceId
      };
      try {
        const st = fs.statfsSync(os.homedir());
        info.diskFreeMB = Math.round((st.bavail * st.bsize) / 1048576);
      } catch { /* not every platform has statfs */ }
      return info;
    }
    case 'fs.list': {
      const target = resolveInRoots(roots, needString(args.path, 'path'));
      const entries = await fsp.readdir(target, { withFileTypes: true });
      const out = [];
      for (const entry of entries) {
        const full = path.join(target, entry.name);
        let stat = null;
        try { stat = await fsp.lstat(full); } catch { /* raced */ }
        out.push({
          name: entry.name,
          type: entry.isDirectory() ? 'dir' : entry.isSymbolicLink() ? 'link' : 'file',
          size: stat ? stat.size : null,
          mtime: stat ? stat.mtime.toISOString() : null
        });
      }
      out.sort((a, b) => (a.type === b.type ? a.name.localeCompare(b.name) : a.type === 'dir' ? -1 : 1));
      return { path: target, count: out.length, entries: out };
    }
    case 'fs.stat': {
      const target = resolveInRoots(roots, needString(args.path, 'path'));
      const stat = await fsp.stat(target);
      return {
        path: target,
        type: stat.isDirectory() ? 'dir' : 'file',
        size: stat.size,
        mtime: stat.mtime.toISOString(),
        mode: `0${(stat.mode & 0o777).toString(8)}`
      };
    }
    case 'fs.read': {
      const target = resolveInRoots(roots, needString(args.path, 'path'));
      const max = Math.max(1, Math.min(Number(args.max) || 262144, MAX_READ));
      const encoding = args.encoding === 'base64' ? 'base64' : 'utf8';
      const stat = await fsp.stat(target);
      if (stat.isDirectory()) throw new PolicyError('bad_args', 'path is a directory');
      const handle = await fsp.open(target, 'r');
      try {
        const length = Math.min(stat.size, max);
        const buffer = Buffer.alloc(length);
        const { bytesRead } = await handle.read(buffer, 0, length, 0);
        const chunk = buffer.subarray(0, bytesRead);
        return {
          path: target,
          size: stat.size,
          bytesRead,
          truncated: stat.size > bytesRead,
          encoding,
          content: chunk.toString(encoding)
        };
      } finally {
        await handle.close();
      }
    }
    case 'log.tail': {
      const limit = Math.max(1, Math.min(Number(args.limit) || 50, 500));
      return { entries: ctx.audit.tail(limit) };
    }
    default:
      throw new PolicyError('unknown_op', `not a read op: ${op}`);
  }
}

function childEnv() {
  // A fixed, small environment: the child does not inherit agent secrets.
  const keep = ['PATH', 'PATHEXT', 'SystemRoot', 'SystemDrive', 'WINDIR', 'TEMP', 'TMP', 'HOME',
    'USERPROFILE', 'APPDATA', 'LOCALAPPDATA', 'LANG', 'LC_ALL', 'SHELL', 'COMSPEC', 'NUMBER_OF_PROCESSORS'];
  const env = {};
  for (const key of keep) if (process.env[key] != null) env[key] = process.env[key];
  return env;
}

export function runCommand(argv, options, ctx) {
  const roots = ctx.cfg.roots;
  if (!Array.isArray(argv) || argv.length === 0) throw new PolicyError('bad_args', 'argv must be a non-empty array');
  for (const item of argv) {
    if (typeof item !== 'string' || item === '') throw new PolicyError('bad_args', 'every argv item must be a non-empty string');
  }
  const cwd = options.cwd ? resolveInRoots(roots, options.cwd) : roots[0];
  const timeoutMs = Math.max(1000, Math.min(Number(options.timeoutMs) || 60000, 600000));
  const command = displayCommand(argv);

  return new Promise((resolve) => {
    const started = Date.now();
    let stdout = '';
    let stderr = '';
    let timedOut = false;
    let child;
    try {
      // shell:false is the whole point: an argument like "a && b" stays one
      // argument and is never parsed by a shell.
      child = spawn(argv[0], argv.slice(1), { cwd, env: childEnv(), shell: false, windowsHide: true });
    } catch (err) {
      resolve({ command, cwd, exitCode: null, signal: null, stdout: '', stderr: String(err.message), durationMs: 0, timedOut: false, spawnError: String(err.message) });
      return;
    }
    const timer = setTimeout(() => {
      timedOut = true;
      try { child.kill('SIGKILL'); } catch { /* already gone */ }
    }, timeoutMs);
    child.stdout.on('data', (d) => { if (stdout.length < MAX_OUTPUT) stdout += d.toString('utf8'); });
    child.stderr.on('data', (d) => { if (stderr.length < MAX_OUTPUT) stderr += d.toString('utf8'); });
    child.on('error', (err) => {
      clearTimeout(timer);
      resolve({ command, cwd, exitCode: null, signal: null, stdout, stderr: stderr + String(err.message), durationMs: Date.now() - started, timedOut, spawnError: String(err.message) });
    });
    child.on('close', (code, signal) => {
      clearTimeout(timer);
      resolve({
        command, cwd, exitCode: code, signal,
        stdout: stdout.slice(0, MAX_OUTPUT), stderr: stderr.slice(0, MAX_OUTPUT),
        durationMs: Date.now() - started, timedOut
      });
    });
  });
}

const PKG_MANAGERS = {
  npm: (pkgs) => ['npm', 'install', ...pkgs],
  pip: (pkgs) => ['python3', '-m', 'pip', 'install', ...pkgs],
  apt: (pkgs) => ['sudo', 'apt-get', 'install', '-y', ...pkgs],
  winget: (pkgs) => ['winget', 'install', '--accept-package-agreements', '--accept-source-agreements', ...pkgs],
  choco: (pkgs) => ['choco', 'install', '-y', ...pkgs]
};

export async function runEffectOp(op, args, ctx) {
  const roots = ctx.cfg.roots;
  switch (op) {
    case 'fs.write': {
      const target = resolveInRoots(roots, needString(args.path, 'path'));
      if (typeof args.content !== 'string') throw new PolicyError('bad_args', 'content must be a string');
      const data = args.encoding === 'base64' ? Buffer.from(args.content, 'base64') : Buffer.from(args.content, 'utf8');
      if (args.append) await fsp.appendFile(target, data);
      else await fsp.writeFile(target, data);
      const stat = await fsp.stat(target);
      return { path: target, bytes: stat.size, append: Boolean(args.append) };
    }
    case 'fs.mkdir': {
      const target = resolveInRoots(roots, needString(args.path, 'path'));
      await fsp.mkdir(target, { recursive: Boolean(args.recursive) });
      return { path: target, created: true };
    }
    case 'fs.delete': {
      const target = resolveInRoots(roots, needString(args.path, 'path'));
      const stat = await fsp.lstat(target);
      if (stat.isDirectory() && !args.recursive) {
        throw new PolicyError('bad_args', 'refusing to delete a folder without recursive:true');
      }
      await fsp.rm(target, { recursive: Boolean(args.recursive), force: false });
      return { path: target, deleted: true };
    }
    case 'proc.run':
      return runCommand(args.argv, args, ctx);
    case 'pkg.install': {
      const manager = needString(args.manager, 'manager');
      const build = PKG_MANAGERS[manager];
      if (!build) throw new PolicyError('bad_args', `unknown package manager: ${manager}`);
      const packages = args.packages;
      if (!Array.isArray(packages) || packages.length === 0) throw new PolicyError('bad_args', 'packages must be a non-empty array');
      for (const pkg of packages) {
        if (typeof pkg !== 'string' || !/^[A-Za-z0-9@._:/+-]+$/.test(pkg)) {
          throw new PolicyError('bad_args', `bad package name: ${pkg}`);
        }
      }
      return runCommand(build(packages), args, ctx);
    }
    default:
      throw new PolicyError('unknown_op', `not an effect op: ${op}`);
  }
}
