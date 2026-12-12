#!/usr/bin/env bash
# selftest.sh - proves bridge-audit counts what it says it counts, on fixtures that reproduce
# the four shapes that made a hand count disagree with a grep: a class defined in another file,
# an anonymous object, an annotation separated from its signature by a comment, and a brace
# inside a string or a comment.
set -uo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")"
PASS=0; FAIL=0

ok()   { PASS=$((PASS+1)); printf 'PASS %s\n' "$1"; }
bad()  { FAIL=$((FAIL+1)); printf 'FAIL %s\n' "$1"; }
has()  { case "$1" in *"$2"*) ok "$3" ;; *) bad "$3"; printf '   wanted %s in: %s\n' "$2" "$1" ;; esac; }
hasnt(){ case "$1" in *"$2"*) bad "$3"; printf '   did not want %s in: %s\n' "$2" "$1" ;; *) ok "$3" ;; esac; }

OUT=$(python3 bridgeaudit.py --root fixtures 2>&1)

has "$OUT" "DemoClass" "the class bridge is found from the registration in another file"
has "$OUT" "2 method(s),  1 unguarded" "one of the class bridge's two methods has no check"
has "$OUT" "grantAll                     NO GUARD" "the unguarded method is named"
has "$OUT" "status                       guard:isTrustedCaller" "the guarded method is named with its check"
has "$OUT" "DemoAnon" "an anonymous object bridge is found"
has "$OUT" "DemoUnknown" "a bridge it cannot resolve is reported, not dropped"
has "$OUT" "DemoBrain" "a Kotlin bridge built from a local val is resolved"
has "$OUT" "ready                        NO GUARD" "the method under a KDoc is named, and its expression body is not read as the next method"
has "$OUT" "annotation separated from its signature by a comment" "the KDoc trap is named"
has "$OUT" "DemoStrings" "a comment that mentions the call is not counted as a registration"
has "$OUT" "payload                      guard:isTrustedCaller" "a brace inside a string does not end the method body"
hasnt "$OUT" "(unknown)" "no phantom registration from the comment"
has "$OUT" "5 registration(s), 7 exposed method(s), 2 with no caller check" "the fixture totals are exact"

python3 bridgeaudit.py --root fixtures --fail-on-unguarded >/dev/null 2>&1
[ $? -eq 1 ] && ok "--fail-on-unguarded refuses when a method has no check" || bad "--fail-on-unguarded must exit 1 here"

python3 bridgeaudit.py --root fixtures/clean2 --fail-on-unguarded >/dev/null 2>&1
[ $? -eq 0 ] && ok "--fail-on-unguarded passes a tree where every method checks" || bad "--fail-on-unguarded must exit 0 on the clean tree"

JSON=$(python3 bridgeaudit.py --root fixtures --json 2>&1)
has "$JSON" '"unguarded": 2' "--json reports the same unguarded count"
has "$JSON" "\"methods\": 7" "--json reports the same method count"

MULTILINE=$(python3 bridgeaudit.py --root fixtures-multiline 2>&1)
has "$MULTILINE" 'grantAll                     guard:checkCaller' 'guard on the line after the Kotlin equals sign'
has "$MULTILINE" 'labsRun                      guard:isTrustedSession' 'second multiline Kotlin expression is guarded'
has "$MULTILINE" 'unguarded                    NO GUARD' 'strings, comments and a following helper do not count as a guard'
has "$MULTILINE" '1 registration(s), 3 exposed method(s), 1 with no caller check' 'multiline fixture totals are exact'

printf '\n%d passed, %d failed\n' "$PASS" "$FAIL"
[ "$FAIL" -eq 0 ] || exit 1
