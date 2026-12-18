# Mekuri Changelog

Mekuri's release notes use Komikku's New / Improve / Fix format. For the imported
upstream history, see [Komikku's changelog](.github/UPSTREAM_CHANGELOG.md).

## [Unreleased]

### New
- Add declarative custom HTML sources with a manager for editing definitions and importing or exporting JSON backups.
- Add selectable Ink and Paper launcher themes alongside Mekuri's default icon.
- Animate the launch screen into the user's chosen startup surface: match the app theme, select dark or light, or choose a custom background color.

### Improve
- Route tracker catalog search results to configured manga sources so users can open matching titles directly.
- Let users enable multiple tracking catalog providers and choose which provider's results appear first.
- Restore the selected launcher icon from preferences after backup restoration or package updates.
- Isolate custom-source requests from app cookies, redirects, system proxies, and non-public DNS addresses, with bounded definitions and low request rates.
- Add persistent per-source enable controls and catalog-to-page-list diagnostics for custom source configurations.
- Auto-detect recurring catalog cards, titles, links, covers, and clear next-page signals from same-origin sample pages; analyze optional manga detail, chapter-list, and reader-page samples for conservative metadata/image selector suggestions. Keep uncertain fields editable and provide a sanitized tap-to-pick preview with no site scripts or remote resources.
- Simplify custom source setup with a basic/advanced editor mode that keeps optional detail, chapter, page-image, and host settings out of the way until needed; add Automatic, Manual, and Hybrid workflows with clear guidance on what can be detected versus configured manually.
- Detect conservative detail metadata, repeated chapter-row, and reader-image selectors from explicit same-origin sample pages; close image-cache streams, report download storage/finalization failures, deduplicate queued chapters atomically, preserve unresolved queued downloads across restart recovery, restore persisted queues without blocking the main thread, start prioritized downloads without blocking the caller on database I/O, and surface missing offline page files as reader errors instead of null-pointer crashes.
- Replace 50 ms download page-list polling with cancellable state-flow waiting in both download progress observers, avoiding needless wakeups while queued downloads are still preparing pages.
- Bound concurrent metadata and chapter fetches triggered by bulk library additions.
- Keep prioritized download starts, persisted queue recovery, and reader-mode persistence off the UI thread; always release the download-cache initialization state and allow retry after refresh failures, and refresh the index when source discovery finishes, and skip directories with missing names instead of crashing; recycle saved long-press motion events; lazily load archive pages into memory with a reader-scoped cancellable task, avoid duplicate image-byte copies, and preserve archive entry order when caching to disk; and safely ignore image-pan requests when no animation can be created.
- Enable Komga, Kavita, and Suwayomi tracker searches through their installed reading-source catalogs, isolating per-source failures.
- Build and ABI-verify all five release APKs in CI, with install/cold-launch smoke checks on x86_64 and 32-bit x86 emulators.

### Fix
- Add a short delay to the download worker's active polling loop to avoid busy spinning.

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
