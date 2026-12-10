# libspake2.so — the native half of the ADB pairing library

Committed binary, because the library is vendored as a plain jar and a jar carries classes, not
native payloads. Without this file `Spake2Context`'s static initialiser calls
`System.loadLibrary("spake2")`, the load fails, and every wireless-debugging pairing attempt dies
with `dlopen failed: library "libspake2.so" not found` followed by `NoClassDefFoundError`.

- source: JitPack `com.github.MuntashirAkon.spake2-java:spake2-android:2.2.1`
- AAR: `spake2-android-2.2.1.aar`, 87,680 bytes,
  sha256 `8798fb6c04b5d53a6307ed9481e9afe563227abd4e8b9e917c8514fa850071bb`
- the classes in that AAR's `classes.jar` are the same two classes in `app/libs/spake2-android-2.2.1.jar`
  (`Spake2Context` 2664 bytes, `Spake2Role` 1208 bytes), so the jar was taken from this exact artifact
  and only the `jni/` folder was left behind
- the library registers its natives in `JNI_OnLoad`; it exports no `Java_*` symbols, which is why a
  string scan of the APK cannot tell whether it is needed

| file | bytes | sha256 | ELF |
| --- | --- | --- | --- |
| `arm64-v8a/libspake2.so` | 28,192 | `2c243f1aef14dedb6b289bf913858d9b7244fb783e5886c3b8ef286a20677d78` | aarch64, stripped, 2 LOAD segments, `p_align 0x4000` |
| `x86_64/libspake2.so` | 35,128 | `1e9717439ebf69eec3d7a527feefb819c56b70b321cff5654621c2c82e4a8247` | x86-64, stripped, 2 LOAD segments, `p_align 0x4000` |

Both are 16 KB-page aligned, so they load on Android 15 devices with 16 KB pages.

## ABIs

Only the two the build actually produces: `arm64-v8a` and `x86_64`, the same pair
`build-debug.yml` requires `libnova_llama.so` for. The AAR also carries `armeabi-v7a` and `x86`;
they are deliberately not committed, because adding a 32-bit library would advertise 32-bit support
the rest of the APK does not have.

## Not rebuilt from source

These are byte-for-byte the files from the published AAR, not a local build. The matching source is
`MuntashirAkon/spake2-java` at tag `2.2.1` (LGPL-3.0 / Apache-2.0 dual; Nova takes the Apache-2.0
arm, see `docs/nova-bridge.md`).
