// Nova Desktop Agent - config file (device identity, allowed roots, paired clients).
// Stored at ~/.nova-desktop/config.json with mode 0600.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import crypto from 'node:crypto';

export const APP_DIR = process.env.NOVA_DESKTOP_HOME
  ? path.resolve(process.env.NOVA_DESKTOP_HOME)
  : path.join(os.homedir(), '.nova-desktop');

export const DEFAULT_PORT = 47820;

export function ensureDir(dir = APP_DIR) {
  fs.mkdirSync(dir, { recursive: true, mode: 0o700 });
  return dir;
}

export function configPath(dir = APP_DIR) {
  return path.join(dir, 'config.json');
}

export function defaultConfig() {
  return {
    version: 1,
    deviceId: crypto.randomBytes(8).toString('hex'),
    deviceName: os.hostname(),
    port: DEFAULT_PORT,
    bind: 'auto', // 'auto' = detected LAN address, or an explicit address
    roots: [os.homedir()], // read-only jail: nothing outside these is reachable
    approvalTimeoutMs: 120000,
    createdAt: new Date().toISOString(),
    clients: [] // { id, name, secretHash, pairedAt, lastSeenAt }
  };
}

export function loadConfig(dir = APP_DIR) {
  const file = configPath(dir);
  let raw;
  try {
    raw = fs.readFileSync(file, 'utf8');
  } catch (err) {
    if (err.code === 'ENOENT') return null;
    throw err;
  }
  const cfg = JSON.parse(raw);
  if (!Array.isArray(cfg.roots) || cfg.roots.length === 0) cfg.roots = [os.homedir()];
  if (!Array.isArray(cfg.clients)) cfg.clients = [];
  if (!cfg.port) cfg.port = DEFAULT_PORT;
  if (!cfg.bind) cfg.bind = 'auto';
  if (!cfg.approvalTimeoutMs) cfg.approvalTimeoutMs = 120000;
  return cfg;
}

export function saveConfig(cfg, dir = APP_DIR) {
  ensureDir(dir);
  const file = configPath(dir);
  const tmp = `${file}.${process.pid}.tmp`;
  fs.writeFileSync(tmp, JSON.stringify(cfg, null, 2), { mode: 0o600 });
  fs.renameSync(tmp, file);
  try { fs.chmodSync(file, 0o600); } catch { /* windows: best effort */ }
  return file;
}

export function loadOrCreateConfig(dir = APP_DIR) {
  const existing = loadConfig(dir);
  if (existing) return existing;
  const cfg = defaultConfig();
  saveConfig(cfg, dir);
  return cfg;
}

export function setRoots(cfg, roots) {
  const resolved = roots.map((r) => path.resolve(String(r)));
  for (const r of resolved) {
    const st = fs.statSync(r); // throws if missing: a root must exist
    if (!st.isDirectory()) throw new Error(`not a directory: ${r}`);
  }
  cfg.roots = resolved;
  return cfg;
}
