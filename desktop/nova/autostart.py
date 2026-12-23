"""Nova Desktop Agent - start with the machine.

Windows: a .vbs in the per-user Startup folder runs the agent with no window.
Linux: a systemd user unit when systemd is available, else an XDG autostart file.
Both are per-user: no admin rights, nothing machine-wide.
"""
import os
import shutil
import subprocess
import sys

SCRIPT = os.path.abspath(os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "nova_desktop.py"))
PYTHON = os.path.abspath(sys.executable)


def _startup_dir():
    appdata = os.environ.get("APPDATA") or os.path.join(os.path.expanduser("~"), "AppData", "Roaming")
    return os.path.join(appdata, "Microsoft", "Windows", "Start Menu", "Programs", "Startup")


def _windows_file():
    return os.path.join(_startup_dir(), "nova-desktop.vbs")


def _windows_script(data_dir):
    lines = [
        "' Nova Desktop Agent - starts with Windows, no console window.",
        "Set sh = CreateObject(\"WScript.Shell\")",
        "q = Chr(34)",
        "cmd = q & \"%s\" & q & \" \" & q & \"%s\" & q & \" start --dir \" & q & \"%s\" & q" % (PYTHON, SCRIPT, data_dir),
        "sh.Run cmd, 0, False",
        "",
    ]
    return "\r\n".join(lines)


def _unit_file():
    return os.path.join(os.path.expanduser("~"), ".config", "systemd", "user", "nova-desktop.service")


def _unit(data_dir):
    return "\n".join([
        "[Unit]",
        "Description=Nova Desktop Agent",
        "After=network-online.target",
        "",
        "[Service]",
        "Type=simple",
        "ExecStart=\"%s\" \"%s\" serve --dir \"%s\"" % (PYTHON, SCRIPT, data_dir),
        "Restart=on-failure",
        "RestartSec=5",
        "",
        "[Install]",
        "WantedBy=default.target",
        "",
    ])


def _xdg_file():
    return os.path.join(os.path.expanduser("~"), ".config", "autostart", "nova-desktop.desktop")


def _xdg(data_dir):
    return "\n".join([
        "[Desktop Entry]",
        "Type=Application",
        "Name=Nova Desktop Agent",
        "Exec=\"%s\" \"%s\" serve --dir \"%s\"" % (PYTHON, SCRIPT, data_dir),
        "X-GNOME-Autostart-enabled=true",
        "Terminal=false",
        "",
    ])


def _has_systemd_user():
    if not shutil.which("systemctl"):
        return False
    try:
        result = subprocess.run(["systemctl", "--user", "show-environment"],
                                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=10)
        return result.returncode == 0
    except (OSError, subprocess.SubprocessError):
        return False


def enable(data_dir):
    if sys.platform.startswith("win"):
        os.makedirs(_startup_dir(), exist_ok=True)
        with open(_windows_file(), "w", encoding="utf-8", newline="\r\n") as handle:
            handle.write(_windows_script(data_dir))
        return {"ok": True, "mechanism": "windows-startup-folder", "file": _windows_file()}
    if sys.platform.startswith("linux"):
        if _has_systemd_user():
            path = _unit_file()
            os.makedirs(os.path.dirname(path), exist_ok=True)
            with open(path, "w", encoding="utf-8") as handle:
                handle.write(_unit(data_dir))
            try:
                subprocess.run(["systemctl", "--user", "enable", "--now", "nova-desktop.service"],
                               stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=30)
            except (OSError, subprocess.SubprocessError):
                pass
            return {"ok": True, "mechanism": "systemd-user", "file": path}
        path = _xdg_file()
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "w", encoding="utf-8") as handle:
            handle.write(_xdg(data_dir))
        return {"ok": True, "mechanism": "xdg-autostart", "file": path}
    return {"ok": False, "mechanism": "unsupported", "detail": "no autostart recipe for %s" % sys.platform}


def disable():
    removed = []
    if sys.platform.startswith("win"):
        path = _windows_file()
        if os.path.exists(path):
            os.remove(path)
            removed.append(path)
        return {"ok": True, "removed": removed}
    if os.path.exists(_unit_file()):
        try:
            subprocess.run(["systemctl", "--user", "disable", "--now", "nova-desktop.service"],
                           stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, timeout=30)
        except (OSError, subprocess.SubprocessError):
            pass
        os.remove(_unit_file())
        removed.append(_unit_file())
    if os.path.exists(_xdg_file()):
        os.remove(_xdg_file())
        removed.append(_xdg_file())
    return {"ok": True, "removed": removed}


def status():
    paths = [_windows_file()] if sys.platform.startswith("win") else [_unit_file(), _xdg_file()]
    present = [path for path in paths if os.path.exists(path)]
    return {"enabled": bool(present), "files": present}
