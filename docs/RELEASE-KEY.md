# Nova release signing key

The keystore lives in the repo secret `KEYSTORE_BASE64` (with `KEYSTORE_PASSWORD`, `KEY_PASSWORD`, `KEY_ALIAS`). It is permanent. Never generate a new keystore; every Nova APK must be signed with this key or Android will refuse to update the installed app.

Certificate (verified by extracting it from the signed APK itself, not inferred from the keystore):

- Subject / issuer: CN=Fathy (self-signed)
- Created (notBefore): Nov 25 15:39:15 2026 GMT
- Expires (notAfter): Nov 17 15:39:15 2056 GMT
- Certificate SHA-256 fingerprint: 89:6F:48:8A:5B:E0:6B:EB:38:C2:41:9C:9C:47:97:01:6B:FF:D1:D4:10:A3:DA:E3:81:15:56:DD:EC:59:68:A7
- Signature alias in APK: META-INF/AWRADKEY.(SF|RSA)

## Nova's real applicationId

`com.fathyoman.aiagent` (factory convention: `com.fathyoman.` + slugify(content_dir), and Nova's content dir is `ai-agent`).

A build with any other package id installs as a separate empty app next to the real Nova; it does not update it. This happened with v1.0-1018 (`com.fathyoman.appfactory`). build-native.yml now fails the build if the APK package is not `com.fathyoman.aiagent` unless `allow_other_package=true` is dispatched explicitly.

## Verify any APK before shipping

```
aapt2 dump packagename signed.apk        # must print com.fathyoman.aiagent
apksigner verify --print-certs signed.apk  # SHA-256 must equal the fingerprint above
```

versionCode policy: GITHUB_RUN_NUMBER + nova.versionCodeOffset (gradle.properties, currently 1100), always increasing. Never ship a versionCode lower than what is already installed.
