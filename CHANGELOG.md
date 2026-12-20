# Mekuri Changelog

Mekuri's release notes use Komikku's New / Improve / Fix format. For the imported
upstream history, see [Komikku's changelog](.github/UPSTREAM_CHANGELOG.md).

## [Unreleased]

## [r8] - 2026-12-16

### Improve
- Release decoded double-page source and merged bitmaps as soon as the reader has serialized the combined image, reducing retained native pixel memory during page merges and saves.

### Fix
- Recycle intermediate image bitmaps on both successful and failed double-page merges to avoid holding large native allocations until garbage collection.

## [r7] - 2026-12-16

### New
- Add an explicit, persistent diagnostics-consent experience and settings controls for local crash, error, and performance events.
- Add a bounded, consent-gated app-owned diagnostic history, sanitized fatal-exception context, categorized network failure timing, device/runtime snapshots, and manual JSON report preview/copy/share.

### Improve
- Keep diagnostics local and opt-in: revoking consent clears retained diagnostic files, reports omit URLs/credentials and user content, and report uploads remain unconfigured until an owner-approved private service is selected.
- Replace crash-log export of unrestricted system Logcat and extension inventories with a minimized Mekuri diagnostic report; omit the persistent installation identifier from copied device information.
- Extend R7 startup diagnostics with migration-wait and per-step duration reporting.

## [r6] - 2026-12-16

### New
- Add manga catalog discovery across AniList, MyAnimeList, Kitsu, and Shikimori, with provider controls, category feeds, and cross-provider result grouping.
- Add tracker-catalog search that can route a selected title directly into installed manga sources.

### Improve
- Match catalog titles to sources using alternate titles and bounded author/artist fallbacks, retaining only exact normalized credit matches.
- Download and update extension APKs with bounded concurrency, cancellable buffered I/O, unique temporary files, and reliable install-state cleanup.
- Show provider login requirements and per-provider search failures with retry paths instead of hiding unsuccessful catalog searches.
- Extend release installation smoke checks to ARM64, x86_64, and 32-bit x86 APKs on compatible emulators; validate all supported ABIs during packaging and derive the displayed patch version from the Mekuri release number.

### Fix
- Accept sparse tracker-catalog responses, including missing Shikimori aired dates and unscored MyAnimeList titles, without dropping otherwise valid results.

## [r5] - 2026-12-16

### New
- Add a declarative custom HTML source manager with automatic, manual, and hybrid setup, visual selector picking, source diagnostics, and import/export.
- Add selectable Mekuri launcher icons and a configurable startup appearance with a staged logo reveal and background transition.

### Improve
- Route tracker catalog searches to configured manga sources and allow users to choose which installed tracker catalogs appear first.
- Keep custom-source requests isolated from app cookies and redirects, bound their network use, and never execute website-provided source code.
- Improve offline downloads with duplicate prevention, retries, safe file finalization, restart recovery, storage-error handling, and queue progress.
- Restore download queues and refresh cache indexes off the UI thread; replace download page-list polling with cancellable state-flow waiting.
- Make archive reading more responsive with reader-scoped lazy page loading, less image-byte copying, and stable order when caching archive entries to disk.
- Harden reader gestures, image-pan handling, offline page errors, and persistence of reader mode; bound background work for bulk library and tracker operations.
- Build and ABI-verify all five release APK variants in CI, with Android startup and installation smoke checks.

### Fix
- Retry download-cache indexing after startup or a failed refresh, and safely skip invalid cache directories.
- Avoid download-worker busy spinning and close cached image streams reliably.

## [r4] - 2026-12-16

### New
- Add a sandboxed extension-install option that installs extensions privately without requesting Android package-install permission.
- Allow users to reorder installed extensions and apply that preference to extension search results.
- Add cross-service tracker search from global search for logged-in, supported tracking services.

### Improve
- Rebrand the app label, project metadata, documentation, workflows, and preview APK filenames to Mekuri.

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
- Introduce Mekuri's own app identity, launcher, and release builds for arm64 and universal devices.

### Improve
- Add Android CI, release signing verification, and independent Mekuri release notes.
- Preserve Komikku's original documentation, attribution, and automation for reference.

### Fix
- Prevent the fork's normal builds from using Komikku's updater and telemetry configuration.
