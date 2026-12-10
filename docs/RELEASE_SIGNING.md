# PD PLAYER release signing

The CI workflow can produce a signed release APK when a private Android release keystore is configured. The keystore and passwords must never be committed to this repository or sent in chat.

## Create a release keystore

On a trusted computer with JDK installed, run:

```bash
keytool -genkeypair -v -keystore pdplayer-release.jks -keyalg RSA -keysize 4096 -validity 10000 -alias pdplayer
```

Keep the keystore file and its passwords in a secure backup. Losing the keystore can prevent future updates from being signed with the same app identity.

## Add GitHub Actions secrets

In the repository, open **Settings → Secrets and variables → Actions → New repository secret** and add:

- `PDPLAYER_RELEASE_KEYSTORE_BASE64`: Base64-encoded contents of `pdplayer-release.jks`.
- `PDPLAYER_RELEASE_STORE_PASSWORD`: keystore password.
- `PDPLAYER_RELEASE_KEY_ALIAS`: `pdplayer` (or the alias chosen above).
- `PDPLAYER_RELEASE_KEY_PASSWORD`: password for that key alias.

For Windows PowerShell, generate the Base64 value with:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes(".\\pdplayer-release.jks"))
```

For macOS/Linux:

```bash
base64 -w 0 pdplayer-release.jks
```

Paste the resulting Base64 text into the GitHub secret value. Do not paste the keystore or passwords into source files, issues, pull requests, or chat.

## CI behavior

- If all four secrets exist, CI decodes the keystore in the temporary runner directory and signs the release variant.
- If the secrets are absent, CI still builds an **unsigned** release APK for build verification.
- The workflow uploads the release APK as the `PD-PLAYER-release-APK` artifact after a successful release build.

The debug APK uses Android's debug signing key and is not a production release.
