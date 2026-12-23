// Nova Desktop Agent - approvals.
// An effect op becomes a pending approval with a deadline. It runs only after an
// explicit "approve" from a paired client; with no answer it expires unexecuted.
import crypto from 'node:crypto';
import { classify, summarize } from './policy.mjs';

export class Approvals {
  constructor({ cfg, audit, execute }) {
    this.cfg = cfg;
    this.audit = audit;
    this.execute = execute; // (op, args) => Promise<result>
    this.items = new Map();
  }

  create({ op, args, client, ip, timeoutMs }) {
    if (classify(op) !== 'effect') throw new Error(`not an effect op: ${op}`);
    const id = `ap-${crypto.randomBytes(8).toString('hex')}`;
    const ttl = Math.max(1000, Number(timeoutMs) || this.cfg.approvalTimeoutMs);
    const now = Date.now();
    const item = {
      id,
      op,
      args,
      summary: summarize(op, args),
      requestedBy: { id: client.id, name: client.name },
      ip,
      status: 'pending',
      createdAt: new Date(now).toISOString(),
      expiresAt: new Date(now + ttl).toISOString(),
      decidedAt: null,
      decidedBy: null,
      result: null,
      error: null
    };
    this.items.set(id, item);
    this.audit.write({
      event: 'approval.requested', approvalId: id, op,
      client: client.id, clientName: client.name, ip, summary: item.summary, expiresAt: item.expiresAt
    });
    item.timer = setTimeout(() => {
      if (item.status !== 'pending') return;
      item.status = 'expired';
      item.decidedAt = new Date().toISOString();
      this.audit.write({ event: 'approval.expired', approvalId: id, op, client: client.id, ip, summary: item.summary });
      this.notify(item);
    }, ttl);
    item.timer.unref?.();
    return item;
  }

  get(id) { return this.items.get(id) || null; }

  list() {
    return [...this.items.values()]
      .filter((i) => i.status === 'pending')
      .map((i) => this.view(i));
  }

  view(item) {
    return {
      id: item.id, op: item.op, summary: item.summary, status: item.status,
      requestedBy: item.requestedBy, createdAt: item.createdAt, expiresAt: item.expiresAt,
      decidedAt: item.decidedAt, decidedBy: item.decidedBy,
      result: item.result, error: item.error
    };
  }

  async decide(id, decision, client, ip) {
    const item = this.items.get(id);
    if (!item) return { status: 404, body: { error: 'unknown_approval' } };
    if (item.status !== 'pending') {
      return { status: 409, body: { error: 'not_pending', status: item.status, approval: this.view(item) } };
    }
    if (decision !== 'approve' && decision !== 'deny') {
      return { status: 400, body: { error: 'bad_decision' } };
    }
    clearTimeout(item.timer);
    item.decidedAt = new Date().toISOString();
    item.decidedBy = { id: client.id, name: client.name };

    if (decision === 'deny') {
      item.status = 'denied';
      this.audit.write({ event: 'approval.denied', approvalId: id, op: item.op, client: client.id, clientName: client.name, ip, summary: item.summary });
      this.notify(item);
      return { status: 200, body: { approval: this.view(item) } };
    }

    item.status = 'running';
    this.audit.write({ event: 'approval.approved', approvalId: id, op: item.op, client: client.id, clientName: client.name, ip, summary: item.summary });
    const started = Date.now();
    try {
      item.result = await this.execute(item.op, item.args);
      item.status = 'executed';
      this.audit.write({
        event: 'op.executed', approvalId: id, op: item.op, client: client.id, ip,
        summary: item.summary, ok: true, durationMs: Date.now() - started,
        result: brief(item.result)
      });
    } catch (err) {
      item.status = 'failed';
      item.error = err.code ? `${err.code}: ${err.message}` : String(err.message || err);
      this.audit.write({
        event: 'op.failed', approvalId: id, op: item.op, client: client.id, ip,
        summary: item.summary, ok: false, durationMs: Date.now() - started, error: item.error
      });
    }
    this.notify(item);
    return { status: 200, body: { approval: this.view(item) } };
  }

  waiters = new Map();
  notify(item) {
    const list = this.waiters.get(item.id);
    if (!list) return;
    for (const fn of list) fn(item);
    this.waiters.delete(item.id);
  }

  waitFor(id, timeoutMs) {
    const item = this.items.get(id);
    if (!item) return Promise.resolve(null);
    if (item.status !== 'pending' && item.status !== 'running') return Promise.resolve(item);
    return new Promise((resolve) => {
      const list = this.waiters.get(id) || [];
      list.push(resolve);
      this.waiters.set(id, list);
      const timer = setTimeout(() => resolve(this.items.get(id) || null), Math.max(1000, timeoutMs));
      timer.unref?.();
    });
  }
}

function brief(result) {
  if (!result || typeof result !== 'object') return result;
  const out = { ...result };
  for (const key of ['stdout', 'stderr', 'content']) {
    if (typeof out[key] === 'string' && out[key].length > 2000) out[key] = `${out[key].slice(0, 2000)}... (${out[key].length} chars)`;
  }
  return out;
}
