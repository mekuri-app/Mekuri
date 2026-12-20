<div align="center">

<p>
  <img src="readme-assets/mekuri-logo.png" alt="Mekuri logo" width="150">
</p>

# Mekuri

### A free and open-source manga reader for Android.

Discover, organize, and read manga with a customizable experience.

<p>
  <a href="https://github.com/mekuri-app/Mekuri">
    <img src="https://img.shields.io/badge/GitHub-mekuri--app%2FMekuri-181717?style=for-the-badge&logo=github" alt="GitHub repository">
  </a>
  <a href="LICENSE">
    <img src="https://img.shields.io/github/license/mekuri-app/Mekuri?style=for-the-badge" alt="License">
  </a>
  <img src="https://img.shields.io/badge/Platform-Android-3DDC84?style=for-the-badge&logo=android&logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/Status-In%20Development-orange?style=for-the-badge" alt="In development">
</p>

<p>
  <a href="#screenshots">Screenshots</a> ·
  <a href="#features">Features</a> ·
  <a href="#building-from-source">Build</a> ·
  <a href="#credits">Credits</a>
</p>

</div>

---

## About

**Mekuri** is an independent, free and open-source manga reader for Android. It is forked from [Komikku](https://github.com/komikku-app/komikku), which is based on [Mihon](https://github.com/mihonapp/mihon) and [TachiyomiSY](https://github.com/jobobby04/TachiyomiSY).

Mekuri builds on that upstream foundation as its own project. Its goal is to provide a comfortable manga-reading experience while continuing to develop its own identity, interface, and improvements.

> **Project status:** Mekuri is under active development. There are currently no production releases published from this repository. The repository's CI/debug artifacts are development builds, not production releases.

## Screenshots

<p align="center">
  <img src="readme-assets/mekuri-showcase.webp" alt="Mekuri app interface showcase" width="100%">
</p>

*Interface preview: manga details, recommendations, duplicate-entry handling, and palette personalization.*

## Features

The current interface preview highlights:

- **Manga details** — view series information, descriptions, genres, and reading progress.
- **Recommendations** — browse suggested titles from manga detail pages.
- **Library organization** — manage titles in your personal library.
- **Duplicate-entry handling** — review potential duplicate titles before continuing an action.
- **Palette personalization** — customize the app's colors with a color picker and preset palettes.
- **Android-focused experience** — designed as a native Android application.

Additional capabilities implemented in the current development branch include:

- **Appearance and launcher icons** — select Mekuri launcher marks, choose a dark/light/custom splash surface, and keep preferences across restarts.
- **Custom manga sources** — build declarative HTML sources with automatic suggestions, manual selector editing, a sanitized visual picker, diagnostics, and import/export. The app does not execute source-site JavaScript.
- **Offline downloads** — manage a bounded queue with recovery, retry handling, progress, and safer file finalization.
- **Native reader** — use the existing page/webtoon readers, reading-direction settings, page loading, and offline chapters.
- **Tracker discovery** — browse AniList, MyAnimeList, Kitsu, and Shikimori catalogs, configure provider order, and route matching results to installed manga sources using title aliases and verified author/artist credits.
- **Optional diagnostics** — explicitly opt in to a bounded, on-device history of sanitized Mekuri technical events; review, copy, or share a manual device/app report. Diagnostics are off by default and no report is automatically uploaded. Private service submission is not configured.

Features and availability may change as development continues. Refer to the source code and project changelog for the latest implementation status.

## Compatibility

- **Platform:** Android
- **Minimum Android version:** Android 8.0 (API 26)
- **Build JDK:** JDK 21
- **Build system:** Gradle

## Building from source

### Requirements

Before building, install:

- JDK 21
- Android SDK
- The Android SDK platform and build tools required by the project

### Clone the repository

```bash
git clone https://github.com/mekuri-app/Mekuri.git
cd Mekuri
```

### Run checks and build a debug APK

```bash
./gradlew spotlessCheck
./gradlew assembleDebug
./gradlew testDebugUnitTest
./gradlew verifySqlDelightMigration
```

On Windows, use the Gradle wrapper batch file:

```powershell
.\gradlew.bat spotlessCheck
.\gradlew.bat assembleDebug
.\gradlew.bat testDebugUnitTest
.\gradlew.bat verifySqlDelightMigration
```

Debug APKs are generated under:

```text
app/build/outputs/apk/debug/
```

**Important:** CI/debug APKs are debug-signed development artifacts. They are not production releases and should not be presented as official stable builds.

## Technical foundation

Mekuri's current Android project uses:

- **Kotlin** for application development.
- **Gradle Kotlin DSL** for build configuration.
- **Android SDK** for the Android application.
- **Jetpack Compose** and **Material 3** for Compose-based UI components.
- **AndroidX** libraries and supporting modules.
- **SQLDelight** migration verification in the project checks.

Mekuri is derived from the Komikku codebase. Upstream documentation and project history are retained in the repository; please preserve upstream attribution when modifying or redistributing the code.

## Project configuration notes

A few details are important for developers and people building the project:

- The application ID is `app.mekka`; debug builds use `app.mekka.dev`.
- Mekuri has a distinct Android application identity. Existing Komikku private data is not migrated automatically. Use Komikku's backup and Mekuri's restore feature when moving data.
- The updater and Firebase telemetry are disabled in normal builds.
- Google Drive synchronization is not configured by this fork and requires Mekuri-controlled OAuth configuration.
- Tracker OAuth integrations may require independent credentials and testing before production distribution.
- The repository does not currently include production service credentials or a published production release.

Do not add private credentials, signing keys, OAuth secrets, or other sensitive configuration to Git.

## Preview release process

The **Mekuri Preview Release** workflow can be run only from `main`. After the R8 pull request is reviewed and merged, confirm that `CHANGELOG.md` contains a non-empty `r8` section, configure the owner-held signing secrets, and run the workflow with tag `r8`. The tag number is used as Android's version code and patch number in the displayed version name (for example, `r8` builds as `0.1.8`); the workflow validates the release notes, builds all five supported APK variants, checks the signing identity against the previous Mekuri release, and creates a **draft prerelease** for review. It will not overwrite an existing tag.

The workflow requires these GitHub Actions repository secrets, backed by Mekuri's persistent signing key: `MEKKA_KEYSTORE_BASE64`, `MEKKA_KEYSTORE_PASSWORD`, `MEKKA_KEY_ALIAS`, and `MEKKA_KEY_PASSWORD`. Keep a secure, tested backup of that keystore. CI's disposable test key is only for packaging verification and cannot sign production upgrades. Never commit the keystore or expose its credentials.

## Contributing

Contributions, bug reports, and thoughtful suggestions are welcome.

Before making substantial changes:

1. Check the existing issues and project documentation.
2. Keep changes focused and explain their purpose.
3. Run the relevant formatting, build, and test checks.
4. Preserve upstream notices and attribution.
5. Never commit credentials, signing keys, or private configuration.

For contribution conventions and project-specific guidance, see [`CONTRIBUTING.md`](CONTRIBUTING.md).

## Changelog

See [`CHANGELOG.md`](CHANGELOG.md) for project changes and release notes.

## Credits

Mekuri is built on the work of the projects and contributors that came before it:

- [Komikku](https://github.com/komikku-app/komikku)
- [Mihon](https://github.com/mihonapp/mihon)
- [TachiyomiSY](https://github.com/jobobby04/TachiyomiSY)

Please consult the repository's [`LICENSE`](LICENSE), upstream documentation, and Git history for licensing details and full attribution.

## License

Mekuri is distributed under the **Apache License 2.0**. See [`LICENSE`](LICENSE) for the full license text.

---

<div align="center">

**Mekuri** · An independent manga-reading project.

<sub>Built with care by the Mekuri project and its contributors.</sub>

</div>
