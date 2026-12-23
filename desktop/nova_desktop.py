#!/usr/bin/env python3
"""Nova Desktop Agent - command line.

  serve      run in the foreground (systemd / debugging)
  start      run in the background
  stop       stop the background process
  status     is it running, on which address, with which folders
  pair       show a one-time pairing code
  roots      show or set the folders the phone may read
  clients    list paired phones; `clients unpair <id>` revokes one
  autostart  enable | disable | status
  logs       tail the audit log
  selftest   run the end-to-end checks on this machine
"""
import http.client
import json
import os
import signal
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
if HERE not in sys.path:
    sys.path.insert(0, HERE)

from nova.config import APP_DIR, ensure_dir, load_or_create_config, save_config, set_roots  # noqa: E402
from nova.audit import Audit  # noqa: E402
from nova import autostart  # noqa: E402
from nova.net import lan_addresses, resolve_bind_host  # noqa: E402

SCRIPT = os.path.abspath(__file__)


def _utf8_console():
    for stream in (sys.stdout, sys.stderr):
        try:
            stream.reconfigure(encoding="utf-8", errors="replace")
        except (AttributeError, ValueError):
            pass


def parse_args(argv):
    flags, positional = {}, []
    i = 0
    while i < len(argv):
        token = argv[i]
        if token.startswith("--"):
            key, _, inline = token[2:].partition("=")
            key = "".join(part.capitalize() if idx else part for idx, part in enumerate(key.split("-")))
            if inline:
                flags[key] = inline
            elif i + 1 < len(argv) and not argv[i + 1].startswith("--"):
                i += 1
                flags[key] = argv[i]
            else:
                flags[key] = True
        else:
            positional.append(token)
        i += 1
    return flags, positional


def data_dir_from(flags):
    return os.path.abspath(str(flags["dir"])) if flags.get("dir") else APP_DIR


def pid_file(data_dir):
    return os.path.join(data_dir, "nova-desktop.pid")


def read_pid(data_dir):
    try:
        with open(pid_file(data_dir), "r", encoding="utf-8") as handle:
            pid = int(handle.read().strip())
        return pid if pid > 0 else None
    except (OSError, ValueError):
        return None


def alive(pid):
    if not pid:
        return False
    if sys.platform.startswith("win"):
        try:
            out = subprocess.run(["tasklist", "/FI", "PID eq %d" % pid], stdout=subprocess.PIPE,
                                 stderr=subprocess.DEVNULL, timeout=15)
            return str(pid) in out.stdout.decode("utf-8", errors="replace")
        except (OSError, subprocess.SubprocessError):
            return False
    try:
        os.kill(pid, 0)
        return True
    except PermissionError:
        return True
    except OSError:
        return False


def banner(lines):
    width = max(len(line) for line in lines) + 4
    print("=" * width)
    for line in lines:
        print("  " + line)
    print("=" * width)


def big_code(code):
    shown = "%s-%s" % (code[:4], code[4:])
    banner(["كود الإقران / pairing code", "", "      " + shown, "",
            "ادخله في تطبيق نوفا على الموبايل (مرة واحدة)"])
    return shown


# ---------------------------------------------------------------- commands
def command_serve(flags):
    from nova.server import NovaState, start_listeners

    data_dir = data_dir_from(flags)
    ensure_dir(data_dir)
    cfg = load_or_create_config(data_dir)
    if flags.get("port"):
        cfg["port"] = int(flags["port"])
    if flags.get("bind"):
        cfg["bind"] = str(flags["bind"])
    if flags.get("roots"):
        set_roots(cfg, str(flags["roots"]).split(","))
    save_config(cfg, data_dir)

    audit = Audit(data_dir)
    state = NovaState(data_dir, cfg, audit)
    host = resolve_bind_host(cfg["bind"])
    servers, _threads = start_listeners(state, host, cfg["port"])

    with open(pid_file(data_dir), "w", encoding="utf-8") as handle:
        handle.write("%d\n" % os.getpid())

    print("Nova Desktop Agent %d listening on %s:%d" % (os.getpid(), host, cfg["port"]))
    print("data: %s" % data_dir)
    print("folders the phone may reach: %s" % ", ".join(cfg["roots"]))
    print("LAN addresses: %s" % (", ".join(lan_addresses()) or "none"))
    if not cfg["clients"]:
        big_code(state.new_pairing_code()["code"])
        print("بعد الإقران الأول، أي كود جديد بيطلع بالأمر: pair.cmd")
    else:
        print("paired phones: %d" % len(cfg["clients"]))
    sys.stdout.flush()

    def shutdown(signum, frame):
        print("\nshutting down")
        for server in servers:
            server.shutdown()
        try:
            os.remove(pid_file(data_dir))
        except OSError:
            pass
        sys.exit(0)

    signal.signal(signal.SIGINT, shutdown)
    try:
        signal.signal(signal.SIGTERM, shutdown)
    except (AttributeError, ValueError):
        pass
    while True:
        time.sleep(1)


def command_start(flags):
    data_dir = data_dir_from(flags)
    ensure_dir(data_dir)
    load_or_create_config(data_dir)
    pid = read_pid(data_dir)
    if alive(pid):
        print("already running (pid %d)" % pid)
        return
    log_path = os.path.join(data_dir, "daemon.log")
    args = [sys.executable, SCRIPT, "serve", "--dir", data_dir]
    for key in ("port", "bind", "roots"):
        if flags.get(key):
            args.extend(["--" + key, str(flags[key])])
    log = open(log_path, "ab")
    kwargs = {"stdout": log, "stderr": log, "stdin": subprocess.DEVNULL, "close_fds": True}
    if sys.platform.startswith("win"):
        kwargs["creationflags"] = 0x00000008 | 0x00000200  # DETACHED_PROCESS | CREATE_NEW_PROCESS_GROUP
    else:
        kwargs["start_new_session"] = True
    child = subprocess.Popen(args, **kwargs)
    log.close()
    deadline = time.time() + 4
    while time.time() < deadline:
        pid = read_pid(data_dir)
        if pid and alive(pid):
            break
        time.sleep(0.15)
    if not alive(read_pid(data_dir)):
        print("failed to start; see %s" % log_path)
        try:
            with open(log_path, "r", encoding="utf-8", errors="replace") as handle:
                print("\n".join(handle.read().split("\n")[-15:]))
        except OSError:
            pass
        sys.exit(1)
    print("started in the background (pid %d)" % read_pid(data_dir))
    print("log: %s" % log_path)


def command_stop(flags):
    data_dir = data_dir_from(flags)
    pid = read_pid(data_dir)
    if not alive(pid):
        print("not running")
        try:
            os.remove(pid_file(data_dir))
        except OSError:
            pass
        return
    try:
        if sys.platform.startswith("win"):
            subprocess.run(["taskkill", "/PID", str(pid), "/T", "/F"],
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=20)
        else:
            os.kill(pid, signal.SIGTERM)
    except OSError:
        pass
    deadline = time.time() + 6
    while time.time() < deadline and alive(pid):
        time.sleep(0.1)
    if alive(pid):
        try:
            os.kill(pid, signal.SIGKILL if hasattr(signal, "SIGKILL") else signal.SIGTERM)
        except OSError:
            pass
    try:
        os.remove(pid_file(data_dir))
    except OSError:
        pass
    print("stopped")


def command_status(flags):
    data_dir = data_dir_from(flags)
    cfg = load_or_create_config(data_dir)
    pid = read_pid(data_dir)
    running = alive(pid)
    host = resolve_bind_host(cfg["bind"])
    print("running: %s" % ("yes (pid %d)" % pid if running else "no"))
    print("address: http://%s:%d  (bind: %s)" % (host, cfg["port"], cfg["bind"]))
    print("data: %s" % data_dir)
    print("roots: %s" % ", ".join(cfg["roots"]))
    clients = cfg["clients"]
    print("clients: %d%s" % (len(clients), (" (%s)" % ", ".join(c["name"] for c in clients)) if clients else ""))
    auto = autostart.status()
    print("autostart: %s" % (", ".join(auto["files"]) if auto["enabled"] else "off"))


def control_request(data_dir, method, path, body=None):
    cfg = load_or_create_config(data_dir)
    try:
        with open(os.path.join(data_dir, "control.token"), "r", encoding="utf-8") as handle:
            token = handle.read().strip()
    except OSError:
        token = ""
    payload = json.dumps(body).encode("utf-8") if body is not None else b""
    connection = http.client.HTTPConnection("127.0.0.1", cfg["port"], timeout=6)
    try:
        connection.request(method, path, body=payload, headers={
            "content-type": "application/json",
            "content-length": str(len(payload)),
            "x-nova-control": token,
        })
        response = connection.getresponse()
        text = response.read().decode("utf-8", errors="replace")
        try:
            return response.status, json.loads(text), text
        except ValueError:
            return response.status, None, text
    finally:
        connection.close()


def command_pair(flags):
    data_dir = data_dir_from(flags)
    if flags.get("roots"):
        cfg = load_or_create_config(data_dir)
        set_roots(cfg, str(flags["roots"]).split(","))
        save_config(cfg, data_dir)
        print("roots: %s" % ", ".join(cfg["roots"]))
    if not alive(read_pid(data_dir)):
        print("البرنامج مش شغال. شغّله الأول: start.cmd")
        sys.exit(1)
    try:
        status, payload, text = control_request(data_dir, "POST", "/v1/pairing/code", {})
    except OSError as err:
        print("مش قادر أوصل للبرنامج: %s" % err)
        sys.exit(1)
    if status != 200 or not payload or not payload.get("code"):
        print("تعذر توليد كود: %s %s" % (status, text))
        sys.exit(1)
    big_code(payload["code"])
    print("ينتهي: %s" % time.strftime("%H:%M", time.localtime()))
    print("عنوان الكمبيوتر على الشبكة: %s:%d" % (resolve_bind_host(load_or_create_config(data_dir)["bind"]), payload["port"]))


def command_roots(flags, positional):
    data_dir = data_dir_from(flags)
    cfg = load_or_create_config(data_dir)
    if positional:
        set_roots(cfg, positional)
        save_config(cfg, data_dir)
        print("roots: %s" % ", ".join(cfg["roots"]))
        return
    print("\n".join(cfg["roots"]))


def command_clients(flags, positional):
    data_dir = data_dir_from(flags)
    cfg = load_or_create_config(data_dir)
    if positional and positional[0] == "unpair":
        target = positional[1] if len(positional) > 1 else ""
        before = len(cfg["clients"])
        cfg["clients"] = [c for c in cfg["clients"] if c["id"] != target]
        save_config(cfg, data_dir)
        print("no such client" if len(cfg["clients"]) == before else "unpaired %s" % target)
        return
    if not cfg["clients"]:
        print("no paired clients")
        return
    for client in cfg["clients"]:
        print("%s  %s  paired %s  last seen %s" % (client["id"], client["name"],
                                                   client.get("pairedAt", "-"), client.get("lastSeenAt", "-")))


def command_logs(flags):
    data_dir = data_dir_from(flags)
    entries = Audit(data_dir).tail(int(flags.get("n") or 30))
    if not entries:
        print("log is empty")
        return
    for entry in reversed(entries):
        parts = [entry.get("ts", ""), entry.get("event", ""), entry.get("op", ""),
                 entry.get("clientName") or entry.get("client") or "",
                 "FAIL" if entry.get("ok") is False else "",
                 entry.get("error") or entry.get("reason") or ""]
        print("  ".join(str(part) for part in parts if part))


def command_autostart(flags, positional):
    data_dir = data_dir_from(flags)
    action = positional[0] if positional else "status"
    if action == "enable":
        print(json.dumps(autostart.enable(data_dir), ensure_ascii=False, indent=2))
    elif action == "disable":
        print(json.dumps(autostart.disable(), ensure_ascii=False, indent=2))
    else:
        print(json.dumps(autostart.status(), ensure_ascii=False, indent=2))


def command_selftest(flags):
    from nova.selftest import run
    return run()


def usage():
    print(__doc__)


def main():
    _utf8_console()
    flags, positional = parse_args(sys.argv[1:])
    command = positional.pop(0) if positional else "status"
    if command == "serve":
        return command_serve(flags)
    if command == "start":
        return command_start(flags)
    if command == "stop":
        return command_stop(flags)
    if command == "status":
        return command_status(flags)
    if command == "pair":
        return command_pair(flags)
    if command == "roots":
        return command_roots(flags, positional)
    if command == "clients":
        return command_clients(flags, positional)
    if command == "logs":
        return command_logs(flags)
    if command == "autostart":
        return command_autostart(flags, positional)
    if command == "selftest":
        sys.exit(command_selftest(flags))
    if command in ("help", "--help", "-h"):
        return usage()
    print("unknown command: %s" % command)
    usage()
    sys.exit(1)


if __name__ == "__main__":
    main()
