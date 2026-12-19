# Android releases

Add these repository secrets under **Settings → Secrets and variables → Actions**
in the GitHub repository:

| Secret | Value |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Base64 of the existing release keystore, without line breaks |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Release key alias |
| `ANDROID_KEY_PASSWORD` | Release key password |

On Linux, use `base64 -w0 /path/to/release.jks` to obtain the keystore value locally.
Use the same signing key for subsequent releases so Android can install updates.

Update `versionCode` and `versionName` in `app/build.gradle` before each release.
After the version commit is on GitHub, push a matching tag, for example `v1.0.0`.
A successful run creates a GitHub Release with the signed universal, ARM 32-bit,
and ARM 64-bit APKs and `SHA256SUMS.txt`. Pull requests and pushes to `main`
run the debug build and unit tests without using signing secrets.
