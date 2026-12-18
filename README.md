# Mekuri

Mekuri is an independent Android manga reader forked from
[Komikku](https://github.com/komikku-app/komikku), which is based on Mihon and
TachiyomiSY. Upstream's documentation is preserved in
[.github/UPSTREAM_README.md](.github/UPSTREAM_README.md), and its authorship and
history remain in Git. See [LICENSE](LICENSE) for licensing.

## Build and verify

Requires JDK 21 and an Android SDK with the platform and build tools requested by
the project. Android 8.0 (API 26) or later is required to run the app.

```sh
./gradlew spotlessCheck
./gradlew assembleDebug
./gradlew testDebugUnitTest
./gradlew verifySqlDelightMigration
```

The debug APKs are written under `app/build/outputs/apk/debug/`. The active
[Mekuri CI](.github/workflows/mekka-ci.yml) runs these checks without telemetry,
the updater, signing credentials, or Google service secrets. CI artifacts are
debug-signed and are **not production releases**.

## Fork configuration

- The Android application ID is `app.mekka` (`app.mekka.dev` for debug).
  This is a new app identity: Android does not migrate Komikku's private data
  automatically. Use Komikku's backup and Mekuri's restore feature instead.
- The updater and Firebase telemetry are disabled in normal builds. If the
  updater is explicitly enabled, it targets Mekuri's repository; it has not been
  configured or tested for Mekuri releases. Do not enable telemetry without your
  own Firebase project and configuration.
- Google Drive sync needs a Mekuri-controlled OAuth client and
  `app/src/main/assets/client_secrets.json`; it is not configured by this fork.
  Tracker OAuth redirects still use upstream schemes and client registrations,
  and need independent credentials and testing before production distribution.
- Upstream automation is preserved but disabled in
  [.github/upstream-workflows](.github/upstream-workflows/README.md). Mekuri's
  own release workflow is gated to `main` and creates reviewable draft releases.

No production releases or service credentials are included in this repository.

## Preview releases

Mekuri follows Komikku-style draft preview releases, with `r1`, `r2`, … release
tags and **New / Improve / Fix** changelog sections. Prefer conventional
commit subjects such as `feat(reader): ...`, `fix(library): ...`, and
`docs: ...`. Historical upstream commits retain their original attribution.

To prepare a release, update `CHANGELOG.md`, then run **Mekuri Preview Release**
on `main` with a new tag (for example `r1`). The tag number becomes Android's
`versionCode`. The workflow builds, checks, and signs five APKs, then creates a
**draft prerelease** for review. Release assets are named
`Mekuri-arm64-v8a-r<TAG>.apk`, `Mekuri-x86_64-r<TAG>.apk`,
`Mekuri-universal-r<TAG>.apk`, `Mekuri-armeabi-v7a-r<TAG>.apk`, and
`Mekuri-x86-r<TAG>.apk`. It refuses to overwrite a tag.

Configure these GitHub Actions repository secrets first, using a persistent
Mekuri-owned Android signing key: `MEKKA_KEYSTORE_BASE64` (base64-encoded
keystore), `MEKKA_KEYSTORE_PASSWORD`, `MEKKA_KEY_ALIAS`, and `MEKKA_KEY_PASSWORD`.
Keep a secure backup of the keystore: losing it prevents normal upgrades. Never
commit a keystore or post its credentials in a discussion. Release builds do not
enable telemetry or the updater.

CI separately signs test builds with a disposable key to exercise the packaging
pipeline. Those artifacts are explicitly marked **TEST-ONLY** and cannot be
used as a production signing identity or relied upon for upgrades.
