"""Nova Desktop Agent - path jail, operation classification and the approval policy.

Three answers, not two (Fathy, 23 Dec 2026):
  auto  - run it now, no question: reading, searching, running, building, tests, local git,
          writing inside the project folder.
  ask   - wait for an explicit approval: anything that leaves the machine, touches system
          files, or reaches outside the project folder.
  deny  - never run it: anything to do with money. Not "wait for approval" - refused, and the
          answer says money is forbidden unless Fathy says otherwise.

Money is the one thing a command may not do, so it is checked on the command itself
(program, subcommand, and the arguments that name a target), not on the words in a message:
`git commit -m "fix the payment bug"` is a commit, not a payment.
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


# ---------------------------------------------------------------- approval policy

AUTO = "auto"
ASK = "ask"
DENY = "deny"

# برامج بتاعتها فلوس. لو البرنامج نفسه واحد منهم، الأمر بيترفض مهما كانت الوسايط.
MONEY_PROGRAMS = {
    "stripe", "paypal", "venmo", "cashapp", "wise", "revolut", "klarna", "afterpay", "square",
    "binance", "coinbase", "kraken", "metamask", "phantom", "ledger-live", "trezor", "exodus",
    "paymob", "fawry", "instapay", "payoneer", "2checkout", "paddle", "lemonsqueezy", "gumroad",
}

# كلمة فلوس في مكان الأمر (argv[1] / argv[2] لبرامج معروفة)، مش في نص رسالة.
MONEY_WORDS = {
    "pay", "payment", "payments", "purchase", "buy", "checkout", "subscribe", "subscription",
    "transfer", "donate", "tip", "billing", "invoice", "topup", "top-up", "deposit", "withdraw",
    "refund", "charge",
}

# أوامر ثانوية معناها دفع/تحصيل في برامج معروفة.
MONEY_PAIRS = {
    ("npm", "publish"), ("yarn", "publish"), ("pnpm", "publish"), ("pip", "upload"),
    ("twine", "upload"), ("cargo", "publish"), ("gem", "push"), ("nuget", "push"),
}

# مجلدات/أسماء فيها مفاتيح أو محافظ. أي أمر بيلمسها بيترفض، حتى لو قراية.
WALLET_WORDS = (
    "wallet", "keystore", "seed", "mnemonic", "private_key", "privatekey", "id_rsa", "id_ed25519",
    ".ssh", ".aws", ".gnupg", ".kube", ".npmrc", ".pypirc", "metamask", "phantom", "ledger",
    "trezor", "coinbase", "binance", ".env", "credentials", "keychain",
)

# برامج بترفع على النت أو بتخرج من الجهاز.
NETWORK_PROGRAMS = {
    "curl", "wget", "http", "https", "httpie", "scp", "sftp", "rsync", "ssh", "telnet", "nc",
    "ftp", "aws", "gcloud", "az", "docker", "kubectl", "heroku", "vercel", "netlify", "flyctl",
    "ngrok", "rclone", "gh",
}

# أوامر ثانوية بترفع على النت.
NETWORK_PAIRS = {
    ("git", "push"), ("git", "remote"), ("npm", "publish"), ("yarn", "publish"), ("pnpm", "publish"),
    ("docker", "push"), ("docker", "login"), ("gh", "release"), ("gh", "api"), ("cargo", "publish"),
    ("twine", "upload"), ("pip", "upload"), ("gem", "push"),
}

# برامج بتعدّل النظام.
SYSTEM_PROGRAMS = {
    "sudo", "su", "doas", "systemctl", "service", "launchctl", "apt", "apt-get", "dpkg", "yum",
    "dnf", "pacman", "brew", "chmod", "chown", "chgrp", "mount", "umount", "kill", "pkill",
    "shutdown", "reboot", "halt", "reg", "netsh", "sc", "setx", "diskutil", "mkfs", "fdisk",
}

SYSTEM_PREFIXES = (
    "/etc", "/usr", "/bin", "/sbin", "/var", "/boot", "/dev", "/proc", "/sys", "/lib", "/opt",
    "/System", "/Library", "C:\\Windows", "C:\\Program Files", "C:\\ProgramData",
)


def _prog(argv):
    first = str(argv[0]).replace("\\", "/")
    return first.rsplit("/", 1)[-1].lower()


def _tokens(argv):
    return [str(a) for a in argv if isinstance(a, str)]


def _touches_wallet(argv):
    for token in _tokens(argv):
        low = token.lower()
        for word in WALLET_WORDS:
            if word in low:
                return word
    return None


def _money_reason(argv):
    if not argv:
        return None
    prog = _prog(argv)
    if prog in MONEY_PROGRAMS:
        return "the command is a payment tool (%s)" % prog
    sub = str(argv[1]).lower() if len(argv) > 1 else ""
    if (prog, sub) in MONEY_PAIRS:
        return "the command pays or charges (%s %s)" % (prog, sub)
    if prog in ("npm", "yarn", "pnpm", "pip", "cargo", "gem", "docker", "git", "gh", "aws", "gcloud"):
        if sub in MONEY_WORDS:
            return "the command's subcommand is money (%s %s)" % (prog, sub)
    for token in argv[1:3]:
        if str(token).lower() in MONEY_WORDS:
            return "the command names money (%s)" % token
    return None


def _network_reason(argv):
    if not argv:
        return None
    prog = _prog(argv)
    sub = str(argv[1]).lower() if len(argv) > 1 else ""
    if (prog, sub) in NETWORK_PAIRS:
        return "the command uploads or leaves the machine (%s %s)" % (prog, sub)
    if prog in NETWORK_PROGRAMS:
        return "the command talks to the network (%s)" % prog
    return None


def _system_reason(argv, roots):
    if not argv:
        return None
    prog = _prog(argv)
    if prog in SYSTEM_PROGRAMS:
        return "the command changes the system (%s)" % prog
    for token in _tokens(argv)[1:]:
        low = token.replace("\\", "/")
        if any(low.startswith(prefix.replace("\\", "/")) for prefix in SYSTEM_PREFIXES):
            return "the command touches a system path (%s)" % token
        if os.path.isabs(token) and not any(is_inside(root, token) for root in roots or []):
            return "the command reaches outside the project (%s)" % token
    return None


def decide(op, args=None, roots=None):
    """(decision, reason) للأمر. القرار الأول اللي بيرجع هو اللي بيمشي."""
    args = args or {}
    roots = [os.path.realpath(r) for r in (roots or [])]

    if op == "proc.run":
        argv = args.get("argv")
        if not isinstance(argv, list) or not argv:
            return DENY, "no command to run"
        money = _money_reason(argv)
        if money:
            return DENY, "money is forbidden: " + money + ". Only Fathy can allow a money command."
        wallet = _touches_wallet(argv)
        if wallet:
            return DENY, "the command touches a wallet or keys folder (%s)" % wallet
        system = _system_reason(argv, roots)
        if system:
            return ASK, system
        network = _network_reason(argv)
        if network:
            return ASK, network
        return AUTO, ""

    if op in ("pkg.install",):
        packages = args.get("packages")
        text = " ".join(str(p) for p in packages) if isinstance(packages, list) else ""
        low = text.lower()
        if any(word in low for word in ("wallet", "crypto", "web3", "metamask")):
            return DENY, "the package is a wallet or crypto tool"
        return ASK, "installing packages changes the machine"

    if op == "fs.write" or op == "fs.mkdir":
        path = args.get("path")
        if isinstance(path, str) and path:
            wallet = _touches_wallet([path])
            if wallet:
                return DENY, "the path is a wallet or keys folder (%s)" % wallet
            if not any(is_inside(root, path) for root in roots):
                return ASK, "writing outside the project folder"
        return AUTO, ""

    if op == "fs.delete":
        path = args.get("path")
        if isinstance(path, str) and path:
            wallet = _touches_wallet([path])
            if wallet:
                return DENY, "the path is a wallet or keys folder (%s)" % wallet
            if not any(is_inside(root, path) for root in roots):
                return ASK, "deleting outside the project folder"
        return AUTO, ""

    return AUTO, ""
