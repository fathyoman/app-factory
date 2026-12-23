"""Nova Desktop Agent - pairing code, key derivation, sealing and request signing.

Standard library only: hashlib/hmac cover everything here.
"""
import base64
import hashlib
import hmac
import os
import secrets

CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"  # no 0/O/1/I: the code is read off a screen
CODE_LENGTH = 8


def generate_pairing_code():
    out = []
    for _ in range(CODE_LENGTH):
        out.append(CODE_ALPHABET[secrets.randbelow(len(CODE_ALPHABET))])
    return "".join(out)


def normalize_code(code):
    return "".join(ch for ch in str(code or "").upper() if ch.isalnum())


def derive_pair_key(code, device_id):
    """HKDF-SHA256(ikm=code, salt=deviceId, info='nova-desktop-pair-v1') -> 32 bytes."""
    prk = hmac.new(device_id.encode("utf-8"), normalize_code(code).encode("utf-8"), hashlib.sha256).digest()
    okm = hmac.new(prk, b"nova-desktop-pair-v1\x01", hashlib.sha256).digest()
    return okm


def _keystream_xor(key, nonce, data):
    out = bytearray(len(data))
    counter = 0
    offset = 0
    while offset < len(data):
        block = hashlib.sha256(key + nonce + counter.to_bytes(4, "big")).digest()
        chunk = data[offset:offset + len(block)]
        for i, byte in enumerate(chunk):
            out[offset + i] = byte ^ block[i]
        offset += len(chunk)
        counter += 1
    return bytes(out)


def seal(key, plaintext, aad=""):
    """Encrypt-then-MAC with SHA-256 (no AES in the standard library).

    Nonce is 16 random bytes; the MAC covers nonce + aad + ciphertext.
    """
    nonce = os.urandom(16)
    ciphertext = _keystream_xor(key, nonce, plaintext.encode("utf-8"))
    mac_key = hmac.new(key, b"nova-seal-mac", hashlib.sha256).digest()
    tag = hmac.new(mac_key, nonce + aad.encode("utf-8") + ciphertext, hashlib.sha256).digest()
    return {
        "nonce": base64.b64encode(nonce).decode(),
        "ct": base64.b64encode(ciphertext).decode(),
        "tag": base64.b64encode(tag).decode(),
    }


def open_sealed(key, sealed, aad=""):
    nonce = base64.b64decode(sealed["nonce"])
    ciphertext = base64.b64decode(sealed["ct"])
    tag = base64.b64decode(sealed["tag"])
    mac_key = hmac.new(key, b"nova-seal-mac", hashlib.sha256).digest()
    expected = hmac.new(mac_key, nonce + aad.encode("utf-8") + ciphertext, hashlib.sha256).digest()
    if not hmac.compare_digest(expected, tag):
        raise ValueError("sealed payload failed authentication")
    return _keystream_xor(key, nonce, ciphertext).decode("utf-8")


def safe_compare(a, b):
    """Constant-time comparison for hex strings and tokens."""
    left = str(a if a is not None else "").encode("utf-8")
    right = str(b if b is not None else "").encode("utf-8")
    if not left or not right:
        return False
    return hmac.compare_digest(left, right)


def client_proof(pair_key, client_nonce):
    return hmac.new(pair_key, ("pair:" + client_nonce).encode("utf-8"), hashlib.sha256).hexdigest()


def sha256_hex(data):
    if isinstance(data, str):
        data = data.encode("utf-8")
    return hashlib.sha256(data).hexdigest()


def canonical_request(method, path_with_query, ts, nonce, body):
    if "?" in path_with_query:
        path, query = path_with_query.split("?", 1)
    else:
        path, query = path_with_query, ""
    return "\n".join([method.upper(), path, query, str(ts), str(nonce), sha256_hex(body or "")])


def sign_request(secret_hex, method, path_with_query, ts, nonce, body):
    key = bytes.fromhex(secret_hex)
    message = canonical_request(method, path_with_query, ts, nonce, body).encode("utf-8")
    return hmac.new(key, message, hashlib.sha256).hexdigest()


def new_client_identity():
    return {"id": "cl-" + secrets.token_hex(6), "secret": secrets.token_hex(32)}
