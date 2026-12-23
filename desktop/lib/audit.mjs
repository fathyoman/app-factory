// Nova Desktop Agent - append-only audit log (one JSON object per line).
// Every pairing attempt, every request (accepted or rejected), every approval
// decision and every execution lands here.
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { APP_DIR, ensureDir } from './config.mjs';

export function auditPath(dir = APP_DIR) {
  return path.join(dir, 'audit.jsonl');
}

export class Audit {
  constructor(dir = APP_DIR) {
    this.dir = dir;
    ensureDir(dir);
    this.file = auditPath(dir);
    this.queue = Promise.resolve();
    this.seq = 0;
  }

  write(entry) {
    const record = {
      id: `ev-${Date.now().toString(36)}-${(++this.seq).toString(36)}-${crypto.randomBytes(2).toString('hex')}`,
      ts: new Date().toISOString(),
      ...entry
    };
    const line = `${JSON.stringify(record)}\n`;
    this.queue = this.queue.then(() => fs.promises.appendFile(this.file, line, { mode: 0o600 }))
      .catch((err) => { process.stderr.write(`audit write failed: ${err.message}\n`); });
    return record;
  }

  async flush() { await this.queue; }

  // Tail for the read-only /v1/log endpoint. Never mutates the file.
  tail(limit = 50) {
    let text = '';
    try { text = fs.readFileSync(this.file, 'utf8'); } catch { return []; }
    const lines = text.split('\n').filter(Boolean);
    const slice = lines.slice(Math.max(0, lines.length - Math.max(1, Math.min(limit, 500))));
    return slice.map((l) => { try { return JSON.parse(l); } catch { return { raw: l }; } }).reverse();
  }
}
