"""Nova Desktop Agent - configuration (device identity, allowed folders, paired phones)."""
import json
import os
import secrets
import socket
import sys

APP_DIR = os.path.abspath(os.environ.get("NOVA_DESKTOP_HOME") or os.path.join(os.path.expanduser("~"), ".nova-desktop"))
DEFAULT_PORT = 47820


def ensure_dir(path=None):
    path = path or APP_DIR
    os.makedirs(path, mode=0o700, exist_ok=True)
    return path


def config_path(data_dir=None):
    return os.path.join(data_dir or APP_DIR, "config.json")


def default_config():
    return {
        "version": 1,
        "deviceId": secrets.token_hex(8),
        "deviceName": socket.gethostname(),
        "port": DEFAULT_PORT,
        "bind": "auto",
        "roots": [os.path.expanduser("~")],
        "approvalTimeoutMs": 120000,
        "createdAt": _now_iso(),
        "clients": [],
    }


def load_config(data_dir=None):
    path = config_path(data_dir)
    if not os.path.exists(path):
        return None
    with open(path, "r", encoding="utf-8") as handle:
        cfg = json.load(handle)
    if not cfg.get("roots"):
        cfg["roots"] = [os.path.expanduser("~")]
    cfg.setdefault("clients", [])
    cfg.setdefault("port", DEFAULT_PORT)
    cfg.setdefault("bind", "auto")
    cfg.setdefault("approvalTimeoutMs", 120000)
    return cfg


def save_config(cfg, data_dir=None):
    data_dir = data_dir or APP_DIR
    ensure_dir(data_dir)
    path = config_path(data_dir)
    tmp = "%s.%d.tmp" % (path, os.getpid())
    with open(tmp, "w", encoding="utf-8") as handle:
        json.dump(cfg, handle, ensure_ascii=False, indent=2)
    try:
        os.chmod(tmp, 0o600)
    except OSError:
        pass
    os.replace(tmp, path)
    return path


def load_or_create_config(data_dir=None):
    cfg = load_config(data_dir)
    if cfg:
        return cfg
    cfg = default_config()
    save_config(cfg, data_dir)
    return cfg


def set_roots(cfg, roots):
    resolved = []
    for root in roots:
        path = os.path.abspath(str(root))
        if not os.path.isdir(path):
            raise SystemExit("not a folder: %s" % path)
        resolved.append(path)
    cfg["roots"] = resolved
    return cfg


def _now_iso():
    import datetime
    return datetime.datetime.now(datetime.timezone.utc).isoformat().replace("+00:00", "Z")


def is_windows():
    return sys.platform.startswith("win")
