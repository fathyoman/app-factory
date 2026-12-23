// End-to-end tests for the Nova Desktop Agent.
// Every test drives the real HTTP server through the real protocol.
// Run: node desktop/test/run-tests.mjs
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import net from 'node:net';
import crypto from 'node:crypto';
import { spawn, spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { Phone, request } from './client.mjs';
import { isLanAddress } from '../lib/net.mjs';
import { resolveInRoots } from '../lib/policy.mjs';

const ENTRY = fileURLToPath(new URL('../nova-desktop.mjs', import.meta.url));
const results = [];

function record(name, passed, detail) {
  results.push({ name, passed, detail });
  console.log(`${passed ? 'PASS' : 'FAIL'}  ${name}${passed ? '' : `  -> ${detail}`}`);
}

function check(name, fn) {
  try {
    const value = fn();
    record(name, value === true, `got ${JSON.stringify(value)}`);
  } catch (err) {
    record(name, false, String(err && err.message || err));
  }
}

async function checkAsync(name, fn) {
  try {
    const value = await fn();
    record(name, value === true, `got ${JSON.stringify(value)}`);
  } catch (err) {
    record(name, false, String(err && err.message || err));
  }
}

function freePort() {
  return new Promise((resolve, reject) => {
    const srv = net.createServer();
    srv.once('error', reject);
    srv.listen(0, '127.0.0.1', () => {
      const { port } = srv.address();
      srv.close(() => resolve(port));
    });
  });
}

function sleep(ms) { return new Promise((r) => setTimeout(r, ms)); }

function readAudit(dir) {
  try {
    return fs.readFileSync(path.join(dir, 'audit.jsonl'), 'utf8').split('\n').filter(Boolean).map((l) => JSON.parse(l));
  } catch { return []; }
}

async function waitForServer(port, timeoutMs = 15000) {
  const started = Date.now();
  while (Date.now() - started < timeoutMs) {
    try {
      const res = await request(port, 'GET', '/v1/pairing/info', { timeoutMs: 1000 });
      if (res.status === 200) return true;
    } catch { /* not up yet */ }
    await sleep(150);
  }
  throw new Error('server did not start');
}

async function main() {
  const tmp = fs.mkdtempSync(path.join(os.tmpdir(), 'nova-desktop-test-'));
  const dataDir = path.join(tmp, 'data');
  const rootDir = path.join(tmp, 'root');
  const outsideDir = path.join(tmp, 'outside');
  fs.mkdirSync(dataDir, { recursive: true });
  fs.mkdirSync(rootDir, { recursive: true });
  fs.mkdirSync(outsideDir, { recursive: true });
  fs.writeFileSync(path.join(rootDir, 'hello.txt'), 'hello from the test root\n');
  fs.writeFileSync(path.join(rootDir, 'sub'), '');
  fs.rmSync(path.join(rootDir, 'sub'));
  fs.mkdirSync(path.join(rootDir, 'sub'));
  fs.writeFileSync(path.join(outsideDir, 'secret.txt'), 'outside the jail\n');
  try { fs.symlinkSync(outsideDir, path.join(rootDir, 'escape'), 'dir'); } catch { /* windows may need admin */ }

  const port = await freePort();
  const child = spawn(process.execPath, [ENTRY, 'serve', '--dir', dataDir, '--port', String(port),
    '--bind', '127.0.0.1', '--roots', rootDir], { stdio: ['ignore', 'pipe', 'pipe'] });
  let serverOut = '';
  child.stdout.on('data', (d) => { serverOut += d; });
  child.stderr.on('data', (d) => { serverOut += d; });

  const cleanup = () => {
    try { child.kill('SIGKILL'); } catch { /* gone */ }
  };

  try {
    await waitForServer(port);
    const controlToken = fs.readFileSync(path.join(dataDir, 'control.token'), 'utf8').trim();

    const newCode = async () => {
      const res = await request(port, 'POST', '/v1/pairing/code', { headers: { 'x-nova-control': controlToken }, body: {} });
      if (res.status !== 200) throw new Error(`code issue failed: ${res.status} ${res.text}`);
      return res.json.code;
    };

    // ---------- (a) pairing by code ----------
    const phone = new Phone(port);
    const code = await newCode();
    const pairRes = await phone.pair(code, 'test-phone');
    record('a1 pairing with the displayed code succeeds', pairRes.status === 200 && phone.id && phone.secret,
      `${pairRes.status} ${pairRes.text}`);
    const hello = await phone.call('GET', '/v1/hello');
    record('a2 the shared key signs requests that the agent accepts',
      hello.status === 200 && hello.json.deviceName === os.hostname(), `${hello.status} ${hello.text}`);

    // ---------- (b) unauthenticated / unsigned requests are rejected ----------
    const noAuth = await request(port, 'GET', '/v1/hello');
    record('b1 request with no token is rejected', noAuth.status === 401 && noAuth.json.error === 'unauthorized', `${noAuth.status} ${noAuth.text}`);

    const badSig = await request(port, 'GET', '/v1/hello', { headers: {
      'x-nova-client': phone.id, 'x-nova-ts': String(Date.now()),
      'x-nova-nonce': crypto.randomBytes(8).toString('hex'), 'x-nova-sig': 'ab'.repeat(32)
    } });
    record('b2 forged signature is rejected', badSig.status === 401 && badSig.json.reason === 'bad_signature', `${badSig.status} ${badSig.text}`);

    const signed = phone.sign('GET', '/v1/hello', null);
    const first = await request(port, 'GET', '/v1/hello', { headers: signed.headers });
    const replay = await request(port, 'GET', '/v1/hello', { headers: signed.headers });
    record('b3 replayed request is rejected', first.status === 200 && replay.status === 401 && replay.json.reason === 'replayed_nonce',
      `${first.status}/${replay.status} ${replay.text}`);

    const stale = phone.sign('GET', '/v1/hello', null, { ts: Date.now() - 10 * 60 * 1000 });
    const staleRes = await request(port, 'GET', '/v1/hello', { headers: stale.headers });
    record('b4 stale timestamp is rejected', staleRes.status === 401 && staleRes.json.reason === 'stale_timestamp', `${staleRes.status} ${staleRes.text}`);

    await newCode(); // the first code was consumed by the successful pairing
    const wrongCode = await new Phone(port).pair('ZZZZZZZZ', 'intruder');
    record('b5 wrong pairing code is rejected', wrongCode.status === 403 && wrongCode.json.error === 'wrong_code', `${wrongCode.status} ${wrongCode.text}`);

    const foreignClient = await request(port, 'GET', '/v1/hello', { headers: {
      'x-nova-client': 'cl-000000000000', 'x-nova-ts': String(Date.now()),
      'x-nova-nonce': crypto.randomBytes(8).toString('hex'), 'x-nova-sig': 'ab'.repeat(32)
    } });
    record('b6 unknown client id is rejected', foreignClient.status === 401 && foreignClient.json.reason === 'unknown_client', `${foreignClient.status} ${foreignClient.text}`);

    // ---------- (c) read-only work needs no approval, inside the roots only ----------
    const list = await phone.call('GET', `/v1/fs/list?path=${encodeURIComponent(rootDir)}`);
    record('c1 listing a folder inside the roots works without approval', list.status === 200 && list.json.result.entries.some((e) => e.name === 'hello.txt'), `${list.status} ${list.text}`);

    const read = await phone.call('GET', `/v1/fs/read?path=${encodeURIComponent(path.join(rootDir, 'hello.txt'))}`);
    record('c2 reading a file inside the roots works without approval',
      read.status === 200 && read.json.result.content.includes('hello from the test root'), `${read.status} ${read.text}`);

    const outside = await phone.call('GET', `/v1/fs/read?path=${encodeURIComponent(path.join(outsideDir, 'secret.txt'))}`);
    record('c3 reading outside the roots is refused', outside.status === 403 && outside.json.error === 'outside_roots', `${outside.status} ${outside.text}`);

    const dotdot = await phone.call('GET', `/v1/fs/read?path=${encodeURIComponent(path.join(rootDir, '..', 'outside', 'secret.txt'))}`);
    record('c4 ".." cannot climb out of the roots', dotdot.status === 403, `${dotdot.status} ${dotdot.text}`);

    if (fs.existsSync(path.join(rootDir, 'escape'))) {
      const link = await phone.call('GET', `/v1/fs/read?path=${encodeURIComponent(path.join(rootDir, 'escape', 'secret.txt'))}`);
      record('c5 a symlink inside a root cannot point outside it', link.status === 403, `${link.status} ${link.text}`);
    } else {
      record('c5 a symlink inside a root cannot point outside it', true, 'skipped: cannot create symlink here');
    }

    // ---------- (d) effect ops wait for an explicit approval ----------
    const target = path.join(rootDir, 'written-by-phone.txt');
    const writeOp = await phone.call('POST', '/v1/op', { op: 'fs.write', args: { path: target, content: 'approved write\n' } });
    record('d1 an effect op is not executed on request',
      writeOp.status === 202 && writeOp.json.status === 'pending' && !fs.existsSync(target), `${writeOp.status} ${writeOp.text}`);
    const approvalId = writeOp.json.approval_id;
    record('d2 the approval shows the exact action', typeof writeOp.json.summary === 'string' && writeOp.json.summary.includes(target), writeOp.json.summary);

    const pendingList = await phone.call('GET', '/v1/approvals');
    record('d3 the pending approval is listed for the phone',
      pendingList.status === 200 && pendingList.json.pending.some((a) => a.id === approvalId), `${pendingList.status} ${pendingList.text}`);

    const approve = await phone.call('POST', `/v1/approvals/${approvalId}`, { decision: 'approve' });
    record('d4 approving executes the op',
      approve.status === 200 && approve.json.approval.status === 'executed' &&
      fs.existsSync(target) && fs.readFileSync(target, 'utf8') === 'approved write\n', `${approve.status} ${approve.text}`);

    const deniedTarget = path.join(rootDir, 'never-written.txt');
    const deniedOp = await phone.call('POST', '/v1/op', { op: 'fs.write', args: { path: deniedTarget, content: 'nope\n' } });
    const deny = await phone.call('POST', `/v1/approvals/${deniedOp.json.approval_id}`, { decision: 'deny' });
    record('d5 denying leaves the machine untouched',
      deny.status === 200 && deny.json.approval.status === 'denied' && !fs.existsSync(deniedTarget), `${deny.status} ${deny.text}`);

    const expiredTarget = path.join(rootDir, 'expired.txt');
    const expiredOp = await phone.call('POST', '/v1/op', { op: 'fs.write', args: { path: expiredTarget, content: 'late\n' }, timeoutMs: 1200 });
    let expiredView = null;
    const waitStart = Date.now();
    while (Date.now() - waitStart < 8000) {
      const poll = await phone.call('GET', `/v1/approvals/${expiredOp.json.approval_id}`);
      if (poll.json && poll.json.approval && poll.json.approval.status !== 'pending') { expiredView = poll.json.approval; break; }
      await sleep(200);
    }
    record('d6 no answer in time = expired, never executed',
      expiredView && expiredView.status === 'expired' && !fs.existsSync(expiredTarget), JSON.stringify(expiredView));

    const lateApprove = await phone.call('POST', `/v1/approvals/${expiredOp.json.approval_id}`, { decision: 'approve' });
    record('d7 approving after expiry does nothing',
      lateApprove.status === 409 && !fs.existsSync(expiredTarget), `${lateApprove.status} ${lateApprove.text}`);

    const deleteOp = await phone.call('POST', '/v1/op', { op: 'fs.delete', args: { path: target } });
    await phone.call('POST', `/v1/approvals/${deleteOp.json.approval_id}`, { decision: 'approve' });
    record('d8 an approved delete really deletes', !fs.existsSync(target), `target exists: ${fs.existsSync(target)}`);

    // ---------- (e) a real command runs and returns its output ----------
    const runOp = await phone.call('POST', '/v1/op', { op: 'proc.run', args: {
      argv: [process.execPath, '-e', 'process.stdout.write("nova-ok"); process.stderr.write("err-ok")']
    } });
    const runDone = await phone.call('POST', `/v1/approvals/${runOp.json.approval_id}`, { decision: 'approve' });
    const runResult = runDone.json && runDone.json.approval && runDone.json.approval.result;
    record('e1 an approved command runs and returns stdout, stderr and exit code',
      runResult && runResult.exitCode === 0 && runResult.stdout === 'nova-ok' && runResult.stderr === 'err-ok',
      JSON.stringify(runResult));

    const shellOp = await phone.call('POST', '/v1/op', { op: 'proc.run', args: {
      argv: [process.execPath, '-e', 'process.stdout.write(process.argv[1])', 'a && echo pwned']
    } });
    const shellDone = await phone.call('POST', `/v1/approvals/${shellOp.json.approval_id}`, { decision: 'approve' });
    const shellResult = shellDone.json && shellDone.json.approval && shellDone.json.approval.result;
    record('e2 arguments are never parsed by a shell',
      shellResult && shellResult.stdout === 'a && echo pwned', JSON.stringify(shellResult && shellResult.stdout));

    const badArgv = await phone.call('POST', '/v1/op', { op: 'proc.run', args: { argv: 'rm -rf /' } });
    record('e3 a command string instead of argv is refused', badArgv.status === 400 && badArgv.json.error === 'bad_args', `${badArgv.status} ${badArgv.text}`);

    const unknown = await phone.call('POST', '/v1/op', { op: 'fs.teleport', args: {} });
    record('e4 unknown ops are refused', unknown.status === 400 && unknown.json.error === 'unknown_op', `${unknown.status} ${unknown.text}`);

    // ---------- (f) the audit log ----------
    await sleep(300);
    const audit = readAudit(dataDir);
    const events = new Set(audit.map((e) => e.event));
    record('f1 audit log exists and records the pairing',
      fs.existsSync(path.join(dataDir, 'audit.jsonl')) && events.has('pair.ok'), [...events].join(','));
    record('f2 rejected requests are logged with a reason',
      audit.some((e) => e.event === 'request.rejected' && e.reason === 'bad_signature') &&
      audit.some((e) => e.event === 'pair.rejected' && e.reason === 'wrong_code'), 'missing rejection entries');
    record('f3 approvals and executions are logged',
      events.has('approval.requested') && events.has('approval.approved') && events.has('op.executed') && events.has('approval.expired'),
      [...events].join(','));
    const executed = audit.find((e) => e.event === 'op.executed' && e.op === 'proc.run');
    record('f4 the log says what ran, who asked and what came back',
      Boolean(executed && executed.client === phone.id && executed.summary && executed.result && executed.result.exitCode === 0),
      JSON.stringify(executed));
    record('f5 the log is not reachable through the file API',
      (await phone.call('GET', `/v1/fs/read?path=${encodeURIComponent(path.join(dataDir, 'config.json'))}`)).status === 403,
      'config readable');

    // ---------- pairing code burns after repeated wrong guesses ----------
    const burnCode = await newCode();
    let lastStatus = 0;
    for (let i = 0; i < 5; i++) {
      const res = await new Phone(port).pair('AAAAAAAA', 'bruteforce');
      lastStatus = res.status;
    }
    const afterBurn = await new Phone(port).pair(burnCode, 'late-phone');
    record('g1 the code burns after 5 wrong guesses', lastStatus === 403 && afterBurn.status === 403, `${lastStatus}/${afterBurn.status} ${afterBurn.text}`);

    // ---------- unit checks on the guards themselves ----------
    check('h1 public addresses are not LAN', () => isLanAddress('8.8.8.8') === false && isLanAddress('203.0.113.9') === false);
    check('h2 private ranges are LAN', () => isLanAddress('192.168.1.20') && isLanAddress('10.0.0.5') &&
      isLanAddress('172.20.1.1') && isLanAddress('127.0.0.1') && isLanAddress('::1') && isLanAddress('fe80::1'));
    check('h3 172.32 is not private', () => isLanAddress('172.32.0.1') === false);
    check('h4 the jail rejects ".."', () => {
      let threw = false;
      try { resolveInRoots([rootDir], path.join(rootDir, '..', 'outside')); } catch { threw = true; }
      return threw;
    });

    // ---------- background start / stop, autostart ----------
    const daemonDir = path.join(tmp, 'daemon-data');
    const daemonPort = await freePort();
    const startRes = spawnSync(process.execPath, [ENTRY, 'start', '--dir', daemonDir, '--port', String(daemonPort), '--roots', rootDir],
      { encoding: 'utf8', timeout: 30000 });
    const statusRes = spawnSync(process.execPath, [ENTRY, 'status', '--dir', daemonDir], { encoding: 'utf8', timeout: 20000 });
    record('i1 it starts in the background and reports it is running',
      /started in the background/.test(startRes.stdout) && /running: yes/.test(statusRes.stdout),
      `${startRes.stdout}${startRes.stderr}`);
    const daemonUp = await waitForServer(daemonPort).then(() => true).catch(() => false);
    record('i2 the background process really serves', daemonUp, 'no answer on the port');
    const stopRes = spawnSync(process.execPath, [ENTRY, 'stop', '--dir', daemonDir], { encoding: 'utf8', timeout: 20000 });
    const statusAfter = spawnSync(process.execPath, [ENTRY, 'status', '--dir', daemonDir], { encoding: 'utf8', timeout: 20000 });
    record('i3 stop really stops it', /stopped/.test(stopRes.stdout) && /running: no/.test(statusAfter.stdout),
      `${stopRes.stdout}${statusAfter.stdout}`);

    const homeDir = path.join(tmp, 'fakehome');
    fs.mkdirSync(homeDir, { recursive: true });
    const autoEnv = { ...process.env, HOME: homeDir, XDG_CONFIG_HOME: path.join(homeDir, '.config') };
    const autoOn = spawnSync(process.execPath, [ENTRY, 'autostart', 'enable', '--dir', daemonDir], { encoding: 'utf8', timeout: 20000, env: autoEnv });
    const unitPath = path.join(homeDir, '.config', 'systemd', 'user', 'nova-desktop.service');
    const xdgPath = path.join(homeDir, '.config', 'autostart', 'nova-desktop.desktop');
    const autoFile = fs.existsSync(unitPath) ? unitPath : xdgPath;
    record('j1 autostart installs a per-user startup entry',
      fs.existsSync(autoFile) && /nova-desktop\.mjs/.test(fs.readFileSync(autoFile, 'utf8')),
      `${autoOn.stdout}${autoOn.stderr}`);
    spawnSync(process.execPath, [ENTRY, 'autostart', 'disable', '--dir', daemonDir], { encoding: 'utf8', timeout: 20000, env: autoEnv });
    record('j2 autostart can be removed again', !fs.existsSync(unitPath) && !fs.existsSync(xdgPath), 'files left behind');
  } finally {
    cleanup();
  }

  const failed = results.filter((r) => !r.passed);
  console.log('');
  console.log(`--- ${results.length - failed.length}/${results.length} passed`);
  if (failed.length) {
    console.log('failed:');
    for (const f of failed) console.log(`  - ${f.name}: ${f.detail}`);
  }
  if (process.env.NOVA_TEST_KEEP) console.log(`artifacts: ${tmp}`);
  else fs.rmSync(tmp, { recursive: true, force: true });
  process.exit(failed.length ? 1 : 0);
}

main().catch((err) => {
  console.error(err && err.stack || String(err));
  process.exit(1);
});
