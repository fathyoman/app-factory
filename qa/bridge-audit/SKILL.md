---
name: bridge-audit
description: Use when a question is about what an Android WebView exposes to JavaScript and whether those exposed methods check who is calling. It lists every addJavascriptInterface registration, every @JavascriptInterface method behind it, and whether that method's own body calls a caller check, as a list somebody can audit line by line. Source-only, standard library only, no build and no device.
updated: 2026-12-12
---

# bridge-audit

## The problem

A count of "how many bridge methods are unguarded" was done by hand and disputed: one read said 48
methods across four bridges, another said 45, and the difference could not be settled because
neither was a list. A number about security that cannot be audited line by line is the same class
of claim as any other number nobody can check.

The published tooling does not answer the question that was being argued about:

| tool | what it does | why it does not answer this |
| --- | --- | --- |
| OWASP MASTG-TEST-0334 (CC-BY-4.0) | the test spec: fails when JavaScript is enabled, a bridge is registered, and an exposed method is reachable from untrusted content | its own text says "further validation required: inspect each reported code location", which is the manual step that got disputed |
| CodeQL `java/android/webview-addjavascriptinterface` (severity 7.8, CWE-79) | flags a call to `addJavascriptInterface` | flags the registration, not which methods behind it check the caller; needs a CodeQL database and CLI |
| MobSF `android_rules.yaml`, rule `android_webview` | `RegexAnd`: `setJavaScriptEnabled(true)` and `addJavascriptInterface` | regex over decompiled source, no syntax tree, no per-method mapping |
| droidsec/jsif-enumerator (drozer module, 2014) | enumerates interface strings at runtime | needs a device and drozer; says nothing about guards |
| jpksh90/sentry | Frida hooks on WebView APIs, dynamic report | needs a device and a running app |
| BridgeScope (Springer, 2017) | research prototype for vetting JS bridges | a paper, not a tool you can run |

`bridge-audit` answers the narrow question: for every method a page can call, does that method's own
body check the caller. It prints the list, so the count is the length of a list instead of a claim.

## Implementation

`bridgeaudit.py`, one file, Python standard library only.

1. Walk the tree for `.java` and `.kt` files, skipping `build`, `.gradle`, `.git`, `node_modules`.
2. Mask every string, char literal and comment before matching anything. Without this, `"{}"` in a
   JSON string closes a block that was never opened, and a `}` in a comment ends a class early.
3. Pass one: index every `class`/`object` body in the tree by simple name, so a bridge registered in
   one file and defined in another is followed.
4. Pass two: for each `addJavascriptInterface(arg, "Name")`, resolve `arg` to a scope:
   `new Object() { ... }` and `object : ... { ... }` are anonymous scopes; `new Class(...)`, a
   declared type (`NovaTelegram tg = NovaTelegram.get(ctx)`) and a Kotlin `val x = Class()` are
   classes resolved through the index. Anything else is reported as `unresolved`, never dropped.
5. For each `@JavascriptInterface` in a scope: skip it if it is inside a comment, strip comments
   between the annotation and the signature, take the identifier before the `(`, then brace-match
   the body, or take the expression when the function has a Kotlin expression body
   (`fun ready(): Boolean = ...`). Reaching for the next `{` there reads the following method's body
   and reports an unguarded method as guarded. Multiline Kotlin expressions continue until the next member at depth zero, so a guard below the equals sign counts, but a guard in the following member does not.
6. A method is `guarded` when its own body contains one of the guard tokens (default
   `isTrustedCaller`, `isLocalPage`, `checkCaller`, `requireTrusted`, `isTrustedOrigin`,
   `assertTrusted`, `checkOrigin`, `isAllowedOrigin`; `--guard` adds more).

## Dependencies

None. Python 3 standard library. No network, no Gradle, no Android SDK, no device.

## Usage

```
python3 bridgeaudit.py --root app/src/main/java
python3 bridgeaudit.py --root . --json
python3 bridgeaudit.py --root . --fail-on-unguarded      # exit 1 when any method has no check
python3 bridgeaudit.py --root . --guard myOwnCheck
```

Exit codes: 0 nothing refused, 1 refused (`--fail-on-unguarded` and something is unguarded),
2 usage or unreadable path.

## Worked example, verbatim

The app-factory tree at 90311eb, read only:

```
$ python3 bridgeaudit.py --root app/src/main/java
NovaVoice  anonymous    com/builder/htmlapp/MainActivity.java:355         7 method(s),  0 unguarded
NovaAvatar  anonymous    com/builder/htmlapp/MainActivity.java:385         3 method(s),  0 unguarded
NovaTg  class        com/builder/htmlapp/MainActivity.java:386            5 method(s),  5 unguarded
NovaTheme  class        com/builder/htmlapp/MainActivity.java:389         5 method(s),  5 unguarded
NovaBrain  class        com/builder/htmlapp/MainActivity.java:394        11 method(s), 11 unguarded
NovaBridge  class        com/builder/htmlapp/MainActivity.java:397       24 method(s), 24 unguarded
Android  anonymous    com/builder/htmlapp/MainActivity.java:400          92 method(s),  4 unguarded

7 registration(s), 147 exposed method(s), 49 with no caller check
```

That is the hand count reproduced by a program: 24 + 11 + 5 + 5 = 45 in the four bridges, plus 4 in
the anonymous object registered as `Android`, and 102 + 45 = 147 methods in total. The per-method
list for the four bridges is `qa/D1-bridge-methods.txt` in that repository; this tool prints the same
lines without a person counting them.

## Tests

`./selftest.sh`, 21 assertions, no network and no repository needed. The fixtures reproduce the four
shapes that made the hand count disagree with a grep: a class defined in another file, an anonymous
object, an annotation separated from its signature by a KDoc block, and a brace inside a string or a
comment. Two of the assertions are the other direction: the clean fixture must pass, so a tool that
flags everything fails its own test. Four added assertions cover multiline Kotlin and verify that guard text in a comment or string does not count.

## Limits

- It reads source, so it sees what is in the tree. A bridge built by reflection, a dependency
  injection container or a generated class is `unresolved`, and the output says so.
- A check inside a helper the method calls is not followed. The method is reported unguarded, which
  is a false positive in that shape; the fix is to pass the helper name with `--guard` or to call the
  check directly. It never guesses in the other direction.
- It says nothing about whether untrusted content reaches the WebView. MASTG-TEST-0334 needs that
  half too: JavaScript enabled, and a page from a source the app does not control. `bridge-audit`
  covers only the exposed-method half.
- Kotlin: `by` delegates, extension functions and generated `@JvmName` bridges are not resolved.
- Java: a bridge whose scope is an interface implemented elsewhere resolves to the interface, not the
  implementing class.

## Sources and licence

- No code was copied. The tool was written from scratch; the sources below were read to find out
  whether it already existed, and are cited, not vendored.
- OWASP MASTG-TEST-0334, https://mas.owasp.org/MASTG/tests/android/MASVS-PLATFORM/MASTG-TEST-0334/
  (CC-BY-4.0). The evaluation criteria in this skill's introduction come from it.
- Android Developers, "WebView - Native bridges",
  https://developer.android.com/privacy-and-security/risks/insecure-webview-native-bridges
  (documentation, cited). The mitigations listed there are what a real fix looks like.
- CodeQL query help, `java/android/webview-addjavascriptinterface`,
  https://codeql.github.com/codeql-query-help/java/java-android-webview-addjavascriptinterface/
  (read for comparison; licence not checked because nothing was reused).
- MobSF `android_rules.yaml`, https://github.com/MobSF/Mobile-Security-Framework-MobSF
  (read for comparison; nothing reused).
- droidsec/jsif-enumerator, https://github.com/droidsec/jsif-enumerator (read for comparison;
  nothing reused).
- This skill: same terms as the rest of `/downloads/skills/personal`.
