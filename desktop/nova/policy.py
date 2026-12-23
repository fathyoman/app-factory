"""Nova Desktop Agent - path jail and operation classification.

Read-only operations need no approval but only work inside the paired folders.
Operations with a side effect always need an explicit approval.
"""
import os
import sys

from .config import APP_DIR

READ_OPS = {"fs.list", "fs.read", "fs.stat", "sys.info", "log.tail", "ping"}
EFFECT_OPS = {"fs.write", "fs.mkdir", "fs.delete", "proc.run", "pkg.install"}


class PolicyError(Exception):
    def __init__(self, code, message):
        Exception.__init__(self, message)
        self.code = code
        self.message = message


def _norm(path):
    resolved = os.path.realpath(os.path.abspath(path))
    return resolved.lower() if sys.platform.startswith("win") else resolved


def is_inside(root, target):
    root_n = _norm(root)
    target_n = _norm(target)
    try:
        return os.path.commonpath([root_n, target_n]) == root_n
    except ValueError:  # different drives on Windows
        return False


def _deepest_existing(path):
    """Return (real path of the deepest existing ancestor, remaining parts)."""
    parts = []
    current = os.path.abspath(path)
    for _ in range(64):
        if os.path.exists(current):
            return os.path.realpath(current), parts
        parent = os.path.dirname(current)
        if parent == current:
            break
        parts.insert(0, os.path.basename(current))
        current = parent
    return None, []


def resolve_in_roots(roots, requested):
    if not isinstance(requested, str) or not requested.strip():
        raise PolicyError("bad_path", "path is required")
    target = os.path.abspath(requested)
    real_roots = [os.path.realpath(root) for root in roots]
    secret_dir = os.path.realpath(APP_DIR)

    if os.path.exists(target):
        candidate = os.path.realpath(target)
    else:
        base, rest = _deepest_existing(target)
        if base is None:
            raise PolicyError("bad_path", "cannot resolve path")
        candidate = os.path.join(base, *rest) if rest else base

    if is_inside(secret_dir, candidate) or is_inside(secret_dir, target):
        raise PolicyError("denied_path", "the agent data folder is not reachable")
    for root in real_roots:
        if is_inside(root, candidate):
            return candidate
    raise PolicyError("outside_roots", "path is outside the allowed folders: %s" % ", ".join(roots))


def classify(op):
    if op in READ_OPS:
        return "read"
    if op in EFFECT_OPS:
        return "effect"
    return "unknown"


def quote_arg(value):
    text = str(value)
    if sys.platform.startswith("win"):
        return '"%s"' % text if any(ch in text for ch in ' \t"&|<>^') else text
    if any(ch not in "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789@%+=:,./-_" for ch in text):
        return "'" + text.replace("'", "'\\''") + "'"
    return text


def display_command(argv):
    return " ".join(quote_arg(item) for item in argv)


def summarize(op, args=None):
    args = args or {}
    if op == "fs.write":
        content = str(args.get("content") or "")
        size = len(content) * 3 // 4 if args.get("encoding") == "base64" else len(content.encode("utf-8"))
        return "write %s (%d bytes)" % (args.get("path"), size)
    if op == "fs.mkdir":
        return "create folder %s" % args.get("path")
    if op == "fs.delete":
        return "delete %s%s" % (args.get("path"), " (recursively)" if args.get("recursive") else "")
    if op == "proc.run":
        argv = args.get("argv")
        return "run: %s" % (display_command(argv) if isinstance(argv, list) else "")
    if op == "pkg.install":
        packages = args.get("packages")
        return "install packages: %s" % (" ".join(packages) if isinstance(packages, list) else "")
    return op
