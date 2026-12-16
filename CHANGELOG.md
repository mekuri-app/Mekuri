# Mekka Changelog

Mekka's release notes use Komikku's New / Improve / Fix format. For the imported
upstream history, see [Komikku's changelog](.github/UPSTREAM_CHANGELOG.md).

## [r3] - 2026-12-16

### Fix
- Cancel a resumed app update download when WorkManager stops its worker, so a replaced or cancelled download no longer keeps writing to the update APK.
- Overwrite a partial update APK from the start when a server ignores the `Range` header instead of appending the whole file after the earlier bytes.
- Match Kavita and Suwayomi trackers to their sources with the shared source IDs, so the IDs they accept and the ones they read preferences from can't drift apart.
- Stop keeping a Cloudflare host lock for every host the app contacts, creating one only for hosts that return a challenge.
- Drop a delegated source's IDs when its extension is uninstalled, instead of keeping them until the app restarts.

## [r2] - 2026-12-11

### Improve
- Reduce the maximum splash-screen wait so a loading screen can appear sooner.
- Skip unused startup diagnostics and avoid loading extensions solely for debug information.
- Read each private extension package once during startup instead of repeatedly scanning its APK.

### Fix
- Run deferred startup tasks after the first frame instead of leaving them queued forever.

## [r1] - 2026-12-11

### New
- Import Komikku's reader, library, sources, translations, and upstream history.
- Introduce Mekka's own app identity, launcher, and release builds for arm64 and universal devices.

### Improve
- Add Android CI, release signing verification, and independent Mekka release notes.
- Preserve Komikku's original documentation, attribution, and automation for reference.

### Fix
- Prevent the fork's normal builds from using Komikku's updater and telemetry configuration.
