"""Nova Desktop Agent - append-only audit log (one JSON object per line)."""
import datetime
import json
import os
import secrets
import threading

from .config import APP_DIR, ensure_dir


def audit_path(data_dir=None):
    return os.path.join(data_dir or APP_DIR, "audit.jsonl")


def _now_iso():
    return datetime.datetime.now(datetime.timezone.utc).isoformat().replace("+00:00", "Z")


class Audit:
    def __init__(self, data_dir=None):
        self.data_dir = data_dir or APP_DIR
        ensure_dir(self.data_dir)
        self.file = audit_path(self.data_dir)
        self.lock = threading.Lock()

    def write(self, event, **fields):
        record = {
            "id": "ev-%s-%s" % (int(datetime.datetime.now().timestamp() * 1000), secrets.token_hex(3)),
            "ts": _now_iso(),
            "event": event,
        }
        record.update(fields)
        line = json.dumps(record, ensure_ascii=False, default=str) + "\n"
        with self.lock:
            with open(self.file, "a", encoding="utf-8") as handle:
                handle.write(line)
                handle.flush()
        return record

    def tail(self, limit=50):
        try:
            with open(self.file, "r", encoding="utf-8") as handle:
                lines = [line for line in handle.read().split("\n") if line.strip()]
        except OSError:
            return []
        limit = max(1, min(int(limit or 50), 500))
        out = []
        for line in lines[-limit:]:
            try:
                out.append(json.loads(line))
            except ValueError:
                out.append({"raw": line})
        out.reverse()
        return out
