"""Nova Desktop Agent - the operations themselves.

Read operations are side-effect free. Effect operations only run after an
approval; the server never reaches run_effect_op on its own.
"""
import base64
import os
import shutil
import socket
import subprocess
import sys
import time

from .policy import PolicyError, display_command, resolve_in_roots

MAX_READ = 4 * 1024 * 1024
MAX_OUTPUT = 256 * 1024
KEEP_ENV = ("PATH", "PATHEXT", "SystemRoot", "SystemDrive", "WINDIR", "TEMP", "TMP", "HOME",
            "USERPROFILE", "APPDATA", "LOCALAPPDATA", "LANG", "LC_ALL", "SHELL", "COMSPEC",
            "NUMBER_OF_PROCESSORS", "PYTHONIOENCODING")


def _need_string(value, name):
    if not isinstance(value, str) or value == "":
        raise PolicyError("bad_args", "%s must be a non-empty string" % name)
    return value


def _iso(ts):
    import datetime
    return datetime.datetime.fromtimestamp(ts, datetime.timezone.utc).isoformat().replace("+00:00", "Z")


def run_read_op(op, args, ctx):
    roots = ctx["cfg"]["roots"]
    if op == "ping":
        return {"pong": True, "at": _iso(time.time())}
    if op == "sys.info":
        import platform
        info = {
            "platform": sys.platform,
            "arch": platform.machine(),
            "release": platform.release(),
            "hostname": socket.gethostname(),
            "python": platform.python_version(),
            "home": os.path.expanduser("~"),
            "roots": roots,
            "deviceName": ctx["cfg"]["deviceName"],
            "deviceId": ctx["cfg"]["deviceId"],
            "cwd": os.getcwd(),
        }
        try:
            usage = shutil.disk_usage(os.path.expanduser("~"))
            info["diskFreeMB"] = usage.free // (1024 * 1024)
            info["diskTotalMB"] = usage.total // (1024 * 1024)
        except OSError:
            pass
        return info
    if op == "fs.list":
        target = resolve_in_roots(roots, _need_string(args.get("path"), "path"))
        entries = []
        with os.scandir(target) as iterator:
            for entry in iterator:
                try:
                    stat = entry.stat(follow_symlinks=False)
                    size = stat.st_size
                    mtime = _iso(stat.st_mtime)
                except OSError:
                    size, mtime = None, None
                kind = "dir" if entry.is_dir(follow_symlinks=False) else "link" if entry.is_symlink() else "file"
                entries.append({"name": entry.name, "type": kind, "size": size, "mtime": mtime})
        entries.sort(key=lambda e: (0 if e["type"] == "dir" else 1, e["name"].lower()))
        return {"path": target, "count": len(entries), "entries": entries}
    if op == "fs.stat":
        target = resolve_in_roots(roots, _need_string(args.get("path"), "path"))
        stat = os.stat(target)
        return {
            "path": target,
            "type": "dir" if os.path.isdir(target) else "file",
            "size": stat.st_size,
            "mtime": _iso(stat.st_mtime),
            "mode": oct(stat.st_mode & 0o777),
        }
    if op == "fs.read":
        target = resolve_in_roots(roots, _need_string(args.get("path"), "path"))
        if os.path.isdir(target):
            raise PolicyError("bad_args", "path is a folder")
        limit = max(1, min(int(args.get("max") or 262144), MAX_READ))
        size = os.path.getsize(target)
        with open(target, "rb") as handle:
            chunk = handle.read(limit)
        if args.get("encoding") == "base64":
            content = base64.b64encode(chunk).decode()
            encoding = "base64"
        else:
            content = chunk.decode("utf-8", errors="replace")
            encoding = "utf8"
        return {
            "path": target, "size": size, "bytesRead": len(chunk),
            "truncated": size > len(chunk), "encoding": encoding, "content": content,
        }
    if op == "log.tail":
        return {"entries": ctx["audit"].tail(int(args.get("limit") or 50))}
    raise PolicyError("unknown_op", "not a read op: %s" % op)


def _child_env():
    env = {}
    for key in KEEP_ENV:
        if key in os.environ:
            env[key] = os.environ[key]
    env.setdefault("PYTHONIOENCODING", "utf-8")
    return env


def run_command(argv, options, ctx):
    roots = ctx["cfg"]["roots"]
    if not isinstance(argv, list) or not argv:
        raise PolicyError("bad_args", "argv must be a non-empty list")
    for item in argv:
        if not isinstance(item, str) or item == "":
            raise PolicyError("bad_args", "every argv item must be a non-empty string")
    cwd = resolve_in_roots(roots, options["cwd"]) if options.get("cwd") else roots[0]
    timeout_ms = max(1000, min(int(options.get("timeoutMs") or 60000), 600000))
    command = display_command(argv)
    started = time.time()
    timed_out = False
    try:
        completed = subprocess.run(
            argv, cwd=cwd, env=_child_env(), shell=False, timeout=timeout_ms / 1000.0,
            stdout=subprocess.PIPE, stderr=subprocess.PIPE,
        )
        code = completed.returncode
        stdout = completed.stdout[:MAX_OUTPUT].decode("utf-8", errors="replace")
        stderr = completed.stderr[:MAX_OUTPUT].decode("utf-8", errors="replace")
    except subprocess.TimeoutExpired as err:
        timed_out = True
        code = None
        stdout = (err.stdout or b"")[:MAX_OUTPUT].decode("utf-8", errors="replace")
        stderr = (err.stderr or b"")[:MAX_OUTPUT].decode("utf-8", errors="replace")
    except OSError as err:
        return {
            "command": command, "cwd": cwd, "exitCode": None, "signal": None,
            "stdout": "", "stderr": str(err), "durationMs": int((time.time() - started) * 1000),
            "timedOut": False, "spawnError": str(err),
        }
    return {
        "command": command, "cwd": cwd, "exitCode": code, "signal": None,
        "stdout": stdout, "stderr": stderr, "durationMs": int((time.time() - started) * 1000),
        "timedOut": timed_out,
    }


PACKAGE_MANAGERS = {
    "npm": lambda packages: ["npm", "install"] + packages,
    "pip": lambda packages: [sys.executable, "-m", "pip", "install"] + packages,
    "apt": lambda packages: ["sudo", "apt-get", "install", "-y"] + packages,
    "winget": lambda packages: ["winget", "install", "--accept-package-agreements",
                                "--accept-source-agreements"] + packages,
    "choco": lambda packages: ["choco", "install", "-y"] + packages,
}


def run_effect_op(op, args, ctx):
    roots = ctx["cfg"]["roots"]
    if op == "fs.write":
        target = resolve_in_roots(roots, _need_string(args.get("path"), "path"))
        content = args.get("content")
        if not isinstance(content, str):
            raise PolicyError("bad_args", "content must be a string")
        data = base64.b64decode(content) if args.get("encoding") == "base64" else content.encode("utf-8")
        mode = "ab" if args.get("append") else "wb"
        with open(target, mode) as handle:
            handle.write(data)
        return {"path": target, "bytes": os.path.getsize(target), "append": bool(args.get("append"))}
    if op == "fs.mkdir":
        target = resolve_in_roots(roots, _need_string(args.get("path"), "path"))
        if args.get("recursive"):
            os.makedirs(target, exist_ok=True)
        else:
            os.mkdir(target)
        return {"path": target, "created": True}
    if op == "fs.delete":
        target = resolve_in_roots(roots, _need_string(args.get("path"), "path"))
        if os.path.isdir(target) and not os.path.islink(target):
            if not args.get("recursive"):
                raise PolicyError("bad_args", "refusing to delete a folder without recursive: true")
            shutil.rmtree(target)
        else:
            os.remove(target)
        return {"path": target, "deleted": True}
    if op == "proc.run":
        return run_command(args.get("argv"), args, ctx)
    if op == "pkg.install":
        manager = _need_string(args.get("manager"), "manager")
        build = PACKAGE_MANAGERS.get(manager)
        if not build:
            raise PolicyError("bad_args", "unknown package manager: %s" % manager)
        packages = args.get("packages")
        if not isinstance(packages, list) or not packages:
            raise PolicyError("bad_args", "packages must be a non-empty list")
        for package in packages:
            if not isinstance(package, str) or not all(ch.isalnum() or ch in "@._:/+-" for ch in package):
                raise PolicyError("bad_args", "bad package name: %s" % package)
        return run_command(build(packages), args, ctx)
    raise PolicyError("unknown_op", "not an effect op: %s" % op)
