"""Nova Desktop Agent - end-to-end self test.

Every check drives the real HTTP server through the real protocol, on this
machine. Run it with:  python nova_desktop.py selftest
"""
import hashlib
import hmac
import http.client
import json
import os
import shutil
import socket
import subprocess
import sys
import tempfile
import time

from .crypto import derive_pair_key
from .net import is_lan_address
from .policy import resolve_in_roots

HERE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SCRIPT = os.path.join(HERE, "nova_desktop.py")


def _free_port():
    sock = socket.socket()
    try:
        sock.bind(("127.0.0.1", 0))
        return sock.getsockname()[1]
    finally:
        sock.close()


def _request(port, method, path, headers=None, body=None, timeout=15):
    payload = b"" if body is None else (body if isinstance(body, bytes) else json.dumps(body).encode("utf-8"))
    connection = http.client.HTTPConnection("127.0.0.1", port, timeout=timeout)
    try:
        connection.request(method, path, body=payload,
                           headers={"content-type": "application/json", "content-length": str(len(payload)),
                                    **(headers or {})})
        response = connection.getresponse()
        text = response.read().decode("utf-8", errors="replace")
        try:
            data = json.loads(text)
        except ValueError:
            data = None
        return {"status": response.status, "json": data, "text": text}
    finally:
        connection.close()


class Phone:
    """Plays the phone: its own HKDF/HMAC code, independent of the agent's helpers."""

    def __init__(self, port):
        self.port = port
        self.id = None
        self.secret = None
        self.device_id = None
        self.roots = None

    def info(self):
        res = _request(self.port, "GET", "/v1/pairing/info")
        if res["status"] != 200:
            raise RuntimeError("pairing info failed: %s" % res["text"])
        self.device_id = res["json"]["deviceId"]
        return res["json"]

    def pair(self, code, name="test-phone"):
        info = self.info()
        nonce = os.urandom(16).hex()
        key = _pair_key(code, info["deviceId"])
        proof = hmac.new(key, ("pair:" + nonce).encode(), hashlib.sha256).hexdigest()
        res = _request(self.port, "POST", "/v1/pair",
                       body={"code": code, "clientName": name, "clientNonce": nonce, "proof": proof})
        if res["status"] != 200:
            return res
        sealed = res["json"]["sealed"]
        raw = _open_sealed(key, sealed, nonce)
        payload = json.loads(raw)
        self.id = payload["clientId"]
        self.secret = payload["clientSecret"]
        self.device_id = payload["deviceId"]
        self.roots = payload["roots"]
        return res

    def sign(self, method, path, body=None, ts=None, nonce=None):
        ts = int(time.time() * 1000) if ts is None else ts
        nonce = nonce or os.urandom(12).hex()
        payload = "" if body is None else json.dumps(body)
        path_only, _, query = path.partition("?")
        canonical = "\n".join([method.upper(), path_only, query, str(ts), nonce,
                               hashlib.sha256(payload.encode()).hexdigest()])
        signature = hmac.new(bytes.fromhex(self.secret), canonical.encode(), hashlib.sha256).hexdigest()
        return {"x-nova-client": self.id, "x-nova-ts": str(ts), "x-nova-nonce": nonce, "x-nova-sig": signature}

    def call(self, method, path, body=None, **kwargs):
        headers = self.sign(method, path, body, kwargs.get("ts"), kwargs.get("nonce"))
        return _request(self.port, method, path, headers=headers, body=body)


def _pair_key(code, device_id):
    clean = "".join(ch for ch in code.upper() if ch.isalnum())
    prk = hmac.new(device_id.encode(), clean.encode(), hashlib.sha256).digest()
    return hmac.new(prk, b"nova-desktop-pair-v1\x01", hashlib.sha256).digest()


def _open_sealed(key, sealed, aad):
    import base64
    nonce = base64.b64decode(sealed["nonce"])
    ciphertext = base64.b64decode(sealed["ct"])
    tag = base64.b64decode(sealed["tag"])
    mac_key = hmac.new(key, b"nova-seal-mac", hashlib.sha256).digest()
    expected = hmac.new(mac_key, nonce + aad.encode() + ciphertext, hashlib.sha256).digest()
    if not hmac.compare_digest(expected, tag):
        raise RuntimeError("sealed payload failed authentication")
    out = bytearray(len(ciphertext))
    counter, offset = 0, 0
    while offset < len(ciphertext):
        block = hashlib.sha256(key + nonce + counter.to_bytes(4, "big")).digest()
        chunk = ciphertext[offset:offset + len(block)]
        for index, byte in enumerate(chunk):
            out[offset + index] = byte ^ block[index]
        offset += len(chunk)
        counter += 1
    return bytes(out).decode()


class Results:
    def __init__(self):
        self.items = []

    def add(self, name, passed, detail=""):
        self.items.append((name, passed, detail))
        print("%s  %s%s" % ("PASS" if passed else "FAIL", name, "" if passed else "  -> %s" % detail))

    def check(self, name, condition, detail=""):
        self.add(name, bool(condition), detail)

    def run(self, name, fn):
        try:
            value = fn()
            self.add(name, value is True, "got %r" % (value,))
        except Exception as err:  # noqa: BLE001
            self.add(name, False, "%s: %s" % (type(err).__name__, err))


def _wait_for_server(port, timeout=20):
    deadline = time.time() + timeout
    while time.time() < deadline:
        try:
            res = _request(port, "GET", "/v1/pairing/info", timeout=2)
            if res["status"] == 200:
                return True
        except OSError:
            pass
        time.sleep(0.15)
    return False


def _read_audit(data_dir):
    path = os.path.join(data_dir, "audit.jsonl")
    try:
        with open(path, "r", encoding="utf-8") as handle:
            return [json.loads(line) for line in handle.read().split("\n") if line.strip()]
    except OSError:
        return []


def run():
    results = Results()
    tmp = tempfile.mkdtemp(prefix="nova-desktop-test-")
    data_dir = os.path.join(tmp, "data")
    root_dir = os.path.join(tmp, "root")
    outside_dir = os.path.join(tmp, "outside")
    for path in (data_dir, root_dir, outside_dir):
        os.makedirs(path, exist_ok=True)
    with open(os.path.join(root_dir, "hello.txt"), "w", encoding="utf-8") as handle:
        handle.write("hello from the test root\n")
    os.makedirs(os.path.join(root_dir, "sub"), exist_ok=True)
    with open(os.path.join(outside_dir, "secret.txt"), "w", encoding="utf-8") as handle:
        handle.write("outside the jail\n")
    try:
        os.symlink(outside_dir, os.path.join(root_dir, "escape"), target_is_directory=True)
        has_symlink = True
    except (OSError, NotImplementedError, AttributeError):
        has_symlink = False

    port = _free_port()
    child = subprocess.Popen([sys.executable, SCRIPT, "serve", "--dir", data_dir, "--port", str(port),
                              "--bind", "127.0.0.1", "--roots", root_dir],
                             stdout=subprocess.PIPE, stderr=subprocess.STDOUT)
    try:
        if not _wait_for_server(port):
            print("server did not start")
            print(child.stdout.read().decode("utf-8", errors="replace"))
            return 1

        with open(os.path.join(data_dir, "control.token"), "r", encoding="utf-8") as handle:
            control = handle.read().strip()

        def new_code():
            res = _request(port, "POST", "/v1/pairing/code", headers={"x-nova-control": control}, body={})
            if res["status"] != 200:
                raise RuntimeError("code issue failed: %s %s" % (res["status"], res["text"]))
            return res["json"]["code"]

        # (a) pairing
        phone = Phone(port)
        code = new_code()
        pair_res = phone.pair(code, "test-phone")
        results.check("a1 pairing with the displayed code succeeds",
                      pair_res["status"] == 200 and phone.id and phone.secret, pair_res["text"])
        hello = phone.call("GET", "/v1/hello")
        results.check("a2 the shared key signs requests the agent accepts",
                      hello["status"] == 200 and hello["json"]["deviceName"] == socket.gethostname(),
                      hello["text"])

        # (b) unsigned / forged requests
        no_auth = _request(port, "GET", "/v1/hello")
        results.check("b1 request with no token is rejected",
                      no_auth["status"] == 401 and no_auth["json"]["error"] == "unauthorized", no_auth["text"])
        bad_sig = _request(port, "GET", "/v1/hello", headers={
            "x-nova-client": phone.id, "x-nova-ts": str(int(time.time() * 1000)),
            "x-nova-nonce": os.urandom(8).hex(), "x-nova-sig": "ab" * 32})
        results.check("b2 forged signature is rejected",
                      bad_sig["status"] == 401 and bad_sig["json"]["reason"] == "bad_signature", bad_sig["text"])
        headers = phone.sign("GET", "/v1/hello")
        first = _request(port, "GET", "/v1/hello", headers=headers)
        replay = _request(port, "GET", "/v1/hello", headers=headers)
        results.check("b3 replayed request is rejected",
                      first["status"] == 200 and replay["status"] == 401 and replay["json"]["reason"] == "replayed_nonce",
                      "%s/%s %s" % (first["status"], replay["status"], replay["text"]))
        stale = phone.sign("GET", "/v1/hello", ts=int(time.time() * 1000) - 10 * 60 * 1000)
        stale_res = _request(port, "GET", "/v1/hello", headers=stale)
        results.check("b4 stale timestamp is rejected",
                      stale_res["status"] == 401 and stale_res["json"]["reason"] == "stale_timestamp", stale_res["text"])
        new_code()
        wrong = Phone(port).pair("ZZZZZZZZ", "intruder")
        results.check("b5 wrong pairing code is rejected",
                      wrong["status"] == 403 and wrong["json"]["error"] == "wrong_code", wrong["text"])
        foreign = _request(port, "GET", "/v1/hello", headers={
            "x-nova-client": "cl-000000000000", "x-nova-ts": str(int(time.time() * 1000)),
            "x-nova-nonce": os.urandom(8).hex(), "x-nova-sig": "ab" * 32})
        results.check("b6 unknown client id is rejected",
                      foreign["status"] == 401 and foreign["json"]["reason"] == "unknown_client", foreign["text"])

        # (c) reads
        listing = phone.call("GET", "/v1/fs/list?path=" + _quote(root_dir))
        results.check("c1 listing a folder inside the roots works without approval",
                      listing["status"] == 200 and any(e["name"] == "hello.txt" for e in listing["json"]["result"]["entries"]),
                      listing["text"])
        read = phone.call("GET", "/v1/fs/read?path=" + _quote(os.path.join(root_dir, "hello.txt")))
        results.check("c2 reading a file inside the roots works without approval",
                      read["status"] == 200 and "hello from the test root" in read["json"]["result"]["content"],
                      read["text"])
        outside = phone.call("GET", "/v1/fs/read?path=" + _quote(os.path.join(outside_dir, "secret.txt")))
        results.check("c3 reading outside the roots is refused",
                      outside["status"] == 403 and outside["json"]["error"] == "outside_roots", outside["text"])
        dotdot = phone.call("GET", "/v1/fs/read?path=" + _quote(os.path.join(root_dir, "..", "outside", "secret.txt")))
        results.check("c4 '..' cannot climb out of the roots", dotdot["status"] == 403, dotdot["text"])
        if has_symlink:
            link = phone.call("GET", "/v1/fs/read?path=" + _quote(os.path.join(root_dir, "escape", "secret.txt")))
            results.check("c5 a symlink inside a root cannot point outside it", link["status"] == 403, link["text"])
        else:
            results.check("c5 a symlink inside a root cannot point outside it", True, "skipped: no symlinks here")

        # (d) السياسة والموافقات
        # السياسة الجديدة: العادي بيتنفّذ على طول، واللي بيخرج من المشروع بيستنى موافقة،
        # والفلوس بتترفض. الاختبارات دي بتغطي التلاتة على السيرفر الحقيقي.
        money = phone.call("POST", "/v1/op", {"op": "proc.run", "args": {"argv": ["stripe", "payments", "create"]}})
        results.check("d1 a money command is refused, not queued for approval",
                      money["status"] == 403 and money["json"].get("error") == "denied_policy",
                      money["text"])
        wallet = phone.call("POST", "/v1/op", {"op": "proc.run", "args": {"argv": ["cat", "~/.ssh/id_rsa"]}})
        results.check("d2 a command touching keys or a wallet is refused",
                      wallet["status"] == 403 and wallet["json"].get("error") == "denied_policy", wallet["text"])

        plain = phone.call("POST", "/v1/op", {"op": "proc.run", "args": {"argv": ["echo", "nova-auto"]}})
        results.check("d3 ordinary work runs without asking",
                      plain["status"] == 200 and plain["json"].get("decision") == "auto"
                      and plain["json"]["result"]["stdout"].strip() == "nova-auto", plain["text"])

        inside = os.path.join(root_dir, "written-by-phone.txt")
        write_op = phone.call("POST", "/v1/op", {"op": "fs.write", "args": {"path": inside, "content": "written\n"}})
        results.check("d4 writing inside the project runs without asking",
                      write_op["status"] == 200 and os.path.exists(inside)
                      and open(inside, encoding="utf-8").read() == "written\n", write_op["text"])

        # برّه المشروع: موافقة. الملف اللي برّه بيتعمل هنا عشان الأمر يبقى قراية مش كتابة.
        outside_dir = tempfile.mkdtemp(prefix="nova-outside-")
        outside_file = os.path.join(outside_dir, "outside.txt")
        with open(outside_file, "w", encoding="utf-8") as fh:
            fh.write("outside-content\n")
        ask = phone.call("POST", "/v1/op", {"op": "proc.run", "args": {"argv": ["cat", outside_file]}})
        results.check("d5 a command reaching outside the project waits for approval",
                      ask["status"] == 202 and ask["json"]["status"] == "pending", ask["text"])
        approval_id = ask["json"]["approval_id"]
        results.check("d6 the approval shows the exact action", outside_file in ask["json"]["summary"], ask["json"]["summary"])
        pending = phone.call("GET", "/v1/approvals")
        results.check("d7 the pending approval is listed for the phone",
                      pending["status"] == 200 and any(a["id"] == approval_id for a in pending["json"]["pending"]),
                      pending["text"])
        approve = phone.call("POST", "/v1/approvals/" + approval_id, {"decision": "approve"})
        results.check("d8 approving executes the op",
                      approve["status"] == 200 and approve["json"]["approval"]["status"] == "executed"
                      and approve["json"]["approval"]["result"]["stdout"].strip() == "outside-content", approve["text"])

        denied_op = phone.call("POST", "/v1/op", {"op": "proc.run", "args": {"argv": ["cat", outside_file]}})
        deny = phone.call("POST", "/v1/approvals/" + denied_op["json"]["approval_id"], {"decision": "deny"})
        results.check("d9 denying leaves the machine untouched",
                      deny["status"] == 200 and deny["json"]["approval"]["status"] == "denied", deny["text"])

        expired_op = phone.call("POST", "/v1/op",
                                {"op": "proc.run", "args": {"argv": ["cat", outside_file]}, "timeoutMs": 1200})
        view = None
        deadline = time.time() + 8
        while time.time() < deadline:
            poll = phone.call("GET", "/v1/approvals/" + expired_op["json"]["approval_id"])
            if poll["json"] and poll["json"]["approval"]["status"] != "pending":
                view = poll["json"]["approval"]
                break
            time.sleep(0.2)
        results.check("d10 no answer in time = expired, never executed",
                      view is not None and view["status"] == "expired", json.dumps(view))
        late = phone.call("POST", "/v1/approvals/" + expired_op["json"]["approval_id"], {"decision": "approve"})
        results.check("d11 approving after expiry does nothing", late["status"] == 409, late["text"])

        delete_op = phone.call("POST", "/v1/op", {"op": "fs.delete", "args": {"path": inside}})
        results.check("d12 deleting inside the project runs without asking, and really deletes",
                      delete_op["status"] == 200 and not os.path.exists(inside), delete_op["text"])

        # (e) real commands
        run_op = phone.call("POST", "/v1/op", {"op": "proc.run", "args": {
            "argv": [sys.executable, "-c", "import sys; sys.stdout.write('nova-ok'); sys.stderr.write('err-ok')"]}})
        result = run_op["json"]["result"]
        results.check("e1 an approved command runs and returns stdout, stderr and exit code",
                      result["exitCode"] == 0 and result["stdout"] == "nova-ok" and result["stderr"] == "err-ok",
                      json.dumps(result))

        shell_op = phone.call("POST", "/v1/op", {"op": "proc.run", "args": {
            "argv": [sys.executable, "-c", "import sys; sys.stdout.write(sys.argv[1])", "a && echo pwned"]}})
        shell_result = shell_op["json"]["result"]
        results.check("e2 arguments are never parsed by a shell",
                      shell_result["stdout"] == "a && echo pwned", shell_result["stdout"])

        bad_argv = phone.call("POST", "/v1/op", {"op": "proc.run", "args": {"argv": "rm -rf /"}})
        results.check("e3 a command string instead of argv is refused",
                      bad_argv["status"] == 400 and bad_argv["json"]["error"] == "bad_args", bad_argv["text"])
        unknown = phone.call("POST", "/v1/op", {"op": "fs.teleport", "args": {}})
        results.check("e4 unknown ops are refused",
                      unknown["status"] == 400 and unknown["json"]["error"] == "unknown_op", unknown["text"])

        # (f) audit log
        time.sleep(0.4)
        audit = _read_audit(data_dir)
        events = {entry.get("event") for entry in audit}
        results.check("f1 audit log exists and records the pairing",
                      os.path.exists(os.path.join(data_dir, "audit.jsonl")) and "pair.ok" in events, ",".join(sorted(events)))
        results.check("f2 rejected requests are logged with a reason",
                      any(e.get("event") == "request.rejected" and e.get("reason") == "bad_signature" for e in audit)
                      and any(e.get("event") == "pair.rejected" and e.get("reason") == "wrong_code" for e in audit),
                      "missing rejection entries")
        results.check("f3 approvals and executions are logged",
                      {"approval.requested", "approval.approved", "op.executed", "approval.expired"} <= events,
                      ",".join(sorted(events)))
        executed = next((e for e in audit if e.get("event") == "op.executed" and e.get("op") == "proc.run"), None)
        results.check("f4 the log says what ran, who asked and what came back",
                      bool(executed) and executed.get("client") == phone.id and bool(executed.get("summary"))
                      and executed.get("result", {}).get("exitCode") == 0, json.dumps(executed))
        config_read = phone.call("GET", "/v1/fs/read?path=" + _quote(os.path.join(data_dir, "config.json")))
        results.check("f5 the agent data folder is not reachable through the file API",
                      config_read["status"] == 403, config_read["text"])

        # (g) pairing code burn
        burn_code = new_code()
        statuses = [Phone(port).pair("AAAAAAAA", "bruteforce")["status"] for _ in range(5)]
        after = Phone(port).pair(burn_code, "late-phone")
        results.check("g1 the code burns after 5 wrong guesses",
                      statuses[-1] == 403 and after["status"] == 403, "%s/%s %s" % (statuses[-1], after["status"], after["text"]))

        # (h) guards
        results.run("h1 public addresses are not LAN",
                    lambda: is_lan_address("8.8.8.8") is False and is_lan_address("203.0.113.9") is False)
        results.run("h2 private ranges are LAN",
                    lambda: all([is_lan_address("192.168.1.20"), is_lan_address("10.0.0.5"),
                                 is_lan_address("172.20.1.1"), is_lan_address("127.0.0.1"),
                                 is_lan_address("::1"), is_lan_address("fe80::1")]))
        results.run("h3 172.32 is not private", lambda: is_lan_address("172.32.0.1") is False)
        results.run("h4 the jail rejects '..'", lambda: _raises(lambda: resolve_in_roots([root_dir],
                                                                                          os.path.join(root_dir, "..", "outside"))))

        # (i) background start / stop
        daemon_dir = os.path.join(tmp, "daemon-data")
        daemon_port = _free_port()
        start = subprocess.run([sys.executable, SCRIPT, "start", "--dir", daemon_dir, "--port", str(daemon_port),
                                "--roots", root_dir], stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=60)
        start_out = start.stdout.decode("utf-8", errors="replace")
        status = subprocess.run([sys.executable, SCRIPT, "status", "--dir", daemon_dir],
                                stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=60)
        status_out = status.stdout.decode("utf-8", errors="replace")
        results.check("i1 it starts in the background and reports it is running",
                      "started in the background" in start_out and "running: yes" in status_out, start_out + status_out)
        results.check("i2 the background process really serves", _wait_for_server(daemon_port), "no answer on the port")
        stop = subprocess.run([sys.executable, SCRIPT, "stop", "--dir", daemon_dir],
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=60)
        after_status = subprocess.run([sys.executable, SCRIPT, "status", "--dir", daemon_dir],
                                      stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=60)
        results.check("i3 stop really stops it",
                      "stopped" in stop.stdout.decode("utf-8", errors="replace")
                      and "running: no" in after_status.stdout.decode("utf-8", errors="replace"),
                      stop.stdout.decode("utf-8", errors="replace"))

        # (j) autostart
        fake_home = os.path.join(tmp, "fakehome")
        os.makedirs(fake_home, exist_ok=True)
        env = dict(os.environ, HOME=fake_home, XDG_CONFIG_HOME=os.path.join(fake_home, ".config"))
        if sys.platform.startswith("win"):
            env["APPDATA"] = os.path.join(fake_home, "AppData", "Roaming")
        on = subprocess.run([sys.executable, SCRIPT, "autostart", "enable", "--dir", daemon_dir],
                            stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=60, env=env)
        on_out = on.stdout.decode("utf-8", errors="replace")
        try:
            info = json.loads(on_out)
        except ValueError:
            info = {}
        auto_file = info.get("file", "")
        results.check("j1 autostart installs a per-user startup entry",
                      bool(auto_file) and os.path.exists(auto_file)
                      and "nova_desktop.py" in open(auto_file, encoding="utf-8", errors="replace").read(),
                      on_out)
        subprocess.run([sys.executable, SCRIPT, "autostart", "disable", "--dir", daemon_dir],
                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=60, env=env)
        results.check("j2 autostart can be removed again",
                      not auto_file or not os.path.exists(auto_file), "file left behind")
    finally:
        try:
            child.terminate()
            child.wait(timeout=5)
        except (OSError, subprocess.SubprocessError):
            child.kill()
        shutil.rmtree(tmp, ignore_errors=True)

    failed = [item for item in results.items if not item[1]]
    print("")
    print("--- %d/%d passed" % (len(results.items) - len(failed), len(results.items)))
    if failed:
        print("failed:")
        for name, _passed, detail in failed:
            print("  - %s: %s" % (name, detail))
        return 1
    return 0


def _quote(path):
    from urllib.parse import quote
    return quote(path, safe="")


def _raises(fn):
    try:
        fn()
    except Exception:  # noqa: BLE001
        return True
    return False
