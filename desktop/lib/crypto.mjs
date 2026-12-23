// Nova Desktop Agent - pairing, key derivation and request signing.
// No third-party crypto: node:crypto only.
import crypto from 'node:crypto';

// No 0/O/1/I: the code is read off a screen and typed on a phone.
export const CODE_ALPHABET = 'ABCDEFGHJKLMNPQRSTUVWXYZ23456789';
export const CODE_LENGTH = 8;

export function generatePairingCode() {
  const bytes = crypto.randomBytes(CODE_LENGTH);
  let out = '';
  for (let i = 0; i < CODE_LENGTH; i++) out += CODE_ALPHABET[bytes[i] % CODE_ALPHABET.length];
  return out;
}

export function normalizeCode(code) {
  return String(code || '').toUpperCase().replace(/[^A-Z0-9]/g, '');
}

// The pairing key is derived from the one-time code. Nothing secret crosses the
// wire in the clear: the client secret is sealed with this key.
export function derivePairKey(code, deviceId) {
  return Buffer.from(crypto.hkdfSync('sha256', Buffer.from(normalizeCode(code), 'utf8'),
    Buffer.from(String(deviceId), 'utf8'), Buffer.from('nova-desktop-pair-v1', 'utf8'), 32));
}

export function seal(key, plaintext, aad) {
  const iv = crypto.randomBytes(12);
  const cipher = crypto.createCipheriv('aes-256-gcm', key, iv);
  if (aad) cipher.setAAD(Buffer.from(aad, 'utf8'));
  const ct = Buffer.concat([cipher.update(Buffer.from(plaintext, 'utf8')), cipher.final()]);
  return { iv: iv.toString('base64'), ct: ct.toString('base64'), tag: cipher.getAuthTag().toString('base64') };
}

export function open(key, sealed, aad) {
  const decipher = crypto.createDecipheriv('aes-256-gcm', key, Buffer.from(sealed.iv, 'base64'));
  if (aad) decipher.setAAD(Buffer.from(aad, 'utf8'));
  decipher.setAuthTag(Buffer.from(sealed.tag, 'base64'));
  return Buffer.concat([decipher.update(Buffer.from(sealed.ct, 'base64')), decipher.final()]).toString('utf8');
}

export function clientProof(pairKey, clientNonce) {
  return crypto.createHmac('sha256', pairKey).update(`pair:${clientNonce}`).digest('hex');
}

export function sha256Hex(value) {
  return crypto.createHash('sha256').update(value).digest('hex');
}

export function safeEqualHex(a, b) {
  const ba = Buffer.from(String(a || ''), 'hex');
  const bb = Buffer.from(String(b || ''), 'hex');
  if (ba.length !== bb.length || ba.length === 0) return false;
  return crypto.timingSafeEqual(ba, bb);
}

export function safeEqualText(a, b) {
  const ba = Buffer.from(String(a || ''), 'utf8');
  const bb = Buffer.from(String(b || ''), 'utf8');
  if (ba.length !== bb.length || ba.length === 0) return false;
  return crypto.timingSafeEqual(ba, bb);
}

// Canonical string a client signs: everything that changes the meaning of the call.
export function canonicalRequest(method, pathWithQuery, ts, nonce, body) {
  const qIndex = pathWithQuery.indexOf('?');
  const p = qIndex === -1 ? pathWithQuery : pathWithQuery.slice(0, qIndex);
  const q = qIndex === -1 ? '' : pathWithQuery.slice(qIndex + 1);
  const bodyHash = sha256Hex(body == null ? '' : String(body));
  return [String(method).toUpperCase(), p, q, String(ts), String(nonce), bodyHash].join('\n');
}

export function signRequest(secretHex, method, pathWithQuery, ts, nonce, body) {
  return crypto.createHmac('sha256', Buffer.from(secretHex, 'hex'))
    .update(canonicalRequest(method, pathWithQuery, ts, nonce, body)).digest('hex');
}

export function newClientIdentity() {
  const secret = crypto.randomBytes(32).toString('hex');
  const id = `cl-${crypto.randomBytes(6).toString('hex')}`;
  return { id, secret };
}
