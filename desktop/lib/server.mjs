// Nova Desktop Agent - HTTP server (LAN only, signed requests, approvals).
import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';
import crypto from 'node:crypto';
import { isLanAddress } from './net.mjs';
import { classify, resolveInRoots, PolicyError, summarize } from './policy.mjs';
import { Approvals } from './approvals.mjs';
import { runReadOp, runEffectOp } from './ops.mjs';
import { saveConfig } from './config.mjs';
import {
  generatePairingCode, normalizeCode, derivePairKey, clientProof, seal,
  safeEqualHex, safeEqualText, signRequest, newClientIdentity
} from './crypto.mjs';

const MAX_BODY = 2 * 1024 * 1024;
const AUTH_WINDOW_MS = 120 * 1000;
const NONCE_TTL_MS = 10 * 60 * 1000;
const PAIRING_TTL_MS = 5 * 60 * 1000;
const MAX_PAIRING_ATTEMPTS = 5;
const AUTH_FAIL_LIMIT = 20;
const AUTH_FAIL_WINDOW_MS = 5 * 60 * 1000;

function send(res, status, body, headers = {}) {
  const text = JSON.stringify(body ?? {});
  res.writeHead(status, {
    'content-type': 'application/json; charset=utf-8',
    'content-length': Buffer.byteLength(text),
    'cache-control': 'no-store',
    ...headers
  });
  res.end(text);
}

function readBody(req) {
  return new Promise((resolve, reject) => {
    let size = 0;
    const chunks = [];
    req.on('data', (chunk) => {
      size += chunk.length;
      if (size > MAX_BODY) {
        reject(new PolicyError('body_too_large', 'request body too large'));
        req.destroy();
        return;
      }
      chunks.push(chunk);
    });
    req.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')));
    req.on('error', reject);
  });
}

export function createNovaServer({ dir, cfg, audit, log = () => {} }) {
  const controlToken = crypto.randomBytes(24).toString('hex');
  fs.writeFileSync(path.join(dir, 'control.token'), `${controlToken}\n`, { mode: 0o600 });

  const state = {
    pairing: null,
    nonces: new Map(), // clientId -> Map(nonce -> expiresAt)
    authFails: new Map(), // ip -> { count, since }
    startedAt: Date.now()
  };

  const ctx = { cfg, audit };
  const approvals = new Approvals({
    cfg, audit,
    execute: (op, args) => runEffectOp(op, args, ctx)
  });

  function newPairingCode() {
    state.pairing = {
      code: generatePairingCode(),
      expiresAt: Date.now() + PAIRING_TTL_MS,
      attempts: 0,
      createdAt: new Date().toISOString()
    };
    return state.pairing;
  }

  function checkAuth(req, rawBody, url) {
    const clientId = req.headers['x-nova-client'];
    const ts = req.headers['x-nova-ts'];
    const nonce = req.headers['x-nova-nonce'];
    const sig = req.headers['x-nova-sig'];
    if (!clientId || !ts || !nonce || !sig) return { ok: false, reason: 'missing_auth_headers' };
    const client = cfg.clients.find((c) => c.id === clientId);
    if (!client) return { ok: false, reason: 'unknown_client' };
    const tsNum = Number(ts);
    if (!Number.isFinite(tsNum) || Math.abs(Date.now() - tsNum) > AUTH_WINDOW_MS) {
      return { ok: false, reason: 'stale_timestamp', client };
    }
    if (typeof nonce !== 'string' || !/^[a-f0-9]{16,64}$/i.test(nonce)) {
      return { ok: false, reason: 'bad_nonce', client };
    }
    let seen = state.nonces.get(clientId);
    if (!seen) { seen = new Map(); state.nonces.set(clientId, seen); }
    if (seen.has(nonce)) return { ok: false, reason: 'replayed_nonce', client };

    // HMAC verification needs the shared key itself; the config file holding it
    // is mode 0600 and is excluded from the reachable folders.
    if (!client.key) return { ok: false, reason: 'client_key_missing', client };
    const expected = signRequest(client.key, req.method, url, ts, nonce, rawBody);
    if (!safeEqualText(expected, String(sig))) return { ok: false, reason: 'bad_signature', client };

    seen.set(nonce, Date.now() + NONCE_TTL_MS);
    if (seen.size > 500) {
      const now = Date.now();
      for (const [key, exp] of seen) if (exp < now) seen.delete(key);
    }
    return { ok: true, client };
  }

  function rateLimited(ip) {
    const entry = state.authFails.get(ip);
    if (!entry) return false;
    if (Date.now() - entry.since > AUTH_FAIL_WINDOW_MS) { state.authFails.delete(ip); return false; }
    return entry.count >= AUTH_FAIL_LIMIT;
  }

  function noteAuthFail(ip) {
    const entry = state.authFails.get(ip);
    if (!entry || Date.now() - entry.since > AUTH_FAIL_WINDOW_MS) {
      state.authFails.set(ip, { count: 1, since: Date.now() });
    } else {
      entry.count += 1;
    }
  }

  async function handlePair(req, res, ip, rawBody) {
    if (rateLimited(ip)) {
      audit.write({ event: 'pair.rate_limited', ip, ok: false });
      return send(res, 429, { error: 'too_many_attempts' });
    }
    let body;
    try { body = JSON.parse(rawBody || '{}'); } catch { return send(res, 400, { error: 'bad_json' }); }
    const pending = state.pairing;
    const clientNonce = typeof body.clientNonce === 'string' ? body.clientNonce : '';
    const suppliedCode = normalizeCode(body.code);

    if (!pending || Date.now() > pending.expiresAt) {
      noteAuthFail(ip);
      audit.write({ event: 'pair.rejected', ip, reason: 'no_active_code', ok: false });
      return send(res, 403, { error: 'no_active_code', hint: 'run `nova-desktop pair` on the computer' });
    }
    if (pending.attempts >= MAX_PAIRING_ATTEMPTS) {
      state.pairing = null;
      noteAuthFail(ip);
      audit.write({ event: 'pair.rejected', ip, reason: 'code_burned', ok: false });
      return send(res, 403, { error: 'code_burned', hint: 'too many wrong codes; ask for a new code' });
    }
    if (suppliedCode !== pending.code) {
      pending.attempts += 1;
      noteAuthFail(ip);
      audit.write({ event: 'pair.rejected', ip, reason: 'wrong_code', attempts: pending.attempts, ok: false });
      return send(res, 403, { error: 'wrong_code', attemptsLeft: Math.max(0, MAX_PAIRING_ATTEMPTS - pending.attempts) });
    }

    const pairKey = derivePairKey(pending.code, cfg.deviceId);
    const expectedProof = clientProof(pairKey, clientNonce);
    if (!safeEqualHex(expectedProof, body.proof)) {
      pending.attempts += 1;
      noteAuthFail(ip);
      audit.write({ event: 'pair.rejected', ip, reason: 'bad_proof', ok: false });
      return send(res, 403, { error: 'bad_proof' });
    }

    // One code, one client.
    state.pairing = null;
    const identity = newClientIdentity();
    const name = String(body.clientName || 'phone').slice(0, 60);
    const client = {
      id: identity.id,
      name,
      key: identity.secret, // the shared key; never returned again after pairing
      pairedAt: new Date().toISOString(),
      lastSeenAt: new Date().toISOString()
    };
    cfg.clients.push(client);
    saveConfig(cfg, dir);
    audit.write({ event: 'pair.ok', client: client.id, clientName: name, ip, ok: true });

    const payload = JSON.stringify({
      clientId: client.id,
      clientSecret: identity.secret,
      deviceId: cfg.deviceId,
      deviceName: cfg.deviceName,
      roots: cfg.roots
    });
    return send(res, 200, { sealed: seal(pairKey, payload, clientNonce) });
  }

  async function route(req, res, ip, url, rawBody) {
    const { pathname, searchParams } = url;

    // --- unauthenticated, loopback-only control channel (local CLI) ---
    if (pathname === '/v1/pairing/code' && req.method === 'POST') {
      if (!isLoopback(ip)) return send(res, 403, { error: 'loopback_only' });
      if (!safeEqualText(String(req.headers['x-nova-control'] || ''), controlToken)) {
        audit.write({ event: 'control.rejected', ip, reason: 'bad_control_token', ok: false });
        return send(res, 401, { error: 'bad_control_token' });
      }
      const pairing = newPairingCode();
      audit.write({ event: 'pair.code_issued', ip, ok: true, expiresAt: new Date(pairing.expiresAt).toISOString() });
      return send(res, 200, {
        code: pairing.code,
        expiresAt: new Date(pairing.expiresAt).toISOString(),
        deviceName: cfg.deviceName,
        port: cfg.port,
        roots: cfg.roots
      });
    }

    if (pathname === '/v1/pairing/info' && req.method === 'GET') {
      // Public on the LAN: lets the phone derive the pairing key before it pairs.
      // No secret is in here.
      return send(res, 200, {
        deviceId: cfg.deviceId,
        deviceName: cfg.deviceName,
        port: cfg.port,
        pairingActive: Boolean(state.pairing && Date.now() < state.pairing.expiresAt)
      });
    }

    if (pathname === '/v1/pair' && req.method === 'POST') {
      return handlePair(req, res, ip, rawBody);
    }

    // --- everything else needs a signed request from a paired client ---
    if (rateLimited(ip)) {
      audit.write({ event: 'request.rate_limited', ip, path: pathname, ok: false });
      return send(res, 429, { error: 'too_many_attempts' });
    }
    const auth = checkAuth(req, rawBody, req.url);
    if (!auth.ok) {
      noteAuthFail(ip);
      audit.write({
        event: 'request.rejected', ip, method: req.method, path: pathname,
        reason: auth.reason, client: auth.client ? auth.client.id : null, ok: false
      });
      return send(res, 401, { error: 'unauthorized', reason: auth.reason });
    }
    const client = auth.client;
    client.lastSeenAt = new Date().toISOString();

    try {
      if (pathname === '/v1/hello' && req.method === 'GET') {
        return send(res, 200, {
          deviceId: cfg.deviceId, deviceName: cfg.deviceName, platform: process.platform,
          roots: cfg.roots, approvalTimeoutMs: cfg.approvalTimeoutMs, you: { id: client.id, name: client.name }
        });
      }

      if (pathname === '/v1/op' && req.method === 'POST') {
        let body;
        try { body = JSON.parse(rawBody || '{}'); } catch { return send(res, 400, { error: 'bad_json' }); }
        const op = String(body.op || '');
        const args = body.args && typeof body.args === 'object' ? body.args : {};
        const kind = classify(op);
        if (kind === 'unknown') return send(res, 400, { error: 'unknown_op', op });

        if (kind === 'read') {
          const started = Date.now();
          try {
            const result = await runReadOp(op, args, ctx);
            audit.write({ event: 'op.read', op, client: client.id, clientName: client.name, ip, ok: true, durationMs: Date.now() - started, args: safeArgs(args) });
            return send(res, 200, { ok: true, op, result });
          } catch (err) {
            const message = err.code ? `${err.code}: ${err.message}` : String(err.message || err);
            audit.write({ event: 'op.read', op, client: client.id, clientName: client.name, ip, ok: false, error: message, args: safeArgs(args) });
            return send(res, err.code === 'outside_roots' || err.code === 'denied_path' ? 403 : 400, { error: err.code || 'failed', message });
          }
        }

        // Effect op: pre-check the arguments so the phone is not asked to approve
        // a call that could never run.
        if (op === 'proc.run') {
          const argv = args.argv;
          const okArgv = Array.isArray(argv) && argv.length > 0 &&
            argv.every((a) => typeof a === 'string' && a !== '');
          if (!okArgv) {
            audit.write({ event: 'op.rejected', op, client: client.id, ip, ok: false, error: 'bad_args: argv must be a non-empty array of strings' });
            return send(res, 400, { error: 'bad_args', message: 'argv must be a non-empty array of strings (no shell strings)' });
          }
        }
        try {
          if (typeof args.path === 'string') resolveInRoots(cfg.roots, args.path);
          if (typeof args.cwd === 'string') resolveInRoots(cfg.roots, args.cwd);
        } catch (err) {
          audit.write({ event: 'op.rejected', op, client: client.id, ip, ok: false, error: `${err.code}: ${err.message}` });
          return send(res, 403, { error: err.code || 'denied_path', message: err.message });
        }

        const item = approvals.create({ op, args, client, ip, timeoutMs: body.timeoutMs });
        const wantWait = searchParams.get('wait') === '1';
        if (!wantWait) {
          return send(res, 202, {
            status: 'pending', approval_id: item.id, summary: item.summary,
            expires_at: item.expiresAt, poll: `/v1/approvals/${item.id}`
          });
        }
        const done = await approvals.waitFor(item.id, Number(body.timeoutMs) || cfg.approvalTimeoutMs);
        return send(res, 200, { approval: approvals.view(done) });
      }

      if (pathname === '/v1/approvals' && req.method === 'GET') {
        return send(res, 200, { pending: approvals.list() });
      }

      const match = pathname.match(/^\/v1\/approvals\/([A-Za-z0-9-]+)$/);
      if (match) {
        const id = match[1];
        if (req.method === 'GET') {
          const item = approvals.get(id);
          if (!item) return send(res, 404, { error: 'unknown_approval' });
          const wait = searchParams.get('wait');
          if (wait === '1' && (item.status === 'pending' || item.status === 'running')) {
            const done = await approvals.waitFor(id, Number(searchParams.get('timeoutMs')) || cfg.approvalTimeoutMs);
            return send(res, 200, { approval: approvals.view(done) });
          }
          return send(res, 200, { approval: approvals.view(item) });
        }
        if (req.method === 'POST') {
          let body;
          try { body = JSON.parse(rawBody || '{}'); } catch { return send(res, 400, { error: 'bad_json' }); }
          const outcome = await approvals.decide(id, String(body.decision || ''), client, ip);
          return send(res, outcome.status, outcome.body);
        }
      }

      if (['/v1/sys', '/v1/fs/list', '/v1/fs/read', '/v1/fs/stat', '/v1/log'].includes(pathname) && req.method === 'GET') {
        const args = Object.fromEntries(searchParams.entries());
        const op = pathname === '/v1/sys' ? 'sys.info'
          : pathname === '/v1/log' ? 'log.tail'
            : pathname.replace('/v1/', '').replace('/', '.');
        const started = Date.now();
        try {
          const result = await runReadOp(op, args, ctx);
          audit.write({ event: 'op.read', op, client: client.id, clientName: client.name, ip, ok: true, durationMs: Date.now() - started, args: safeArgs(args) });
          return send(res, 200, { ok: true, op, result });
        } catch (err) {
          const message = err.code ? `${err.code}: ${err.message}` : String(err.message || err);
          audit.write({ event: 'op.read', op, client: client.id, clientName: client.name, ip, ok: false, error: message, args: safeArgs(args) });
          return send(res, err.code === 'outside_roots' || err.code === 'denied_path' ? 403 : 400, { error: err.code || 'failed', message });
        }
      }

      return send(res, 404, { error: 'not_found', path: pathname });
    } catch (err) {
      audit.write({ event: 'request.error', ip, path: pathname, client: client.id, error: String(err && err.message || err), ok: false });
      return send(res, 500, { error: 'internal', message: String(err && err.message || err) });
    }
  }

  const handler = (req, res) => {
    const started = Date.now();
    const ip = req.socket.remoteAddress || '';
    if (!isLanAddress(ip)) {
      // Defence in depth: even if the bind address is wide, a non-LAN peer gets nothing.
      audit.write({ event: 'request.rejected', ip, method: req.method, path: req.url, reason: 'not_lan', ok: false });
      send(res, 403, { error: 'not_lan' });
      return;
    }
    readBody(req).then((rawBody) => {
      let url;
      try { url = new URL(req.url, `http://${req.headers.host || 'localhost'}`); }
      catch { return send(res, 400, { error: 'bad_url' }); }
      return route(req, res, ip, url, rawBody).finally(() => {
        audit.write({
          event: 'request', ip, method: req.method, path: url.pathname,
          status: res.statusCode, durationMs: Date.now() - started
        });
      });
    }).catch((err) => {
      audit.write({ event: 'request.rejected', ip, method: req.method, path: req.url, reason: err.code || 'body_error', ok: false });
      send(res, err.code === 'body_too_large' ? 413 : 400, { error: err.code || 'body_error' });
    });
  };

  return { handler, approvals, state, controlToken, newPairingCode };
}

function isLoopback(ip) {
  const a = ip.startsWith('::ffff:') ? ip.slice(7) : ip;
  return a === '127.0.0.1' || a === '::1' || a.startsWith('127.');
}

function safeArgs(args) {
  const out = {};
  for (const [key, value] of Object.entries(args || {})) {
    if (key === 'content') out.contentBytes = Buffer.byteLength(String(value));
    else out[key] = value;
  }
  return out;
}
