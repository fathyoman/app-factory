#!/usr/bin/env python3
"""Tie a built libnova_llama.so to the llama.cpp commit it claims to come from.

A hash of the output cannot do this: the same source built twice differs by timestamps and paths.
What the compiler does leave behind is the set of source files it read, baked in as
`/tmp/llama.cpp/...` strings. If every one of those paths exists at the pinned commit, the binary
was built from that tree (or one that contains it); if any path is missing, it came from somewhere
else.

    scripts/llama-provenance.py <so> <pin> <strings-tool>

Prints "OK <n>" when every path is at the pin, "MISMATCH <n> <missing> <sample>" when some are not,
and "ERROR <message>" when the check could not run. Exit 0 in the first case, 1 otherwise.
"""
import json
import subprocess
import sys
import urllib.request

PREFIX = '/tmp/llama.cpp/'


def main() -> int:
    if len(sys.argv) < 4:
        print('ERROR usage: llama-provenance.py <so> <pin> <strings-tool>')
        return 1
    so, pin, strings = sys.argv[1], sys.argv[2], sys.argv[3]

    out = subprocess.run([strings, so], capture_output=True, text=True).stdout
    refs = sorted({line.strip()[len(PREFIX):] for line in out.splitlines() if line.startswith(PREFIX)})
    if not refs:
        print('ERROR no source paths in the binary')
        return 1

    try:
        req = urllib.request.Request(
            'https://api.github.com/repos/ggml-org/llama.cpp/git/trees/%s?recursive=1' % pin,
            headers={'User-Agent': 'nova-build'})
        tree = json.load(urllib.request.urlopen(req, timeout=60))
    except Exception as exc:  # network, 404, rate limit: none of them may pass as success
        print('ERROR could not read the tree at %s: %s' % (pin, exc))
        return 1

    if 'tree' not in tree:
        print('ERROR commit %s has no tree' % pin)
        return 1
    present = {t['path'] for t in tree['tree'] if t['type'] == 'blob'}
    missing = [r for r in refs if r not in present]
    if missing:
        print('MISMATCH %d %d %s' % (len(refs), len(missing), ','.join(missing[:3])))
        return 1
    print('OK %d' % len(refs))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
