// Test client: plays the phone. Implements the protocol independently of the
// agent's own code (its own HKDF/HMAC/canonical-string code) so the tests check
// the protocol, not a shared helper.
import crypto from 'node:crypto';
import http from 'node:http';

export function request(port, method, pathWithQuery, { headers = {}, body = null, timeoutMs = 15000 } = {}) {
  const payload = body == null ? '' : (typeof body === 'string' ? body : JSON.stringify(body));
  return new Promise((resolve, reject) => {
    const req = http.request({
      host: '127.0.0.1', port, path: pathWithQuery, method,
      headers: {
        'content-type': 'application/json',
        'content-length': Buffer.byteLength(payload),
        ...headers
      },
      timeout: timeoutMs
    }, (res) => {
      let text = '';
      res.on('data', (d) => { text += d; });
      res.on('end', () => {
        let json = null;
        try { json = JSON.parse(text); } catch { /* non-json body */ }
        resolve({ status: res.statusCode, json, text });
      });
    });
    req.on('timeout', () => req.destroy(new Error('client timeout')));
    req.on('error', reject);
    req.end(payload);
  });
}

function pairKey(code, deviceId) {
  return Buffer.from(crypto.hkdfSync('sha256', Buffer.from(code.toUpperCase().replace(/[^A-Z0-9]/g, ''), 'utf8'),
    Buffer.from(deviceId, 'utf8'), Buffer.from('nova-desktop-pair-v1', 'utf8'), 32));
}

export class Phone {
  constructor(port) {
    this.port = port;
    this.id = null;
    this.secret = null;
    this.deviceId = null;
  }

  async info() {
    const res = await request(this.port, 'GET', '/v1/pairing/info');
    if (res.status !== 200) throw new Error(`pairing info failed: ${res.status} ${res.text}`);
    this.deviceId = res.json.deviceId;
    return res.json;
  }

  async pair(code, name = 'test-phone') {
    const info = await this.info();
    const clientNonce = crypto.randomBytes(16).toString('hex');
    const key = pairKey(code, info.deviceId);
    const proof = crypto.createHmac('sha256', key).update(`pair:${clientNonce}`).digest('hex');
    const res = await request(this.port, 'POST', '/v1/pair', { body: { code, clientName: name, clientNonce, proof } });
    if (res.status !== 200) return res;
    const sealed = res.json.sealed;
    const decipher = crypto.createDecipheriv('aes-256-gcm', key, Buffer.from(sealed.iv, 'base64'));
    decipher.setAAD(Buffer.from(clientNonce, 'utf8'));
    decipher.setAuthTag(Buffer.from(sealed.tag, 'base64'));
    const plain = Buffer.concat([decipher.update(Buffer.from(sealed.ct, 'base64')), decipher.final()]).toString('utf8');
    const payload = JSON.parse(plain);
    this.id = payload.clientId;
    this.secret = payload.clientSecret;
    this.deviceId = payload.deviceId;
    this.roots = payload.roots;
    return res;
  }

  sign(method, pathWithQuery, body, { ts = Date.now(), nonce = crypto.randomBytes(12).toString('hex') } = {}) {
    const qIndex = pathWithQuery.indexOf('?');
    const p = qIndex === -1 ? pathWithQuery : pathWithQuery.slice(0, qIndex);
    const q = qIndex === -1 ? '' : pathWithQuery.slice(qIndex + 1);
    const payload = body == null ? '' : (typeof body === 'string' ? body : JSON.stringify(body));
    const bodyHash = crypto.createHash('sha256').update(payload).digest('hex');
    const canonical = [method.toUpperCase(), p, q, String(ts), nonce, bodyHash].join('\n');
    const sig = crypto.createHmac('sha256', Buffer.from(this.secret, 'hex')).update(canonical).digest('hex');
    return {
      headers: { 'x-nova-client': this.id, 'x-nova-ts': String(ts), 'x-nova-nonce': nonce, 'x-nova-sig': sig },
      nonce
    };
  }

  async call(method, pathWithQuery, body = null, opts = {}) {
    const { headers } = this.sign(method, pathWithQuery, body, opts);
    return request(this.port, method, pathWithQuery, { headers: { ...headers, ...(opts.headers || {}) }, body });
  }
}
