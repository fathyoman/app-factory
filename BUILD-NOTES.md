# Build notes

Decisions about the build that are not obvious from the files, and the state they left things in.

## Kotlin 1.9.22 with `-Xskip-metadata-version-check` (deferred by decision, 19 Dec 2026)

`app/build.gradle` sets `freeCompilerArgs += ['-Xskip-metadata-version-check']`. It is there
because `com.google.ai.edge.litertlm:litertlm-android:0.18.1` is compiled with Kotlin 2.0
metadata, which this project (Kotlin 1.9.22) cannot read without the flag.

Raising Kotlin to 2.0.21 does not fix it: a transitive dependency pulls
`org.jetbrains.kotlin:kotlin-reflect:2.4.0`, and the compiler then stops with

    Module was compiled with an incompatible version of Kotlin.
    The binary version of its metadata is 2.4.0, expected version is 2.0.0.

So the upgrade moves the mismatch instead of removing it. The real fix is one of:

1. a constraint pinning `kotlin-reflect` to the compiler's own version
   (`resolutionStrategy` / `constraints` on `org.jetbrains.kotlin:kotlin-reflect:2.0.21`), or
2. Kotlin 2.4 together with a newer Android Gradle Plugin.

Neither is done, by decision: the flag works, the build is green, and the theoretical risk
(a `NoSuchMethodError` at runtime from reading newer metadata) has not appeared in any build
shipped so far. Do not pin `litertlm` down to 0.18.0 to dodge this: the on-device Qwen3 model
needs 0.18.1.

## The web layout is produced by one script

`scripts/prepare-www.sh` writes `app/src/main/assets/www` for both the build and the tests:
the content copy, the `index.html` → `app.html` rename, the shell from `ota/nova-shell.html`
with `__NOVA_VC__` substituted, the manifest and gradle placeholders, the icon. If you change
the layout, change it there; a second copy of those steps in a workflow is how CI and the
release build drifted apart before.

## Native TTS is registered by name

`native-tts/` is copied into the tree by the build, not committed. `MainActivity` registers the
bridge with `Class.forName("com.builder.htmlapp.NativeTts")`, so the source compiles with or
without that class and no workflow patches this file.
