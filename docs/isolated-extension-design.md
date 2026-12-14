# Isolated extensions: r3 design investigation

Status: **incomplete and unavailable to users**. An experimental unexported
one-shot isolated service and debug probe can load a controlled fixture through the
`sandbox-sdk` interface and a network callback. The service is not connected to
the user-facing installer. Experimental source-manager registration and host
supervision exist, but the network broker and runtime are incomplete. Existing private extensions are stored in Mekuri's
private directory but are loaded into the app process and have the app's
permissions. They must not be described as isolated or automatically migrated
into an unverified sandbox. The release workflow deliberately blocks r3 and later
until the required implementation and end-to-end verification are complete.

## Extension-mode choice

The requested default is sandbox mode. The user may explicitly switch it off to
use the former APK extension installer and loader, after a clear warning that
legacy extension code runs with Mekuri's permissions. There must be no automatic
fallback from sandbox to legacy mode. A mode change must terminate or restart
any already-running extension code before the new mode is presented as active;
old packages, library data and source IDs must be preserved. The mode setting now defaults to sandbox and blocks the legacy loader and APK
installer in that mode. Changes require a full process restart. Until the sandbox
runtime is ready, sandbox mode cannot load extensions; the app displays that
limitation. The production sandbox installer and runtime are not implemented.

## Experimental private package storage

`PrivatePackageStore` is an unconnected storage primitive, not an installer or
updater. It requires a caller-supplied trusted key, verifies the old and new
packages, rejects non-increasing versions and signer changes, and replaces the
verified archive with a same-directory atomic rename under a file lock. It
re-verifies on read. An experimental repository coordinator can explicitly install one listed package
or update already-installed packages after validating the signed index and
pinning its signer and sequence. An experimental trust registry requires explicit
fingerprint confirmation and serializes revocation with install/update operations.
An experimental installation registry records the owning repository and explicit
per-package host grants, blocks execution while installation is pending, recovers
only exact signed-index bytes, and restricts updates to the owning repository.
A debug-build-only experimental management screen exercises repository enrollment,
manual fingerprint verification, catalog review, host consent and revocation. It
is not available in release builds and is not yet fully tested. Its catalog preview verifies
repository signatures and rollback state without downloading packages. Installation
requires the exact reviewed repository identity (including key fingerprint, URLs
and repository hosts) and signed package entry; it rechecks both immediately
before download, and refuses changed entries or re-enrolled trust until reviewed
again. The future UI must display that identity, package version and hash, and
ask separately for explicit exact-host grants; this API alone is not consent.
Each explicit repository enrollment receives a fresh random identity recorded in
its package grants. Revoking and re-enrolling even an identical key and URL does
not reactivate old grants or updates: each package must be explicitly approved
again. Earlier experimental records without an enrollment identity fail closed
and require revocation and re-enrollment rather than being silently migrated.
An experimental periodic WorkManager worker can update all trusted repositories,
but scheduling currently only occurs after a debug or internal installation;
there is no release-build installer or trust UI yet. Interactive key enrollment/revocation, migration and production
execution are not implemented. Revocation may have to wait for ongoing network
operations to finish; WorkManager scheduling and cancellation still need on-device
end-to-end tests.
Repository and package downloads are HTTPS-only with no redirects in this
prototype, so common redirecting hosting arrangements need additional work.

`RestrictedExtensionNetwork` is also experimental and unconnected to production
IPC. It permits only explicitly authorized HTTPS hosts, rejects non-public DNS
answers and redirects, uses no shared cookies or credentials, and bounds responses
and concurrency. A scoped guard checks the caller UID, caps requests, and revokes
and cancels calls; a debug-only IPC test exercises it. An experimental bounded
streaming helper and experimental UID-checked callback use bounded workers and
reliable pipes to report partial failures, but are not connected to image requests
or the reader. A one-shot media path writes to a bounded host-private cache file,
discarding partial output. An experimental reader loader transfers that file
to the existing size-limited chapter cache, but user-facing installation,
downloads and cover images are not integrated. Pipe lifecycle, cancellation and large media need further
adversarial and device testing. This is not a complete broker: production session lifecycle, persistent
grants, time-based rate limits, DNS and platform adversarial testing, media, and
authentication remain unfinished.

These checks do not provide a hardware-backed rollback counter or protection
against code already running under the host UID. Existing legacy extensions can
access app-private files, including these files. The primitive also does not
claim that a rename is durably committed across sudden power loss on every
filesystem. It must not be presented as a complete secure update system.

## Experimental isolated process

`ExtensionProcessService` permits one invocation per process and terminates that
process after unbinding. It accepts a DEX stream and data-only SDK request, with
size limits. An experimental supervisor re-verifies stored packages with an
already-trusted key, serializes sessions, restricts the network callback to the
isolated UID, enforces a deadline, revokes grants and checks binder death before
allowing a new session. If cleanup cannot be confirmed, it refuses further
sessions until app restart. It requires caller-provided trusted keys and host
grants; there is no enrollment UI and source-manager integration remains experimental. Resource
exhaustion, OS lifecycle races and actual device behavior need further testing.
The service is not a usable extension runtime.

## Experimental source protocol

The experimental SDK passes only strings and a restricted network interface. A
host-side encoder creates bounded versioned discovery, popular, latest, search,
details, chapter and page requests, and the decoder validates their response
types, with message, list and text limits. An experimental catalogue adapter
maps these responses into source/search/detail/chapter objects using namespaced
opaque references. Experimental discovery rechecks grants for every request and
persists source ownership and rejects all live source-ID collisions; historical
stub IDs are accepted only when already bound to the same source. It now has an
experimental source-manager integration but no user-facing install flow. References must never be
fetched directly as URLs. Collision handling needs further race and migration testing;
filters, cover images, downloads and a user-facing installer are not yet implemented. The
emulator fixture exercises the signed package, SDK, callback and adapter; it is
not a repository ecosystem, production runtime or compatibility layer.

## Why this is a compatibility change

The current `ExtensionLoader` creates a `ChildFirstPathClassLoader` in the host
and instantiates extension `Source` and `SourceFactory` objects directly. These
objects can access Android and host classes and commonly make network requests
through the existing source library. A separate Android `isolatedProcess` has a
different UID and no app permissions, so merely changing where the file lives or
moving that class loader to a service will not preserve that API. The old
extension repositories currently distribute APK-format packages; the requested
non-APK format and a migration/compatibility strategy need an ecosystem and
must not be silently equated with those packages.

## Requirements for a safe implementation

- A versioned extension package and SDK, with authenticated repository indexes,
  signature verification, explicit trust, bounded downloads and atomic updates.
  A package update must not change signer, identity, or request a downgrade.
- An unexported isolated service, no app permissions or shared UID, per-extension
  process/lifecycle isolation where feasible, and no private host files exposed
  by path. Validate Android 8 through current versions on devices.
- A narrow versioned IPC protocol for source discovery, search, filters, manga,
  chapters, pages and image requests. Use bounded data-only messages, timeouts,
  cancellation, binder-death recovery and resource limits; do not deserialize
  arbitrary extension classes in the host.
- An explicit network broker that cannot be used to access localhost, private
  networks, other app credentials, arbitrary files or Android services. Validate
  every redirect and resolved address, guard against DNS rebinding, constrain
  request/response size and rate, and make domain and credential access visible
  and revocable. Account for source logins, cookies, headers and media hosts.
- An extension-specific storage broker with quotas and path validation; isolate
  data and secrets across extensions. Never pass host-wide preferences or
  authentication material to extension code.
- A compatible story for CAPTCHA, WebView, downloads, source-specific settings,
  native libraries, saved source IDs and user consent. These features cannot be
  assumed to work in an isolated process. Unsupported features must fail closed.
  In particular, the existing download queue accepts only HTTP sources and its
  restore path clears persisted entries after looking up sources. Sandbox source
  discovery is asynchronous, so download support must wait for discovery and
  preserve entries for temporarily unavailable or revoked sources; simply
  widening the source type would risk losing a queued download on restart.
- Adversarial and device integration tests: verify the isolated UID cannot read
  the host database, preferences or other extensions; deny unauthorized network
  destinations and broker calls; test crashes, oversized responses, update
  rollback, process death, Android-version behavior and upgrades of real users.
- No destructive migration: preserve old packages, source IDs, library and
  downloaded content, and disclose any loss of source compatibility. Do not
  turn off the existing installer until a tested replacement is available.

## Tracker discovery

Tracker results represent metadata rather than readable copies. The proposed
shortcut lets a user inspect a result or use its title to start a normal source
search. A title match is not a guaranteed identity match, and trackers may need
separate logins, API credentials or external service availability.
