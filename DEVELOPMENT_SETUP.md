# Mekuri — local development environment

This document describes the Android development environment that is installed on
this machine, how it was assembled, and what still needs network access to be
completed.

Everything below is reproducible with the scripts in [`tools/`](tools/).

```bash
source tools/env.sh      # exports JAVA_HOME, ANDROID_HOME, PATH, LD_LIBRARY_PATH
./tools/verify_setup.sh  # checks that every component is present and working
```

---

## 1. Installed components

| Component | Version | Location |
|---|---|---|
| JDK | Temurin/AOSP **21.0.4** (javac, jlink, 69 modules) | `~/opt/jdk-21` |
| Gradle | **9.8.2** (the version `gradle/wrapper/gradle-wrapper.properties` pins) | `~/opt/gradle-9.8.2/current` |
| Android SDK cmdline-tools | 7.0 (`sdkmanager`, `avdmanager`) | `~/Android/Sdk/cmdline-tools/latest` |
| Android SDK platform-tools | 33.0.3 (`adb`, `fastboot`, …) | `~/Android/Sdk/platform-tools` |
| Android SDK platform | **android-36** (`android.jar`, `framework.aidl`, `data/res`, …) | `~/Android/Sdk/platforms/android-36` |
| Android SDK build-tools | 30.0.3 (`aapt2`, `d8`, `aidl`, `apksigner`, `zipalign`, …) | `~/Android/Sdk/build-tools/30.0.3` |
| Android Emulator | 27.0.2.0 + QEMU (linux-x86_64) | `~/Android/Sdk/emulator` |
| SDK licences | `android-sdk-license` and friends | `~/Android/Sdk/licenses` |
| Project SDK path | `sdk.dir` | `local.properties` (git-ignored) |

The Gradle wrapper distribution is registered in
`~/.gradle/wrapper/dists/gradle-9.8.2-bin/<hash>/`, so `./gradlew` runs offline.

---

## 2. Why the environment was assembled by hand

This sandbox has a strict egress allow-list. Only these hosts are reachable:

```
github.com  codeload.github.com  api.github.com
registry.npmjs.org  pypi.org  files.pythonhosted.org
```

Everything else fails at TLS handshake time — in particular
`services.gradle.org`, `dl.google.com`, `maven.google.com`, `repo1.maven.org`,
`plugins.gradle.org` and `jitpack.io`. `apt`/`deb.debian.org` is blocked too.

So no `sdkmanager`, no `gradle wrapper`, no `apt install` — the toolchain was
recovered from sources that *are* reachable:

| Piece | Recovered from |
|---|---|
| JDK 21 | AOSP prebuilt (`Yasvara/android_prebuilts_jdk_jdk21`) — the runtime image `lib/modules` is a Git-LFS object, so it was **regenerated with `jlink`** from the shipped `.jmod` files (see `tools/build_jdk.sh`) |
| JDK bootstrap | PyPI `jdk4py` (Temurin 21 JRE) — used only to run `jlink` |
| Gradle 9.8.2 | Extracted distribution committed in a public repository (`Snikersman9821/inventory-saver`), installed into the layout the wrapper expects (`tools/install_gradle_local.sh`) |
| SDK cmdline-tools / platform-tools | AOSP prebuilt (`aosp-mirror-neo/platform_prebuilts_android-emulator-build_system-images`) |
| Platform android-36 | AOSP prebuilt (`aosp-mirror-neo/platform_prebuilts_fullsdk_platforms`) |
| Build-tools 30.0.3 | AOSP prebuilt (`aosp-mirror-neo/platform_prebuilts_fullsdk-linux_build-tools`) |
| Emulator + QEMU | AOSP prebuilt (`aosp-mirror-neo/platform_prebuilts_android-emulator`) |
| Missing system libs | Small stub `.so` files compiled with the local `gcc` (`tools/build_lib_stubs.sh`) |

### The JDK runtime image

The AOSP JDK ships every `.jmod` (all 69 are normal git blobs) but keeps
`lib/modules` — the ~141 MB jimage the JVM actually loads — in Git LFS, whose
CDN is unreachable here. `tools/build_jdk.sh` rebuilds it:

1. the `.jmod` files are exploded onto the **classpath** (the unnamed module),
   because modules placed on the module path become boot-layer modules, and
   boot-layer modules must come from a runtime image;
2. `jdk.tools.jlink.internal.Main` is run from the classpath with `--add-exports`
   for the `java.base` internals it needs;
3. the generated image is installed over `lib/modules`.

The result is paired with the AOSP `libjvm.so` (same 21.0.4 build), so the
image and the JVM match. `javac` is exposed through a small launcher script.

### The emulator's missing system libraries

The container has no X11, terminfo or PulseAudio packages and `apt` is
unavailable. The emulator's own Mesa `libGL.so.1` needs `libXdamage.so.1`,
`libXfixes.so.3` and `libncurses.so.5`; QEMU needs `libpulse.so.0`. All four
are provided as tiny stubs (`tools/build_lib_stubs.sh`) — only three terminfo
symbols are actually referenced, and the PulseAudio symbols are never called
because the emulator is always started with `-no-audio`.

---

## 3. Daily use

```bash
source tools/env.sh

./gradlew spotlessCheck          # formatting gate
./gradlew assembleDebug          # debug APK
./gradlew testDebugUnitTest      # unit tests
./gradlew verifySqlDelightMigration
./gradlew installDebug           # install on a running emulator/device
```

APK output: `app/build/outputs/apk/debug/`

### Running the emulator

```bash
emulator -avd <name> -no-window -no-audio -gpu swiftshader_indirect \
         -no-snapshot -accel off -memory 2048
adb devices
adb install app/build/outputs/apk/debug/app-debug.apk
```

> **Hardware acceleration is unavailable here.** The container exposes no
> `/dev/kvm` and the CPU reports neither `vmx` nor `svm`, so the emulator must
> run with `-accel off` (software emulation). Booting an x86_64 image that way
> is extremely slow on 2 vCPUs — a full boot can take tens of minutes. On a
> host with KVM, drop `-accel off`.

---

## 4. What still needs network access

Two things cannot be obtained from the allow-listed hosts.

### 4.1 Maven / Gradle dependency resolution — required for any build

`settings.gradle.kts` resolves plugins and dependencies from
`google()`, `mavenCentral()`, `gradlePluginPortal()` and `jitpack.io`.
All four are blocked, so `./gradlew help` fails with:

```
Plugin [id: 'org.jetbrains.kotlin.jvm', version: '2.4.20'] was not found in any of the following sources:
...
- Plugin Repositories (could not resolve plugin artifact
  'org.jetbrains.kotlin.jvm:org.jetbrains.kotlin.jvm.gradle.plugin:2.4.20')
```

Everything else in the build (Gradle itself, the JDK, the SDK) is already in
place, so the build starts, configures the toolchain and fails only at the
first artifact download. From a machine that can reach the repositories:

```bash
./gradlew assembleDebug          # resolves and compiles normally
```

If you have a mirror or an internal repository, point Gradle at it with an
init script rather than editing the build files, e.g. `~/.gradle/init.gradle.kts`:

```kotlin
settingsEvaluated {
    pluginManagement {
        repositories {
            maven { url = uri("https://<your-mirror>/gradle-plugins") }
            gradlePluginPortal()
        }
    }
    dependencyResolutionManagement {
        repositories {
            maven { url = uri("https://<your-mirror>/google") }
            maven { url = uri("https://<your-mirror>/central") }
        }
    }
}
```

### 4.2 Emulator system image — required for a bootable AVD

System images are only published on `dl.google.com`. Once the image is
downloaded (or copied in by hand), create the AVD:

```bash
tools/install_emu_image.sh 36 "google_apis;x86_64"
```

or, with the SDK manager directly:

```bash
sdkmanager "system-images;android-36;google_apis;x86_64"
echo no | avdmanager create avd --force --name mekuri_api36 \
    --package "system-images;android-36;google_apis;x86_64" --device pixel_6
```

### 4.3 SDK versions vs. what the project asks for

`gradle/mihon.versions.toml` requests `compileSdk 37.2` (i.e. platform
`android-37` with minor API level 2) and build-tools are expected to match.
The reachable AOSP prebuilts only provide platform `android-36` and
build-tools `30.0.3`, so AGP will ask for a newer platform once dependency
resolution works. From a networked machine:

```bash
sdkmanager "platforms;android-37" "build-tools;37.0.0"
```

---

## 5. Rebuilding the environment

| Script | Purpose |
|---|---|
| `tools/env.sh` | Exports `JAVA_HOME`, `ANDROID_HOME`, `PATH`, `LD_LIBRARY_PATH` (sourced from `~/.bashrc` and `~/.profile`) |
| `tools/verify_setup.sh` | Verifies every component |
| `tools/sparse_clone.sh` | Sparse-clones a GitHub repository (only the requested paths) |
| `tools/build_jdk.sh` | Rebuilds the JDK runtime image from the `.jmod` files |
| `tools/install_sdk.sh` | Assembles `~/Android/Sdk` from the downloaded components |
| `tools/add_platform_package_xml.py` | Writes `package.xml` for the platform directory so the SDK metadata is complete |
| `tools/build_lib_stubs.sh` | Compiles the stub system libraries for the emulator |
| `tools/install_gradle_local.sh` | Installs a Gradle distribution recovered from a repository into the wrapper's expected layout |
| `tools/install_gradle.sh` | Downloads + SHA-256-verifies Gradle 9.8.2 from `services.gradle.org` (needs network) |
| `tools/install_emu_image.sh` | Downloads the emulator system image and creates the AVD (needs network) |

---

## 6. Reference

* Project build documentation: [`README.md`](README.md) — build commands, CI gates
* Contribution rules, module layout, coding conventions: [`AGENTS.md`](AGENTS.md),
  [`CONTRIBUTING.md`](CONTRIBUTING.md)
* Known upstream issues: [`ISSUES.md`](ISSUES.md)
