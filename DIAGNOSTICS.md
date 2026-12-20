# Mekuri diagnostics (R7)

## Status and data flow

R7 includes a local, consent-gated diagnostics foundation plus a manual report preview/export flow. It does **not** upload reports automatically and it does not currently send reports to a private dashboard. The provider-neutral `DiagnosticTransport` interface is present, but the shipped implementation is `UnconfiguredDiagnosticTransport`; no endpoint, SDK, or credentials are compiled into Mekuri. This keeps activation an owner decision and avoids transmitting diagnostics to an unreviewed vendor.

1. `PrivacyPreferences` stores a tri-state consent decision (`undecided`, `allowed`, `declined`), an overall collection toggle, and crash/error/performance category toggles. All new diagnostic collection defaults to off.
2. After the first main interface is ready and onboarding/release notes are out of the way, the consent dialog asks new installs and upgrades without a saved choice. Declining or dismissing persists a decline. The choice can be changed under **Settings → Privacy & diagnostics**.
3. `DiagnosticRecorder` accepts developer-authored events only while the overall preference and matching category are enabled. It never reads Android's global Logcat. It keeps at most 250 events in memory and rotates a pair of JSONL files in `noBackupFilesDir`, each capped at 256 KiB. The event writer is asynchronous except for the small, consent-gated uncaught-fatal record. Turning diagnostics off clears the memory buffer and deletes local diagnostic files; queued events are generation-checked so earlier queued work is dropped after revocation.
4. The shared OkHttp client can report only categorized network failures, selected HTTP status classes, and elapsed duration. It does not expose URLs, hosts, headers, or request/response bodies. User-cancelled calls are ignored. No network event is retained unless consent and the error category are enabled.
5. A manual report is generated only after the user taps **Generate a diagnostic report**. The report is previewed before it can be copied or shared/exported through Android's share sheet. When local diagnostics are off, the report has no locally retained event history; it can still contain the explicitly requested app/device snapshot and supported historical process-exit classifications.

## Report schema (version 1)

The JSON report contains:

- `schemaVersion`, UTC creation time, selected issue category and an optional user-entered description.
- App ID, version, build type/channel, build identifier, source revision and ABI.
- Device manufacturer/model/codename, supported ABIs, Android release/API/security patch, process bitness, CPU core count, RAM/heap, display dimensions/density/refresh/orientation/font scale, form-factor classification, free internal storage, battery-saver and thermal state.
- Network availability, transport category, validation and metered state only; no SSID, address, host, or destination.
- Supported historical process exits from Android 11+ (reason, time, and coarse importance only). OS descriptions and process IDs are omitted.
- A bounded list of app-owned events if the user opted into local collection.

Fields not queried to avoid startup work are represented as unavailable/not queried rather than guessed (for example GPU renderer/capabilities, previous version, and database schema version). Automatically gathered fields intentionally do not include a persistent device identifier, installation ID, account details, manga/chapter titles, reading history, library/search data, extension inventory, exact filesystem paths, or other apps' logs. If a user manually types a description or explicitly asks to export a crash report, that user-supplied text or sanitized exception type/frames are included only in the report they preview/share.

Synthetic example (placeholder values, not a captured user report):

```json
{
  "schemaVersion": 1,
  "issueCategory": "startup",
  "application": {"name": "Mekuri", "package": "app.mekka", "version_name": "0.1.7", "release_channel": "beta_preview"},
  "device": {"manufacturer": "<manufacturer>", "model": "<model>", "android_api": "<api>", "supported_abis": "<abis>"},
  "runtime": {"network_transports": "wifi", "network_metered": "false", "collection_mode": "manual_report; no automatic upload configured"},
  "processExits": [],
  "recentEvents": [
    {"severity": "INFO", "component": "database_migration", "category": "migration_wait", "message": "migration_wait_completed duration_ms=42"}
  ]
}
```

## Sanitization and privacy

`DiagnosticSanitizer` removes URLs, email addresses, credential-like key/value pairs, common personal filesystem paths, and long opaque tokens from manual free text. Runtime event messages are fixed technical labels, not raw exception strings. Fatal exception records omit messages, retain only the exception type/cause types and a bounded set of stack-frame class/method/line identifiers from app/platform namespaces, and are written only with crash-report consent. The manual report preview is the final user review before sharing. Users should not include personal content in the optional description.

The event directory is private application storage and excluded from Android backup. It is not encrypted separately; it contains only minimized, sanitized technical events. No third-party SDK is initialized by this diagnostics feature. Existing Firebase settings are separately default-off; the Mekuri package is not enabled by the inherited production-package allowlist.

## Current event coverage and limitations

Implemented event sources include application initialization, main-interface-ready, migration step/wait duration, categorized shared-client network failures, and consent-gated uncaught fatal exceptions. Migration durations complement the R7 emulator startup traces. The network listener intentionally does not identify arbitrary source/provider names. Android historical process-exit data can identify prior ANR/crash/low-memory reasons on supported Android versions when a user manually generates a report.

Not implemented or not established: continuous main-thread stall detection, in-process ANR stack capture, native crash capture, automatic background uploads/retries, backend delivery, dashboard/aggregation, server-side crash grouping, release mapping upload/deobfuscation, broad per-screen/per-reader/per-download event coverage, active GPU capability probing, and real-device privacy/overhead validation. Android historical exits are not equivalent to a complete ANR monitoring service. There is no report retention service or remote data retention because reports are not uploaded.

## Backend owner configuration

No production backend was selected or activated. Before enabling delivery, the owner must choose a private provider and approve its privacy/retention terms, hosting cost and dashboard access model; provision its HTTPS endpoint and credentials outside source control; implement/configure a transport adapter with certificate/redirect/size/rate-limit protections; add an explicit submit action and consent scope; define server retention/deletion and access controls; validate sanitized synthetic reports end-to-end; and decide whether to publish a privacy-policy update. Do not add a production endpoint or secret to source code. Until then, manual preview/copy/share is available and the submit capability reports as unconfigured. Hosting cost is therefore currently $0 for this feature.

## Development and verification

- Local sanitizer unit tests cover URL, credential, email, path and opaque-token redaction, label validation, and exception-frame filtering.
- Python configuration tests assert default-off consent, revoke-and-delete handling, the network-data boundary, and the manual/export-only integration status.
- Run `./gradlew spotlessApply`, `./gradlew spotlessCheck`, and `./gradlew :app:testDebugUnitTest` (or the full CI verification workflow) before integrating changes. This sandbox currently lacks a Java runtime, so Android Gradle tasks must be verified in CI.
- Do not use production endpoints or real credentials for tests. Use synthetic sensitive-data fixtures and verify generated preview/export output before any future upload integration.

## Release readiness

This implementation is an R7 local/manual diagnostics foundation, not a complete remote crash analytics system. CI must pass for the feature branch. Production release publication is intentionally not run from a PR branch; the release workflow runs from `main`, requires owner-provided signing credentials, and creates a draft prerelease. Owner review, merge, release signing, and publication remain required steps.
