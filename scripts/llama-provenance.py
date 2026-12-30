#!/usr/bin/env python3
"""Tie a built libnova_llama.so to the llama.cpp commit it claims to come from.

A hash of the output cannot do this: the same source built twice differs by timestamps and paths.
What the compiler does leave behind is the set of source files it read, baked in as
`/tmp/llama.cpp/...` strings. If every one of those paths exists at the pinned commit, the binary
was built from that tree (or one that contains it); if any path is missing, it came from somewhere
else.

    scripts/llama-provenance.py <so> <pin> <strings-tool>

Prints "OK <n> source=<where>" when every path is at the pin, "MISMATCH <n> <missing> <sample>"
when some are not, and "ERROR <message>" when the check could not run. Exit 0 in the first case,
1 otherwise.

Where the tree is read from, and why (22 December): the tree used to come from
api.github.com/git/trees, which gives an unauthenticated caller 60 requests an hour per IP. Hosted
runners share IPs, so the quota is spent by other people's builds, and this check failed a release
(run 216) with "HTTP Error 403: rate limit exceeded" before the APK was ever built. It now reads the
pinned source archive from codeload.github.com, which is not behind that quota, and keeps the API as
a fallback that waits for the quota to reset instead of failing the build on it. No token is used
anywhere: the repository builds without credentials, so a spent quota must slow the check down, not
stop it.
"""
import json
import posixpath
import subprocess
import sys
import tarfile
import time
import urllib.error
import urllib.request

PREFIX = '/tmp/llama.cpp/'
TARBALL = 'https://codeload.github.com/ggml-org/llama.cpp/tar.gz/%s'
TREE_API = 'https://api.github.com/repos/ggml-org/llama.cpp/git/trees/%s?recursive=1'
UA = {'User-Agent': 'nova-build'}
# How long the fallback is willing to wait for the API quota to reset before it gives up. A build
# that waits a couple of minutes is fine; one that waits an hour is not, and the caller turns a
# give-up into a failed check, never into a pass.
MAX_WAIT_SECONDS = 180


def tree_from_tarball(pin):
    """Every blob path at the pin, read from the source archive (no API quota, no token)."""
    req = urllib.request.Request(TARBALL % pin, headers=UA)
    with urllib.request.urlopen(req, timeout=300) as resp:
        with tarfile.open(fileobj=resp, mode='r|gz') as tar:
            paths = set()
            for member in tar:
                if not member.isfile():
                    continue
                # the archive wraps everything in "llama.cpp-<sha>/"; drop that first part
                parts = member.name.split('/', 1)
                if len(parts) == 2 and parts[1]:
                    paths.add(parts[1])
            return paths


def tree_from_api(pin):
    """Fallback: the tree API, waiting out a spent quota instead of failing on it."""
    for attempt in range(3):
        req = urllib.request.Request(TREE_API % pin, headers=UA)
        try:
            body = json.load(urllib.request.urlopen(req, timeout=60))
        except urllib.error.HTTPError as exc:
            remaining = (exc.headers.get('X-RateLimit-Remaining') if exc.headers else None)
            reset = (exc.headers.get('X-RateLimit-Reset') if exc.headers else None)
            spent = exc.code == 403 and remaining == '0' and reset
            if not spent:
                raise
            wait = int(reset) - int(time.time()) + 1
            if wait <= 0:
                wait = 1
            if wait > MAX_WAIT_SECONDS:
                raise RuntimeError('api quota is spent and the reset is %ds away, longer than the %ds this check will wait'
                                   % (wait, MAX_WAIT_SECONDS))
            time.sleep(wait)
            continue
        if 'tree' not in body:
            raise RuntimeError('commit %s has no tree' % pin)
        return {t['path'] for t in body['tree'] if t['type'] == 'blob'}
    raise RuntimeError('api quota still spent after 3 attempts')


def main() -> int:
    if len(sys.argv) < 4:
        print('ERROR usage: llama-provenance.py <so> <pin> <strings-tool>')
        return 1
    so, pin, strings = sys.argv[1], sys.argv[2], sys.argv[3]

    out = subprocess.run([strings, so], capture_output=True, text=True).stdout
    refs = sorted({posixpath.normpath(line.strip()[len(PREFIX):])
                   for line in out.splitlines() if line.startswith(PREFIX)})
    if not refs:
        print('ERROR no source paths in the binary')
        return 1

    errors = []
    try:
        present = tree_from_tarball(pin)
        source = 'codeload'
    except Exception as exc:  # network, 404: try the API before giving up
        errors.append('codeload: %s' % exc)
        try:
            present = tree_from_api(pin)
            source = 'api'
        except Exception as exc2:
            errors.append('api: %s' % exc2)
            # none of these may pass as success
            print('ERROR could not read the tree at %s: %s' % (pin, '; '.join(errors)))
            return 1

    missing = [r for r in refs if r not in present]
    if missing:
        print('MISMATCH %d %d %s' % (len(refs), len(missing), ','.join(missing[:3])))
        return 1
    print('OK %d source=%s' % (len(refs), source))
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
