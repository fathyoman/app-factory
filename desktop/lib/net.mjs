// Nova Desktop Agent - LAN-only networking helpers.
// The server refuses any peer that is not on the local network, and by default
// binds to the machine's LAN address instead of every interface.
import os from 'node:os';

export function isLanAddress(addr) {
  if (typeof addr !== 'string' || addr === '') return false;
  const a = addr.startsWith('::ffff:') ? addr.slice(7) : addr;
  if (a === '::1') return true;
  const v4 = a.match(/^(\d{1,3})\.(\d{1,3})\.(\d{1,3})\.(\d{1,3})$/);
  if (!v4) {
    // IPv6: link-local (fe80::/10) and unique-local (fc00::/7) only.
    const lower = a.toLowerCase();
    return lower.startsWith('fe8') || lower.startsWith('fe9') || lower.startsWith('fea') ||
      lower.startsWith('feb') || lower.startsWith('fc') || lower.startsWith('fd');
  }
  const [o1, o2] = [Number(v4[1]), Number(v4[2])];
  if (o1 === 10) return true; // 10/8
  if (o1 === 127) return true; // loopback
  if (o1 === 192 && o2 === 168) return true; // 192.168/16
  if (o1 === 172 && o2 >= 16 && o2 <= 31) return true; // 172.16/12
  if (o1 === 169 && o2 === 254) return true; // link-local
  if (o1 === 100 && o2 >= 64 && o2 <= 127) return true; // carrier-grade NAT (tailscale and friends)
  return false;
}

export function lanAddresses() {
  const out = [];
  const ifaces = os.networkInterfaces();
  for (const [name, list] of Object.entries(ifaces)) {
    for (const entry of list || []) {
      if (entry.family === 'IPv4' && !entry.internal && isLanAddress(entry.address)) {
        out.push({ name, address: entry.address });
      }
    }
  }
  return out;
}

export function resolveBindHost(bind) {
  if (bind && bind !== 'auto') return bind;
  const lan = lanAddresses();
  // Prefer a real private address over 169.254 link-local.
  const preferred = lan.find((l) => !l.address.startsWith('169.254.')) || lan[0];
  return preferred ? preferred.address : '127.0.0.1';
}
