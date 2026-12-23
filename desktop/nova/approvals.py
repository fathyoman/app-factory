"""Nova Desktop Agent - approvals.

An effect operation becomes a pending approval with a deadline. It runs only
after an explicit "approve" from a paired phone; with no answer it expires
without running.
"""
import datetime
import secrets
import threading

from .policy import classify, summarize


def _iso(ts):
    return datetime.datetime.fromtimestamp(ts, datetime.timezone.utc).isoformat().replace("+00:00", "Z")


class Approval:
    def __init__(self, op, args, client, ip, timeout_ms, summary):
        self.id = "ap-" + secrets.token_hex(8)
        self.op = op
        self.args = args
        self.summary = summary
        self.requested_by = {"id": client["id"], "name": client["name"]}
        self.ip = ip
        self.status = "pending"
        self.created_at = _iso(datetime.datetime.now().timestamp())
        self.expires_at = _iso(datetime.datetime.now().timestamp() + timeout_ms / 1000.0)
        self.decided_at = None
        self.decided_by = None
        self.result = None
        self.error = None
        self.done = threading.Event()
        self.timer = None

    def view(self):
        return {
            "id": self.id, "op": self.op, "summary": self.summary, "status": self.status,
            "requestedBy": self.requested_by, "createdAt": self.created_at,
            "expiresAt": self.expires_at, "decidedAt": self.decided_at,
            "decidedBy": self.decided_by, "result": self.result, "error": self.error,
        }


def _brief(result):
    if not isinstance(result, dict):
        return result
    out = dict(result)
    for key in ("stdout", "stderr", "content"):
        value = out.get(key)
        if isinstance(value, str) and len(value) > 2000:
            out[key] = "%s... (%d chars)" % (value[:2000], len(value))
    return out


class Approvals:
    def __init__(self, cfg, audit, execute):
        self.cfg = cfg
        self.audit = audit
        self.execute = execute
        self.items = {}
        self.lock = threading.Lock()

    def create(self, op, args, client, ip, timeout_ms=None):
        if classify(op) != "effect":
            raise ValueError("not an effect op: %s" % op)
        ttl = max(1000, int(timeout_ms or self.cfg.get("approvalTimeoutMs") or 120000))
        item = Approval(op, args, client, ip, ttl, summarize(op, args))
        with self.lock:
            self.items[item.id] = item
        self.audit.write("approval.requested", approvalId=item.id, op=op, client=client["id"],
                         clientName=client["name"], ip=ip, summary=item.summary, expiresAt=item.expires_at)
        item.timer = threading.Timer(ttl / 1000.0, self._expire, args=[item])
        item.timer.daemon = True
        item.timer.start()
        return item

    def _expire(self, item):
        with self.lock:
            if item.status != "pending":
                return
            item.status = "expired"
            item.decided_at = _iso(datetime.datetime.now().timestamp())
        self.audit.write("approval.expired", approvalId=item.id, op=item.op, client=item.requested_by["id"],
                         ip=item.ip, summary=item.summary)
        item.done.set()

    def get(self, approval_id):
        with self.lock:
            return self.items.get(approval_id)

    def pending(self):
        with self.lock:
            return [item.view() for item in self.items.values() if item.status == "pending"]

    def wait_for(self, item, timeout_ms):
        item.done.wait(max(0.1, timeout_ms / 1000.0))
        return item

    def decide(self, approval_id, decision, client, ip):
        item = self.get(approval_id)
        if not item:
            return 404, {"error": "unknown_approval"}
        with self.lock:
            if item.status != "pending":
                return 409, {"error": "not_pending", "status": item.status, "approval": item.view()}
            if decision not in ("approve", "deny"):
                return 400, {"error": "bad_decision"}
            item.decided_at = _iso(datetime.datetime.now().timestamp())
            item.decided_by = {"id": client["id"], "name": client["name"]}
            if item.timer:
                item.timer.cancel()

        if decision == "deny":
            with self.lock:
                item.status = "denied"
            self.audit.write("approval.denied", approvalId=item.id, op=item.op, client=client["id"],
                             clientName=client["name"], ip=ip, summary=item.summary)
            item.done.set()
            return 200, {"approval": item.view()}

        with self.lock:
            item.status = "running"
        self.audit.write("approval.approved", approvalId=item.id, op=item.op, client=client["id"],
                         clientName=client["name"], ip=ip, summary=item.summary)
        started = datetime.datetime.now().timestamp()
        try:
            result = self.execute(item.op, item.args)
            with self.lock:
                item.result = result
                item.status = "executed"
            self.audit.write("op.executed", approvalId=item.id, op=item.op, client=client["id"], ip=ip,
                             summary=item.summary, ok=True,
                             durationMs=int((datetime.datetime.now().timestamp() - started) * 1000),
                             result=_brief(result))
        except Exception as err:  # noqa: BLE001 - every failure is reported, not raised
            code = getattr(err, "code", None)
            with self.lock:
                item.status = "failed"
                item.error = ("%s: %s" % (code, getattr(err, "message", str(err)))) if code else str(err)
            self.audit.write("op.failed", approvalId=item.id, op=item.op, client=client["id"], ip=ip,
                             summary=item.summary, ok=False, error=item.error)
        item.done.set()
        return 200, {"approval": item.view()}
