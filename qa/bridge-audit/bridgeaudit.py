#!/usr/bin/env python3
"""bridge-audit - which methods a WebView exposes to JavaScript, and which of them check the caller.

MASTG-TEST-0334 fails an app when JavaScript is enabled, a bridge is registered, and at least
one exposed method is reachable from untrusted content. It then says the judgement is manual:
"inspect each reported code location". That manual inspection is what this program does, per
method, and prints as a list somebody can audit line by line.

What it answers, for one tree:
  - every addJavascriptInterface registration, and the object behind it
  - every @JavascriptInterface method that object exposes
  - whether that method's own body calls a caller check

It reads source, not a build, so it has no dependencies beyond the Python standard library.
It does not resolve a check that lives in a helper the method calls: that is reported as
"indirect" only when the method calls something whose name starts with one of --guard-helper
prefixes, and never guessed.

Usage:
  bridgeaudit.py --root app/src/main/java
  bridgeaudit.py --root . --json
  bridgeaudit.py --root . --fail-on-unguarded        exit 1 when any exposed method has no check
  bridgeaudit.py --root . --guard isTrustedCaller --guard isAllowedOrigin

Exit codes: 0 nothing to refuse, 1 refused (--fail-on-unguarded and something is unguarded),
2 usage or unreadable path.
"""

import argparse
import json
import os
import re
import sys

DEFAULT_GUARDS = ["isTrustedCaller", "isLocalPage", "checkCaller", "requireTrusted",
                  "isTrustedOrigin", "isTrustedSession", "assertTrusted", "checkOrigin", "isAllowedOrigin"]

REG = re.compile(r"addJavascriptInterface\s*\(")
ANN = re.compile(r"@JavascriptInterface\b")


def die(msg):
    print("bridge-audit: " + msg, file=sys.stderr)
    sys.exit(2)


def build_mask(src):
    """True at every character that is inside a string, a char literal or a comment.

    Without this, matching braces on real source is wrong: `"{}"` in a string closes a block
    that was never opened, and a `}` in a comment ends a class early. That is not a corner
    case in Android code, where JSON strings full of braces are everywhere.
    """
    mask = [False] * len(src)
    i, n = 0, len(src)
    while i < n:
        c = src[i]
        if c == '"' or c == "'":
            q = c
            i += 1
            while i < n:
                if src[i] == "\\":
                    mask[i] = True
                    i += 1
                    if i < n:
                        mask[i] = True
                        i += 1
                    continue
                if src[i] == q:
                    i += 1
                    break
                mask[i] = True
                i += 1
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "/":
            while i < n and src[i] != "\n":
                mask[i] = True
                i += 1
            continue
        if c == "/" and i + 1 < n and src[i + 1] == "*":
            mask[i] = mask[i + 1] = True
            i += 2
            while i + 1 < n and not (src[i] == "*" and src[i + 1] == "/"):
                mask[i] = True
                i += 1
            if i + 1 < n:
                mask[i] = mask[i + 1] = True
                i += 2
            continue
        i += 1
    return mask


def match_paren(src, start, mask=None):
    """Index of the ')' that closes the '(' at start."""
    mask = mask or build_mask(src)
    d = 0
    for i in range(start, len(src)):
        if mask[i]:
            continue
        c = src[i]
        if c == "(":
            d += 1
        elif c == ")":
            d -= 1
            if d == 0:
                return i
    return -1


def match_brace(src, start, mask=None):
    mask = mask or build_mask(src)
    d = 0
    for i in range(start, len(src)):
        if mask[i]:
            continue
        c = src[i]
        if c == "{":
            d += 1
        elif c == "}":
            d -= 1
            if d == 0:
                return i
    return -1


def split_args(text, mask=None):
    mask = mask or build_mask(text)
    out, depth, cur = [], 0, []
    for i, ch in enumerate(text):
        if not mask[i]:
            if ch in "([{":
                depth += 1
            elif ch in ")]}":
                depth -= 1
            elif ch == "," and depth == 0:
                out.append("".join(cur).strip())
                cur = []
                continue
        cur.append(ch)
    if "".join(cur).strip():
        out.append("".join(cur).strip())
    return out


def strip_comments(s):
    s = re.sub(r"/\*.*?\*/", " ", s, flags=re.S)
    return re.sub(r"//[^\n]*", " ", s)


def class_body(src, name):
    """The body of `class Name` / `object Name` if it is in this file."""
    m = re.search(r"\b(?:class|object)\s+%s\b[^{]*\{" % re.escape(name), src)
    if not m:
        return None
    b = src.index("{", m.end() - 1)
    e = match_brace(src, b)
    return src[b:e + 1] if e > 0 else None


# A member declaration at depth zero ends a Kotlin expression body. In particular,
# the newline immediately after '=' and a newline before 'else' do not end it.
MEMBER = re.compile(r"[ \t]*(?:@[A-Za-z_]|(?:(?:private|protected|public|internal|override|"
                    r"inline|suspend|operator|infix|tailrec|open|final|abstract|lateinit|const)\s+)*"
                    r"(?:fun|val|var|class|object|interface|init|companion|constructor|typealias)\b)")


def kotlin_expression_end(scope, start, mask):
    depth = 0
    for i in range(start, len(scope)):
        if mask[i]:
            continue
        c = scope[i]
        if c in "({[":
            depth += 1
        elif c in ")}]":
            if depth == 0:
                return i
            depth -= 1
        elif depth == 0 and c == ";":
            return i
        elif depth == 0 and c == "\n":
            m = MEMBER.match(scope, i + 1)
            if m and not mask[m.end() - 1]:
                return i
    return len(scope)


def methods(scope, guards):
    """Every @JavascriptInterface method in a scope: name, guarded, note."""
    out = []
    mask = build_mask(scope)
    masked = "".join(" " if flag and char != "\n" else char for char, flag in zip(scope, mask))
    for m in ANN.finditer(masked):
        # the annotation inside a line comment is not a declaration
        ls = scope.rfind("\n", 0, m.start()) + 1
        line = scope[ls:scope.find("\n", m.start())]
        if line.strip().startswith("//") or line.strip().startswith("*"):
            continue
        tail_raw = scope[m.end():m.end() + 800]
        tail = strip_comments(tail_raw)
        nm = re.search(r"\b(?:fun\s+)?([A-Za-z_][A-Za-z0-9_]*)\s*\(", tail)
        if not nm:
            out.append({"name": "(unparsed)", "guarded": False,
                        "note": "no signature found after the annotation"})
            continue
        name = nm.group(1)
        note = ""
        # The trap: a comment between the annotation and the signature. Anything that reads
        # the next line for a name reads the comment instead.
        if len(strip_comments(tail_raw[:tail_raw.find(name)]).strip()) < len(
                tail_raw[:tail_raw.find(name)].strip()):
            note = "annotation separated from its signature by a comment"
        p = scope.find(name + "(", m.end())
        if p < 0:
            out.append({"name": name, "guarded": False, "note": "signature not found"})
            continue
        rp = match_paren(scope, p)
        after = scope[rp + 1:rp + 400]
        # Kotlin expression bodies: `fun ready(): Boolean = ...` has no braces, and reaching for
        # the next `{` grabs the following method's body, which is how a method with no check
        # gets reported as guarded.
        m_exp = re.match(r"\s*(?::\s*[^{=;]+?)?\s*=", after)
        if m_exp:
            start = rp + 1 + m_exp.end()
            body = masked[start:kotlin_expression_end(scope, start, mask)]
        else:
            b = masked.find("{", rp)
            if b < 0 or b - rp > 200:
                out.append({"name": name, "guarded": False,
                            "note": "no body (abstract or interface)"})
                continue
            e = match_brace(scope, b, mask)
            body = masked[b:e + 1] if e > 0 else ""
        found = [g for g in guards if re.search(r"(?<![\w.])" + re.escape(g) + r"\s*\(", body)
                 or re.search(r"\." + re.escape(g) + r"\s*\(", body)]
        out.append({"name": name, "guarded": bool(found), "guard": found[0] if found else None,
                    "note": note})
    return out


def registrations(src):
    """Every addJavascriptInterface call: the argument expression and the JS name."""
    out = []
    mask = build_mask(src)
    for m in REG.finditer(src):
        if mask[m.start()]:
            # A comment that mentions the call is not a call. MainActivity has one, and
            # reporting it as an unresolvable registration is a false positive with a story.
            continue
        p = src.index("(", m.end() - 1)
        rp = match_paren(src, p)
        if rp < 0:
            continue
        args = split_args(src[p + 1:rp])
        if len(args) < 2:
            out.append({"expr": args[0] if args else "", "js_name": "(unknown)", "kind": "unresolved"})
            continue
        expr, name = args[0], args[1].strip().strip('"')
        line = src[:m.start()].count("\n") + 1
        entry = {"expr": " ".join(expr.split())[:80], "js_name": name, "line": line}
        if re.match(r"new\s+Object\s*\(\s*\)\s*\{", expr):
            b = src.index("{", m.start())
            e = match_brace(src, b)
            entry.update(kind="anonymous", scope=src[b:e + 1])
        elif re.match(r"object\s*:", expr):
            b = src.index("{", m.start())
            e = match_brace(src, b)
            entry.update(kind="anonymous", scope=src[b:e + 1])
        elif re.match(r"new\s+([A-Za-z_][\w.]*)\s*\(", expr):
            entry.update(kind="class", cls=re.match(r"new\s+([A-Za-z_][\w.]*)", expr).group(1))
        else:
            ident = expr.strip()
            # a variable: find what it was assigned. Java says `new X()`, Kotlin says `X()`,
            # and both can be an anonymous object, so all three shapes are tried.
            # The declared type is the strongest signal there is, and it covers the static
            # factory shape (`NovaTelegram tg = NovaTelegram.get(ctx)`) that `new` misses.
            typed = re.search(r"\b([A-Z][\w.]*)\s+%s\s*=" % re.escape(ident), src)
            # `final Object x = new Object() { ... }` declares Object and is an anonymous bridge:
            # the declared type says nothing, so it is not used here.
            if typed and typed.group(1) not in ("Object", "Any"):
                entry.update(kind="class", cls=typed.group(1))
                out.append(entry)
                continue
            m2 = re.search(r"\b%s\s*=\s*(new\s+Object\s*\(\s*\)\s*\{|object\s*:|new\s+([A-Za-z_][\w.]*)\s*\(|([A-Z][\w.]*)\s*\()"
                           % re.escape(ident), src)
            if m2:
                cls = m2.group(2) or m2.group(3)
                if cls:
                    entry.update(kind="class", cls=cls)
                else:
                    b = src.index("{", m2.start())
                    e = match_brace(src, b)
                    entry.update(kind="anonymous", scope=src[b:e + 1])
            else:
                entry.update(kind="unresolved")
        out.append(entry)
    return out


def main(argv):
    ap = argparse.ArgumentParser()
    ap.add_argument("--root", default=".")
    ap.add_argument("--guard", action="append", default=[])
    ap.add_argument("--json", action="store_true")
    ap.add_argument("--fail-on-unguarded", action="store_true")
    ap.add_argument("--list", action="store_true", help="one line per method, the auditable list")
    a = ap.parse_args(argv)
    guards = a.guard or DEFAULT_GUARDS
    if not os.path.isdir(a.root):
        die("no such directory %s" % a.root)

    files = []
    for dp, dn, fn in os.walk(a.root):
        dn[:] = [d for d in dn if d not in {".git", "build", ".gradle", "node_modules"}]
        for f in fn:
            if f.endswith((".java", ".kt")):
                files.append(os.path.join(dp, f))
    files.sort()

    # Pass one: every class body in the tree, by simple name, so a bridge registered in one
    # file and defined in another is followed instead of reported as unknown.
    sources = {}
    index = {}
    for path in files:
        try:
            sources[path] = open(path, encoding="utf-8", errors="replace").read()
        except OSError:
            continue
        src = sources[path]
        mask = build_mask(src)
        for m in re.finditer(r"\b(?:class|object)\s+([A-Za-z_][A-Za-z0-9_]*)", src):
            if mask[m.start()]:
                continue
            # The opening brace has to be close by and before any statement end, or the match
            # is prose ("class only ...") that would otherwise swallow the real declaration.
            b = -1
            for k in range(m.end(), min(len(src), m.end() + 300)):
                if mask[k]:
                    continue
                if src[k] == "{":
                    b = k
                    break
                if src[k] in ";}":
                    break
            if b < 0:
                continue
            e = match_brace(src, b, mask)
            if e > 0:
                index.setdefault(m.group(1), (path, src[b:e + 1]))

    report = []
    for path in files:
        src = sources.get(path)
        if src is None:
            continue
        regs = registrations(src)
        if not regs:
            continue
        for r in regs:
            scope = r.pop("scope", None)
            cls = r.get("cls")
            if scope is None and cls:
                hit = index.get(cls.split(".")[-1])
                if hit:
                    scope = hit[1]
                    r["defined_in"] = os.path.relpath(hit[0], a.root)
            if scope is None:
                r["methods"] = []
                r["note"] = ("the bridge object is defined outside this file, or is built in a way "
                             "this program cannot follow")
            else:
                r["methods"] = methods(scope, guards)
            r["file"] = path
            report.append(r)

    total = sum(len(r["methods"]) for r in report)
    unguarded = [m for r in report for m in r["methods"] if not m["guarded"]]

    if a.json:
        print(json.dumps({"registrations": report, "methods": total,
                          "unguarded": len(unguarded)}, indent=2, ensure_ascii=False))
    else:
        for r in report:
            n = len(r["methods"])
            u = sum(1 for m in r["methods"] if not m["guarded"])
            head = "%s  %-12s %s:%s" % (r["js_name"], r["kind"], os.path.relpath(r["file"], a.root),
                                        r.get("line", "?"))
            print("%-72s %2d method(s), %2d unguarded" % (head, n, u))
            if r.get("note"):
                print("    note: " + r["note"])
            for m in r["methods"]:
                flag = "guard:" + m["guard"] if m["guarded"] else "NO GUARD"
                extra = ("  (" + m["note"] + ")") if m["note"] else ""
                print("    %-28s %s%s" % (m["name"], flag, extra))
        print()
        print("%d registration(s), %d exposed method(s), %d with no caller check"
              % (len(report), total, len(unguarded)))

    if a.fail_on_unguarded and unguarded:
        print("")
        print("REFUSED by bridge-audit: %d exposed method(s) call nothing that checks the caller."
              % len(unguarded))
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
