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

## Model routing lives in the page, and only there

`index.html` decides which provider answers a turn, and the mode he picks (Single / Auto / Group)
decides the list; the phone's own model is the last resort when every provider has failed. There is
no second router in Kotlin: `AiRouter` and its `AiMode` setting were removed because nothing in
production read them, and two routers are two sources of truth. If a native caller ever needs to
route, it asks the page's decision rather than growing a second one.

## `libnova_llama.so` ships for arm64-v8a only

The on-device GGUF engine has a 64-bit ARM build and nothing else. On a 32-bit phone or an x86
emulator the local model cannot load, while the other native libraries in the APK are present for
every architecture, so the reason does not show by itself. His phone is arm64; dropping the other
ABIs for the rest of the libraries would shrink the APK, but that is a size change rather than a
correctness one, so it is left alone instead of traded against features.

## The committed OTA base is a floor, and it has to stay above the versionCode

`ota/ota.json`'s `base` is what the page compares with the installed versionCode: a bundle whose base
is below it is refused as "built for an older app". The bundle workflow rewrites the value from the
last successful native build, so the committed number is only a floor, but the JUnit test
`bundleBaseCoversTheVersionCodeBeingBuilt` reads the committed file. It was left at 1189 while the
versionCode passed 1249, and CI turned red on a commit that had nothing to do with it. Bump it when
the versionCode approaches it; it is data, not a rule, and nothing else reads it at build time.
