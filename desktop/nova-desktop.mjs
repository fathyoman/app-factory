#!/usr/bin/env node
// Nova Desktop Agent - command line.
//   serve      run in the foreground (systemd / debugging)
//   start      run in the background (detached)
//   stop       stop the background process
//   status     is it running, on which address, with which folders
//   pair       show a one-time pairing code
//   roots      show or set the folders the phone may read
//   clients    list paired phones, unpair <id> to revoke one
//   autostart  enable | disable | status
//   logs       tail the audit log
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import http from 'node:http';
import { spawn, spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { APP_DIR, ensureDir, loadOrCreateConfig, saveConfig, setRoots } from './lib/config.mjs';
import { Audit } from './lib/audit.mjs';
import { createNovaServer } from './lib/server.mjs';
import { resolveBindHost, lanAddresses } from './lib/net.mjs';
import { enableAutostart, disableAutostart, autostartStatus } from './lib/autostart.mjs';

const ENTRY = fileURLToPath(new URL('./nova-desktop.mjs', import.meta.url));

function parseArgs(argv) {
  const flags = {};
  const positional = [];
  for (let i = 0; i < argv.length; i++) {
    const token = argv[i];
    if (token.startsWith('--')) {
      const [rawKey, inline] = token.slice(2).split('=');
      const key = rawKey.replace(/-([a-z])/g, (_, c) => c.toUpperCase());
      if (inline != null) flags[key] = inline;
      else if (argv[i + 1] && !argv[i + 1].startsWith('--')) { flags[key] = argv[++i]; }
      else flags[key] = true;
    } else {
      positional.push(token);
    }
  }
  return { flags, positional };
}

function dirFrom(flags) {
  return flags.dir ? path.resolve(String(flags.dir)) : APP_DIR;
}

function pidFile(dir) { return path.join(dir, 'nova-desktop.pid'); }

function readPid(dir) {
  try {
    const pid = Number(fs.readFileSync(pidFile(dir), 'utf8').trim());
    return Number.isInteger(pid) && pid > 0 ? pid : null;
  } catch { return null; }
}

function alive(pid) {
  if (!pid) return false;
  try { process.kill(pid, 0); return true; } catch (err) { return err.code === 'EPERM'; }
}

function banner(lines) {
  const width = Math.max(...lines.map((l) => [...l].length)) + 4;
  const bar = '='.repeat(width);
  console.log(bar);
  for (const line of lines) console.log(`  ${line}`);
  console.log(bar);
}

function bigCode(code) {
  const shown = `${code.slice(0, 4)}-${code.slice(4)}`;
  banner(['كود الإقران / pairing code', '', `      ${shown}`, '', 'ادخله في تطبيق نوفا على الموبايل (مرة واحدة)']);
  return shown;
}

async function commandServe(flags) {
  const dir = dirFrom(flags);
  ensureDir(dir);
  const cfg = loadOrCreateConfig(dir);
  if (flags.port) cfg.port = Number(flags.port);
  if (flags.bind) cfg.bind = String(flags.bind);
  if (flags.roots) setRoots(cfg, String(flags.roots).split(','));
  saveConfig(cfg, dir);

  const audit = new Audit(dir);
  const { handler, newPairingCode } = createNovaServer({ dir, cfg, audit });
  const host = resolveBindHost(cfg.bind);
  const port = cfg.port;

  // Two listeners on one port: the LAN address for the phone, and loopback for
  // this machine's own CLI (pairing codes). Nothing is bound to a public IP.
  const servers = [http.createServer(handler)];
  if (host !== '127.0.0.1') servers.push(http.createServer(handler));
  await new Promise((resolve, reject) => {
    servers[0].once('error', reject);
    servers[0].listen(port, host, resolve);
  });
  if (servers[1]) {
    await new Promise((resolve, reject) => {
      servers[1].once('error', reject);
      servers[1].listen(port, '127.0.0.1', resolve);
    });
  }

  fs.writeFileSync(pidFile(dir), `${process.pid}\n`);
  const lan = lanAddresses().map((l) => l.address).join(', ') || 'none';
  console.log(`Nova Desktop Agent ${process.pid} listening on ${host}:${port}`);
  console.log(`data: ${dir}`);
  console.log(`folders the phone may reach: ${cfg.roots.join(', ')}`);
  console.log(`LAN addresses: ${lan}`);
  if (cfg.clients.length === 0) {
    const pairing = newPairingCode();
    bigCode(pairing.code);
    console.log('بعد الإقران الأول، أي كود جديد بيطلع بالأمر: nova-desktop pair');
  } else {
    console.log(`paired phones: ${cfg.clients.length}`);
  }

  const shutdown = (signal) => {
    console.log(`\n${signal}: shutting down`);
    let pending = servers.length;
    for (const srv of servers) {
      srv.close(() => {
        pending -= 1;
        if (pending <= 0) {
          try { fs.rmSync(pidFile(dir), { force: true }); } catch { /* gone */ }
          process.exit(0);
        }
      });
    }
    setTimeout(() => process.exit(0), 3000).unref();
  };
  process.on('SIGINT', () => shutdown('SIGINT'));
  process.on('SIGTERM', () => shutdown('SIGTERM'));
}

function commandStart(flags) {
  const dir = dirFrom(flags);
  ensureDir(dir);
  loadOrCreateConfig(dir);
  const pid = readPid(dir);
  if (alive(pid)) {
    console.log(`already running (pid ${pid})`);
    return;
  }
  const logPath = path.join(dir, 'daemon.log');
  const fd = fs.openSync(logPath, 'a');
  const args = [ENTRY, 'serve', '--dir', dir];
  if (flags.port) args.push('--port', String(flags.port));
  if (flags.bind) args.push('--bind', String(flags.bind));
  if (flags.roots) args.push('--roots', String(flags.roots));
  const child = spawn(process.execPath, args, {
    detached: true,
    stdio: ['ignore', fd, fd],
    windowsHide: true
  });
  child.unref();
  fs.closeSync(fd);
  // Give it a moment so a failed bind is reported here, not swallowed.
  const started = Date.now();
  while (Date.now() - started < 1500) {
    const now = readPid(dir);
    if (now && alive(now)) break;
    spawnSync(process.execPath, ['-e', 'setTimeout(()=>{},150)']);
  }
  const running = readPid(dir);
  if (!alive(running)) {
    console.error(`failed to start; see ${logPath}`);
    try { console.error(fs.readFileSync(logPath, 'utf8').split('\n').slice(-15).join('\n')); } catch { /* no log */ }
    process.exitCode = 1;
    return;
  }
  console.log(`started in the background (pid ${running})`);
  console.log(`log: ${logPath}`);
  if (!flags.quiet) console.log('كود الإقران (لو لسه ما فيش موبايل مقرون) موجود في آخر سطور اللوج.');
}

function commandStop(flags) {
  const dir = dirFrom(flags);
  const pid = readPid(dir);
  if (!alive(pid)) {
    console.log('not running');
    try { fs.rmSync(pidFile(dir), { force: true }); } catch { /* gone */ }
    return;
  }
  try {
    if (process.platform === 'win32') spawnSync('taskkill', ['/PID', String(pid), '/T', '/F'], { stdio: 'ignore' });
    else process.kill(pid, 'SIGTERM');
  } catch { /* fall through to the wait below */ }
  const started = Date.now();
  while (Date.now() - started < 5000 && alive(pid)) {
    spawnSync(process.execPath, ['-e', 'setTimeout(()=>{},100)']);
  }
  if (alive(pid)) {
    try { process.kill(pid, 'SIGKILL'); } catch { /* gone */ }
  }
  try { fs.rmSync(pidFile(dir), { force: true }); } catch { /* gone */ }
  console.log('stopped');
}

function commandStatus(flags) {
  const dir = dirFrom(flags);
  const cfg = loadOrCreateConfig(dir);
  const pid = readPid(dir);
  const running = alive(pid);
  const host = resolveBindHost(cfg.bind);
  console.log(`running: ${running ? `yes (pid ${pid})` : 'no'}`);
  console.log(`address: http://${host}:${cfg.port}  (bind: ${cfg.bind === 'auto' ? 'auto' : cfg.bind})`);
  console.log(`data: ${dir}`);
  console.log(`roots: ${cfg.roots.join(', ')}`);
  console.log(`clients: ${cfg.clients.length}${cfg.clients.length ? ` (${cfg.clients.map((c) => c.name).join(', ')})` : ''}`);
  const auto = autostartStatus();
  console.log(`autostart: ${auto.enabled ? auto.files.join(', ') : 'off'}`);
}

function controlRequest(dir, method, urlPath, body) {
  const cfg = loadOrCreateConfig(dir);
  let token = '';
  try { token = fs.readFileSync(path.join(dir, 'control.token'), 'utf8').trim(); } catch { /* server never ran */ }
  const payload = body ? JSON.stringify(body) : '';
  return new Promise((resolve, reject) => {
    const req = http.request({
      host: '127.0.0.1', port: cfg.port, path: urlPath, method,
      headers: {
        'content-type': 'application/json',
        'content-length': Buffer.byteLength(payload),
        'x-nova-control': token
      },
      timeout: 5000
    }, (res) => {
      let text = '';
      res.on('data', (d) => { text += d; });
      res.on('end', () => {
        let json = null;
        try { json = JSON.parse(text); } catch { /* not json */ }
        resolve({ status: res.statusCode, json, text });
      });
    });
    req.on('timeout', () => req.destroy(new Error('timeout')));
    req.on('error', reject);
    req.end(payload);
  });
}

async function commandPair(flags) {
  const dir = dirFrom(flags);
  if (flags.roots) {
    const cfg = loadOrCreateConfig(dir);
    setRoots(cfg, String(flags.roots).split(','));
    saveConfig(cfg, dir);
    console.log(`roots: ${cfg.roots.join(', ')}`);
  }
  const pid = readPid(dir);
  if (!alive(pid)) {
    console.error('البرنامج مش شغال. شغّله الأول: nova-desktop start');
    process.exitCode = 1;
    return;
  }
  const res = await controlRequest(dir, 'POST', '/v1/pairing/code', {});
  if (res.status !== 200 || !res.json || !res.json.code) {
    console.error(`تعذر توليد كود: ${res.status} ${res.text}`);
    process.exitCode = 1;
    return;
  }
  const shown = bigCode(res.json.code);
  console.log(`ينتهي: ${new Date(res.json.expiresAt).toLocaleTimeString()}`);
  console.log(`العنوان اللي الموبايل بيستخدمه: <LAN-IP>:${res.json.port}`);
  return shown;
}

function commandRoots(flags, positional) {
  const dir = dirFrom(flags);
  const cfg = loadOrCreateConfig(dir);
  if (positional.length > 0) {
    setRoots(cfg, positional);
    saveConfig(cfg, dir);
    console.log(`roots: ${cfg.roots.join(', ')}`);
    return;
  }
  console.log(cfg.roots.join('\n'));
}

function commandClients(flags, positional) {
  const dir = dirFrom(flags);
  const cfg = loadOrCreateConfig(dir);
  if (positional[0] === 'unpair') {
    const id = positional[1];
    const before = cfg.clients.length;
    cfg.clients = cfg.clients.filter((c) => c.id !== id);
    saveConfig(cfg, dir);
    console.log(before === cfg.clients.length ? 'no such client' : `unpaired ${id}`);
    return;
  }
  if (cfg.clients.length === 0) { console.log('no paired clients'); return; }
  for (const c of cfg.clients) {
    console.log(`${c.id}  ${c.name}  paired ${c.pairedAt}  last seen ${c.lastSeenAt || '-'}`);
  }
}

function commandLogs(flags) {
  const dir = dirFrom(flags);
  const limit = Number(flags.n) || 30;
  const audit = new Audit(dir);
  const entries = audit.tail(limit);
  if (entries.length === 0) { console.log('log is empty'); return; }
  for (const e of entries.reverse()) {
    const bits = [e.ts, e.event, e.op || '', e.clientName || e.client || '', e.ok === false ? 'FAIL' : '', e.error || e.reason || ''];
    console.log(bits.filter(Boolean).join('  '));
  }
}

function commandAutostart(flags, positional) {
  const dir = dirFrom(flags);
  const action = positional[0] || 'status';
  if (action === 'enable') {
    const result = enableAutostart(dir);
    console.log(JSON.stringify(result, null, 2));
  } else if (action === 'disable') {
    console.log(JSON.stringify(disableAutostart(), null, 2));
  } else {
    console.log(JSON.stringify(autostartStatus(), null, 2));
  }
}

function usage() {
  console.log(`Nova Desktop Agent

  nova-desktop start              شغّل في الخلفية
  nova-desktop stop               وقّف
  nova-desktop status             الحالة
  nova-desktop pair               كود إقران جديد
  nova-desktop serve              شغّل في المقدمة (للتشخيص)
  nova-desktop roots [dirs...]    المجلدات المسموح للموبايل يقراها
  nova-desktop clients [unpair <id>]
  nova-desktop autostart enable|disable|status
  nova-desktop logs [--n 50]

  options: --dir <data folder>  --port <port>  --bind <address>  --roots a,b`);
}

async function main() {
  const { flags, positional } = parseArgs(process.argv.slice(2));
  const command = positional.shift() || 'status';
  switch (command) {
    case 'serve': return commandServe(flags);
    case 'start': return commandStart(flags);
    case 'stop': return commandStop(flags);
    case 'status': return commandStatus(flags);
    case 'pair': return commandPair(flags);
    case 'roots': return commandRoots(flags, positional);
    case 'clients': return commandClients(flags, positional);
    case 'logs': return commandLogs(flags);
    case 'autostart': return commandAutostart(flags, positional);
    case 'help': case '--help': case '-h': return usage();
    default:
      console.error(`unknown command: ${command}`);
      usage();
      process.exitCode = 1;
  }
}

main().catch((err) => {
  console.error(err && err.stack || String(err));
  process.exitCode = 1;
});
