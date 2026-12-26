# Releasing LinkGrab

## One-time setup
1. Generate the signing key (once): `./tools/gen-keys.sh`
2. Back up `~/.android/linkgrab-release.jks` and `keystore.properties` somewhere safe. Losing them means installed copies can never be updated.
3. Add the GitHub secrets (needs the `gh` CLI, run from the repo root):

```
gh secret set KEYSTORE_BASE64 --body "$(base64 -w0 ~/.android/linkgrab-release.jks)"
gh secret set KEYSTORE_PASSWORD --body "$(grep '^storePassword=' keystore.properties | cut -d= -f2-)"
gh secret set KEY_PASSWORD --body "$(grep '^keyPassword=' keystore.properties | cut -d= -f2-)"
gh secret set KEY_ALIAS --body "linkgrab"
```

## Every release
1. Raise `versionCode` (+1) and `versionName` in `app/build.gradle.kts`, commit and push.
2. Tag and push: `git tag v0.2.0 && git push origin v0.2.0`
3. GitHub Actions builds the signed APK and attaches `LinkGrab-v0.2.0.apk` to the release.

## Build locally
`./gradlew :app:assembleRelease` gives `app/build/outputs/apk/release/app-release.apk`, signed with your key.
`assembleReleaseTest` also uses your key when `keystore.properties` exists, and the debug key otherwise.

## Note
The first install signed with this key cannot update over a copy signed with an older (debug) key. Uninstall the old copy once. Saved videos and music stay in Movies/Music.

## Per-device APKs and the in-app updater (0.3.0 onwards)

Each release carries three APKs, built by `tools/publish-release.sh` (or by the tag workflow):

| File | ABIs | Why |
|------|------|-----|
| `LinkGrab-vX.Y.Z.apk` | arm64-v8a + armeabi-v7a | Universal. Keep it first so a plain "download" link works for everyone. |
| `LinkGrab-vX.Y.Z-arm64-v8a.apk` | arm64-v8a | About half the size. Most phones. |
| `LinkGrab-vX.Y.Z-armeabi-v7a.apk` | armeabi-v7a | Older 32-bit phones. |

The ABI list is passed to Gradle as `-Plinkgrab.abis=...` (default: both).

The app's updater (Settings → Check for app updates, plus a daily check) reads
`https://api.github.com/repos/<owner>/<repo>/releases/latest`, picks the APK matching `Build.SUPPORTED_ABIS`
(falling back to the universal one), and verifies it against the checksum it finds in the release notes
(`` `name`: `sha256` `` lines, written by the script) or GitHub's own asset digest. Android additionally refuses an
update that is not signed with the same key as the installed app.

Because of that last point, **always sign releases with the same key**. If it is ever lost, users must uninstall and
reinstall once. Keep a backup of `keystore.properties` and the `.jks` file somewhere safe and private.

### Release checklist

1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Add a `## X.Y.Z` section to `CHANGELOG.md` (the script refuses to publish without one).
3. Run `./gradlew :app:testDebugUnitTest :app:lintDebug`.
4. `tools/publish-release.sh`. Use `--skip-build` to retry only the upload after a network failure.
5. Install the release APK on a real phone over the previous version and check Settings → Check for app updates.

Note: the website download button (if any) should link to the universal APK, or detect the phone's ABI.
