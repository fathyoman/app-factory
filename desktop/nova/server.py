"""Nova Desktop Agent - HTTP server: LAN only, signed requests, explicit approvals."""
import datetime
import json
import secrets
import socket
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlsplit, parse_qs, unquote_plus

from .approvals import Approvals
from .crypto import (client_proof, derive_pair_key, generate_pairing_code, new_client_identity,
                     open_sealed, safe_compare, seal, sha256_hex, sign_request)
from .net import is_lan_address
from .ops import run_effect_op, run_read_op
from .policy import PolicyError, classify, decide, display_command, resolve_in_roots, summarize, AUTO, ASK, DENY
from .config import save_config

MAX_BODY = 2 * 1024 * 1024
AUTH_WINDOW_MS = 120 * 1000
NONCE_TTL_S = 10 * 60
PAIRING_TTL_S = 5 * 60
MAX_PAIRING_ATTEMPTS = 5
AUTH_FAIL_LIMIT = 20
AUTH_FAIL_WINDOW_S = 5 * 60


def _iso(ts):
    return datetime.datetime.fromtimestamp(ts, datetime.timezone.utc).isoformat().replace("+00:00", "Z")


class NovaState:
    def __init__(self, data_dir, cfg, audit):
        self.data_dir = data_dir
        self.cfg = cfg
        self.audit = audit
        self.control_token = secrets.token_hex(24)
        self.pairing = None
        self.nonces = {}
        self.auth_fails = {}
        self.lock = threading.RLock()
        self.approvals = Approvals(cfg, audit, self._execute)
        with open("%s/control.token" % data_dir, "w", encoding="utf-8") as handle:
            handle.write(self.control_token + "\n")
        try:
            import os
            os.chmod("%s/control.token" % data_dir, 0o600)
        except OSError:
            pass

    def _execute(self, op, args):
        return run_effect_op(op, args, {"cfg": self.cfg, "audit": self.audit})

    def new_pairing_code(self):
        with self.lock:
            self.pairing = {
                "code": generate_pairing_code(),
                "expires_at": time.time() + PAIRING_TTL_S,
                "attempts": 0,
                "created_at": _iso(time.time()),
            }
            return dict(self.pairing)

    def active_pairing(self):
        with self.lock:
            if self.pairing and time.time() <= self.pairing["expires_at"]:
                return self.pairing
            return None


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"
    server_version = "NovaDesktop/1.0"

    def log_message(self, *args):  # keep the console quiet; the audit log has everything
        return

    # ---------- plumbing ----------
    def _json(self, status, payload):
        body = json.dumps(payload, ensure_ascii=False, default=str).encode("utf-8")
        self._status = status
        try:
            self.send_response(status)
            self.send_header("content-type", "application/json; charset=utf-8")
            self.send_header("content-length", str(len(body)))
            self.send_header("cache-control", "no-store")
            self.end_headers()
            self.wfile.write(body)
        except (BrokenPipeError, ConnectionResetError):
            pass

    def _read_body(self):
        length = int(self.headers.get("content-length") or 0)
        if length > MAX_BODY:
            raise PolicyError("body_too_large", "request body too large")
        if length <= 0:
            return ""
        return self.rfile.read(length).decode("utf-8", errors="replace")

    def do_GET(self):
        self._dispatch("GET")

    def do_POST(self):
        self._dispatch("POST")

    # ---------- routing ----------
    def _dispatch(self, method):
        state = self.server.state
        ip = self.client_address[0]
        started = time.time()
        self._status = 500
        url = urlsplit(self.path)
        raw_body = ""
        if not is_lan_address(ip):
            state.audit.write("request.rejected", ip=ip, method=method, path=url.path,
                              reason="not_lan", ok=False)
            self._json(403, {"error": "not_lan"})
            return
        try:
            raw_body = self._read_body()
        except PolicyError as err:
            state.audit.write("request.rejected", ip=ip, method=method, path=url.path,
                              reason=err.code, ok=False)
            self._json(413, {"error": err.code})
            return
        try:
            self._route(state, method, ip, url, raw_body)
        except Exception as err:  # noqa: BLE001
            state.audit.write("request.error", ip=ip, path=url.path, error=str(err), ok=False)
            self._json(500, {"error": "internal", "message": str(err)})
        finally:
            state.audit.write("request", ip=ip, method=method, path=url.path,
                              status=self._status, durationMs=int((time.time() - started) * 1000))

    def _route(self, state, method, ip, url, raw_body):
        query = {key: values[-1] for key, values in parse_qs(url.query, keep_blank_values=True).items()}

        # ---- loopback-only control channel for this machine's own CLI ----
        if url.path == "/v1/pairing/code" and method == "POST":
            if not self._is_loopback(ip):
                return self._json(403, {"error": "loopback_only"})
            if not safe_compare(self.headers.get("x-nova-control") or "", state.control_token):
                state.audit.write("control.rejected", ip=ip, reason="bad_control_token", ok=False)
                return self._json(401, {"error": "bad_control_token"})
            pairing = state.new_pairing_code()
            state.audit.write("pair.code_issued", ip=ip, ok=True, expiresAt=_iso(pairing["expires_at"]))
            return self._json(200, {
                "code": pairing["code"], "expiresAt": _iso(pairing["expires_at"]),
                "deviceName": state.cfg["deviceName"], "port": state.cfg["port"],
                "roots": state.cfg["roots"],
            })

        if url.path == "/v1/pairing/info" and method == "GET":
            return self._json(200, {
                "deviceId": state.cfg["deviceId"], "deviceName": state.cfg["deviceName"],
                "port": state.cfg["port"], "pairingActive": bool(state.active_pairing()),
            })

        if url.path == "/v1/pair" and method == "POST":
            return self._pair(state, ip, raw_body)

        # ---- everything else needs a signed request from a paired phone ----
        if self._rate_limited(state, ip):
            state.audit.write("request.rate_limited", ip=ip, path=url.path, ok=False)
            return self._json(429, {"error": "too_many_attempts"})
        client, reason = self._authenticate(state, method, raw_body, ip)
        if not client:
            state.audit.write("request.rejected", ip=ip, method=method, path=url.path,
                              reason=reason, client=None, ok=False)
            return self._json(401, {"error": "unauthorized", "reason": reason})
        client["lastSeenAt"] = _iso(time.time())

        if url.path == "/v1/hello" and method == "GET":
            return self._json(200, {
                "deviceId": state.cfg["deviceId"], "deviceName": state.cfg["deviceName"],
                "platform": "windows" if sys.platform.startswith("win") else "linux",
                "roots": state.cfg["roots"], "approvalTimeoutMs": state.cfg["approvalTimeoutMs"],
                "you": {"id": client["id"], "name": client["name"]},
            })

        if url.path == "/v1/op" and method == "POST":
            return self._op(state, client, ip, raw_body, query)

        if url.path == "/v1/approvals" and method == "GET":
            return self._json(200, {"pending": state.approvals.pending()})

        if url.path.startswith("/v1/approvals/") and method in ("GET", "POST"):
            approval_id = url.path.rsplit("/", 1)[-1]
            item = state.approvals.get(approval_id)
            if not item:
                return self._json(404, {"error": "unknown_approval"})
            if method == "GET":
                if query.get("wait") == "1" and item.status in ("pending", "running"):
                    state.approvals.wait_for(item, int(query.get("timeoutMs") or state.cfg["approvalTimeoutMs"]))
                return self._json(200, {"approval": item.view()})
            body = self._parse_json(raw_body)
            if body is None:
                return self._json(400, {"error": "bad_json"})
            status, payload = state.approvals.decide(approval_id, str(body.get("decision") or ""), client, ip)
            return self._json(status, payload)

        read_routes = {
            "/v1/sys": "sys.info",
            "/v1/fs/list": "fs.list",
            "/v1/fs/read": "fs.read",
            "/v1/fs/stat": "fs.stat",
            "/v1/log": "log.tail",
        }
        if url.path in read_routes and method == "GET":
            return self._read(state, read_routes[url.path], query, client, ip)

        return self._json(404, {"error": "not_found", "path": url.path})

    # ---------- helpers ----------
    @staticmethod
    def _is_loopback(ip):
        return ip in ("127.0.0.1", "::1") or ip.startswith("127.")

    @staticmethod
    def _parse_json(raw):
        try:
            value = json.loads(raw or "{}")
            return value if isinstance(value, dict) else None
        except ValueError:
            return None

    @staticmethod
    def _safe_args(args):
        out = {}
        for key, value in (args or {}).items():
            if key == "content":
                out["contentBytes"] = len(str(value))
            else:
                out[key] = value
        return out

    def _rate_limited(self, state, ip):
        with state.lock:
            entry = state.auth_fails.get(ip)
            if not entry:
                return False
            if time.time() - entry["since"] > AUTH_FAIL_WINDOW_S:
                state.auth_fails.pop(ip, None)
                return False
            return entry["count"] >= AUTH_FAIL_LIMIT

    def _note_fail(self, state, ip):
        with state.lock:
            entry = state.auth_fails.get(ip)
            if not entry or time.time() - entry["since"] > AUTH_FAIL_WINDOW_S:
                state.auth_fails[ip] = {"count": 1, "since": time.time()}
            else:
                entry["count"] += 1

    def _authenticate(self, state, method, raw_body, ip):
        client_id = self.headers.get("x-nova-client")
        ts = self.headers.get("x-nova-ts")
        nonce = self.headers.get("x-nova-nonce")
        signature = self.headers.get("x-nova-sig")
        if not (client_id and ts and nonce and signature):
            self._note_fail(state, ip)
            return None, "missing_auth_headers"
        client = next((c for c in state.cfg["clients"] if c["id"] == client_id), None)
        if not client:
            self._note_fail(state, ip)
            return None, "unknown_client"
        try:
            ts_num = int(ts)
        except (TypeError, ValueError):
            self._note_fail(state, ip)
            return None, "stale_timestamp"
        if abs(time.time() * 1000 - ts_num) > AUTH_WINDOW_MS:
            self._note_fail(state, ip)
            return None, "stale_timestamp"
        if not nonce or not all(ch in "0123456789abcdefABCDEF" for ch in nonce) or not (16 <= len(nonce) <= 64):
            self._note_fail(state, ip)
            return None, "bad_nonce"
        with state.lock:
            seen = state.nonces.setdefault(client_id, {})
            now = time.time()
            replayed = nonce in seen
            if len(seen) > 500:
                for key, expiry in list(seen.items()):
                    if expiry < now:
                        seen.pop(key, None)
        if replayed:
            self._note_fail(state, ip)
            return None, "replayed_nonce"
        expected = sign_request(client["key"], method, self.path, ts, nonce, raw_body)
        if not safe_compare(expected, signature):
            self._note_fail(state, ip)
            return None, "bad_signature"
        with state.lock:
            state.nonces.setdefault(client_id, {})[nonce] = time.time() + NONCE_TTL_S
        return client, None

    def _pair(self, state, ip, raw_body):
        if self._rate_limited(state, ip):
            state.audit.write("pair.rate_limited", ip=ip, ok=False)
            return self._json(429, {"error": "too_many_attempts"})
        body = self._parse_json(raw_body)
        if body is None:
            return self._json(400, {"error": "bad_json"})
        pending = state.active_pairing()
        client_nonce = str(body.get("clientNonce") or "")
        supplied = "".join(ch for ch in str(body.get("code") or "").upper() if ch.isalnum())

        if not pending:
            self._note_fail(state, ip)
            state.audit.write("pair.rejected", ip=ip, reason="no_active_code", ok=False)
            return self._json(403, {"error": "no_active_code",
                                    "hint": "run `pair.cmd` on the computer to show a code"})
        if pending["attempts"] >= MAX_PAIRING_ATTEMPTS:
            with state.lock:
                state.pairing = None
            self._note_fail(state, ip)
            state.audit.write("pair.rejected", ip=ip, reason="code_burned", ok=False)
            return self._json(403, {"error": "code_burned", "hint": "ask for a new code"})
        if supplied != pending["code"]:
            with state.lock:
                pending["attempts"] += 1
            self._note_fail(state, ip)
            state.audit.write("pair.rejected", ip=ip, reason="wrong_code",
                              attempts=pending["attempts"], ok=False)
            return self._json(403, {"error": "wrong_code",
                                    "attemptsLeft": max(0, MAX_PAIRING_ATTEMPTS - pending["attempts"])})

        pair_key = derive_pair_key(pending["code"], state.cfg["deviceId"])
        if not safe_compare(client_proof(pair_key, client_nonce), str(body.get("proof") or "")):
            with state.lock:
                pending["attempts"] += 1
            self._note_fail(state, ip)
            state.audit.write("pair.rejected", ip=ip, reason="bad_proof", ok=False)
            return self._json(403, {"error": "bad_proof"})

        with state.lock:
            state.pairing = None
        identity = new_client_identity()
        name = str(body.get("clientName") or "phone")[:60]
        client = {
            "id": identity["id"], "name": name, "key": identity["secret"],
            "pairedAt": _iso(time.time()), "lastSeenAt": _iso(time.time()),
        }
        state.cfg["clients"].append(client)
        save_config(state.cfg, state.data_dir)
        state.audit.write("pair.ok", client=client["id"], clientName=name, ip=ip, ok=True)
        payload = json.dumps({
            "clientId": client["id"], "clientSecret": identity["secret"],
            "deviceId": state.cfg["deviceId"], "deviceName": state.cfg["deviceName"],
            "roots": state.cfg["roots"],
        })
        return self._json(200, {"sealed": seal(pair_key, payload, client_nonce)})

    def _read(self, state, op, args, client, ip):
        started = time.time()
        try:
            result = run_read_op(op, args, {"cfg": state.cfg, "audit": state.audit})
            state.audit.write("op.read", op=op, client=client["id"], clientName=client["name"], ip=ip,
                              ok=True, durationMs=int((time.time() - started) * 1000),
                              args=self._safe_args(args))
            return self._json(200, {"ok": True, "op": op, "result": result})
        except PolicyError as err:
            state.audit.write("op.read", op=op, client=client["id"], clientName=client["name"], ip=ip,
                              ok=False, error="%s: %s" % (err.code, err.message), args=self._safe_args(args))
            status = 403 if err.code in ("outside_roots", "denied_path") else 400
            return self._json(status, {"error": err.code, "message": err.message})
        except (OSError, ValueError) as err:
            state.audit.write("op.read", op=op, client=client["id"], clientName=client["name"], ip=ip,
                              ok=False, error=str(err), args=self._safe_args(args))
            return self._json(400, {"error": "failed", "message": str(err)})

    def _op(self, state, client, ip, raw_body, query):
        body = self._parse_json(raw_body)
        if body is None:
            return self._json(400, {"error": "bad_json"})
        op = str(body.get("op") or "")
        args = body.get("args") if isinstance(body.get("args"), dict) else {}
        kind = classify(op)
        if kind == "unknown":
            return self._json(400, {"error": "unknown_op", "op": op})
        if kind == "read":
            return self._read(state, op, args, client, ip)

        if op == "proc.run":
            argv = args.get("argv")
            valid = isinstance(argv, list) and argv and all(isinstance(a, str) and a for a in argv)
            if not valid:
                state.audit.write("op.rejected", op=op, client=client["id"], ip=ip, ok=False,
                                  error="bad_args: argv must be a non-empty list of strings")
                return self._json(400, {"error": "bad_args",
                                        "message": "argv must be a non-empty list of strings (no shell strings)"})
        try:
            if isinstance(args.get("path"), str):
                resolve_in_roots(state.cfg["roots"], args["path"])
            if isinstance(args.get("cwd"), str):
                resolve_in_roots(state.cfg["roots"], args["cwd"])
        except PolicyError as err:
            state.audit.write("op.rejected", op=op, client=client["id"], ip=ip, ok=False,
                              error="%s: %s" % (err.code, err.message))
            return self._json(403, {"error": err.code, "message": err.message})

        # السياسة: فلوس = رفض، عادي = تنفيذ على طول، اللي بيخرج من الجهاز/المشروع = موافقة.
        decision, reason = decide(op, args, state.cfg["roots"])
        if decision == DENY:
            state.audit.write("op.denied", op=op, client=client["id"], clientName=client["name"], ip=ip,
                              ok=False, error="denied_policy: " + reason, args=self._safe_args(args))
            return self._json(403, {"error": "denied_policy", "decision": DENY, "message": reason})
        if decision == AUTO:
            try:
                result = state.approvals.execute(op, args)
            except PolicyError as err:
                state.audit.write("op.auto", op=op, client=client["id"], clientName=client["name"], ip=ip,
                                  ok=False, error="%s: %s" % (err.code, err.message), args=self._safe_args(args))
                return self._json(403, {"error": err.code, "message": err.message})
            except (OSError, ValueError) as err:
                state.audit.write("op.auto", op=op, client=client["id"], clientName=client["name"], ip=ip,
                                  ok=False, error=str(err), args=self._safe_args(args))
                return self._json(400, {"error": "failed", "message": str(err)})
            state.audit.write("op.auto", op=op, client=client["id"], clientName=client["name"], ip=ip,
                              ok=True, durationMs=0, args=self._safe_args(args))
            return self._json(200, {"ok": True, "op": op, "decision": AUTO, "result": result})

        item = state.approvals.create(op, args, client, ip, body.get("timeoutMs"))
        if query.get("wait") != "1":
            return self._json(202, {
                "status": "pending", "approval_id": item.id, "summary": item.summary,
                "expires_at": item.expires_at, "poll": "/v1/approvals/%s" % item.id,
            })
        state.approvals.wait_for(item, int(body.get("timeoutMs") or state.cfg["approvalTimeoutMs"]))
        return self._json(200, {"approval": item.view()})


def make_server(state, host, port):
    server = ThreadingHTTPServer((host, port), Handler)
    server.daemon_threads = True
    server.state = state
    server.allow_reuse_address = True
    return server


def start_listeners(state, host, port):
    """LAN address + loopback on the same port. Nothing binds to a public IP."""
    servers = [make_server(state, host, port)]
    if host not in ("127.0.0.1", "localhost"):
        servers.append(make_server(state, "127.0.0.1", port))
    threads = []
    for server in servers:
        thread = threading.Thread(target=server.serve_forever, daemon=True)
        thread.start()
        threads.append(thread)
    return servers, threads
