// Nova Desktop Agent - start with the machine.
// Windows: a shortcut-free .vbs in the per-user Startup folder runs the agent
// hidden. Linux: a systemd user unit when systemd is there, else an XDG autostart
// entry. Both are per-user: no admin rights, nothing machine-wide.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

export const ENTRY = fileURLToPath(new URL('../nova-desktop.mjs', import.meta.url));

function startupDir() {
  const appData = process.env.APPDATA || path.join(os.homedir(), 'AppData', 'Roaming');
  return path.join(appData, 'Microsoft', 'Windows', 'Start Menu', 'Programs', 'Startup');
}

function windowsFile() {
  return path.join(startupDir(), 'nova-desktop.vbs');
}

function windowsScript(dir) {
  const nodeExe = process.execPath;
  const entry = ENTRY;
  const cmd = `"${nodeExe}" "${entry}" start --dir "${dir}"`;
  return [
    "' Nova Desktop Agent - starts with Windows, no console window.",
    'Set sh = CreateObject("WScript.Shell")',
    `sh.Run "${cmd}", 0, False`
  ].join('\r\n') + '\r\n';
}

function linuxUnitFile() {
  return path.join(os.homedir(), '.config', 'systemd', 'user', 'nova-desktop.service');
}

function linuxUnit(dir) {
  return [
    '[Unit]',
    'Description=Nova Desktop Agent',
    'After=network-online.target',
    '',
    '[Service]',
    'Type=simple',
    `ExecStart="${process.execPath}" "${ENTRY}" serve --dir "${dir}"`,
    'Restart=on-failure',
    'RestartSec=5',
    '',
    '[Install]',
    'WantedBy=default.target',
    ''
  ].join('\n');
}

function xdgAutostartFile() {
  return path.join(os.homedir(), '.config', 'autostart', 'nova-desktop.desktop');
}

function xdgAutostart(dir) {
  return [
    '[Desktop Entry]',
    'Type=Application',
    'Name=Nova Desktop Agent',
    `Exec="${process.execPath}" "${ENTRY}" serve --dir "${dir}"`,
    'X-GNOME-Autostart-enabled=true',
    'Terminal=false',
    ''
  ].join('\n');
}

function hasSystemdUser() {
  const probe = spawnSync('systemctl', ['--user', 'show-environment'], { stdio: 'ignore' });
  return probe.status === 0;
}

export function enableAutostart(dir) {
  if (process.platform === 'win32') {
    fs.mkdirSync(startupDir(), { recursive: true });
    fs.writeFileSync(windowsFile(), windowsScript(dir), 'utf8');
    return { ok: true, mechanism: 'windows-startup-folder', file: windowsFile() };
  }
  if (process.platform === 'linux') {
    if (hasSystemdUser()) {
      fs.mkdirSync(path.dirname(linuxUnitFile()), { recursive: true });
      fs.writeFileSync(linuxUnitFile(), linuxUnit(dir), 'utf8');
      const run = spawnSync('systemctl', ['--user', 'enable', '--now', 'nova-desktop.service'], { encoding: 'utf8' });
      return {
        ok: run.status === 0,
        mechanism: 'systemd-user',
        file: linuxUnitFile(),
        detail: (run.stderr || run.stdout || '').trim() || undefined
      };
    }
    fs.mkdirSync(path.dirname(xdgAutostartFile()), { recursive: true });
    fs.writeFileSync(xdgAutostartFile(), xdgAutostart(dir), 'utf8');
    return { ok: true, mechanism: 'xdg-autostart', file: xdgAutostartFile() };
  }
  return { ok: false, mechanism: 'unsupported', detail: `no autostart recipe for ${process.platform}` };
}

export function disableAutostart() {
  const removed = [];
  if (process.platform === 'win32') {
    for (const file of [windowsFile()]) {
      if (fs.existsSync(file)) { fs.rmSync(file); removed.push(file); }
    }
    return { ok: true, removed };
  }
  if (fs.existsSync(linuxUnitFile())) {
    spawnSync('systemctl', ['--user', 'disable', '--now', 'nova-desktop.service'], { stdio: 'ignore' });
    fs.rmSync(linuxUnitFile());
    removed.push(linuxUnitFile());
  }
  if (fs.existsSync(xdgAutostartFile())) {
    fs.rmSync(xdgAutostartFile());
    removed.push(xdgAutostartFile());
  }
  return { ok: true, removed };
}

export function autostartStatus() {
  const files = process.platform === 'win32'
    ? [windowsFile()]
    : [linuxUnitFile(), xdgAutostartFile()];
  const present = files.filter((f) => fs.existsSync(f));
  return { enabled: present.length > 0, files: present };
}
