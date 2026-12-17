"""Regression checks for Mekuri's fork identity and safe build defaults."""

import unittest
import xml.etree.ElementTree as ET
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


class ForkConfigurationTest(unittest.TestCase):
    def text(self, path):
        return (ROOT / path).read_text(encoding="utf-8")

    def test_application_and_benchmark_package(self):
        self.assertIn('applicationId = "app.mekka"', self.text("app/build.gradle.kts"))
        for name in ("StartupBenchmark.kt", "BaselineProfileGenerator.kt"):
            source = self.text(f"macrobenchmark/src/main/java/tachiyomi/macrobenchmark/{name}")
            self.assertIn('packageName = "app.mekka.benchmark"', source)

    def test_app_label(self):
        root = ET.parse(ROOT / "app/src/main/res/values/strings.xml").getroot()
        self.assertEqual(root.find("string[@name='app_name']").text, "Mekuri")

    def test_launcher_variants_use_mekuri_mark(self):
        ns = {"android": "http://schemas.android.com/apk/res/android"}
        foregrounds = []
        for variant in ("main", "debug", "beta"):
            path = ROOT / f"app/src/{variant}/res/drawable/ic_launcher_foreground.xml"
            root = ET.parse(path).getroot()
            foregrounds.append(root.find("path").get(f"{{{ns['android']}}}pathData"))
        self.assertEqual(len(set(foregrounds)), 1)
        self.assertTrue(foregrounds[0].startswith("M58.71,79.32"))

    def test_launcher_aliases_keep_the_mekuri_mark_as_default(self):
        manifest = ET.parse(ROOT / "app/src/main/AndroidManifest.xml").getroot()
        android = "{http://schemas.android.com/apk/res/android}"
        aliases = {alias.get(f"{android}name"): alias for alias in manifest.iter("activity-alias")}
        default = aliases[".ui.main.MainActivityDefaultIcon"]
        manga_art = aliases[".ui.main.MainActivityMangaIcon"]

        self.assertEqual(default.get(f"{android}enabled"), "true")
        self.assertEqual(default.get(f"{android}icon"), "@mipmap/ic_launcher")
        self.assertEqual(manga_art.get(f"{android}enabled"), "false")
        self.assertEqual(manga_art.get(f"{android}icon"), "@mipmap/komikku")

    def test_vector_variants_share_the_new_mark_and_keep_colors(self):
        ns = "{http://schemas.android.com/apk/res/android}"
        files = [
            *(f"app/src/{variant}/res/drawable/ic_launcher_foreground.xml" for variant in ("main", "debug", "beta")),
            "app/src/main/res/drawable/ic_launcher_monochrome.xml",
            "app/src/main/res/drawable/ic_komikku.xml",
            "app/src/main/res/drawable/ic_komikku_dark.xml",
        ]
        paths = []
        colors = []
        for filename in files:
            path = ET.parse(ROOT / filename).getroot().find("path")
            paths.append(path.get(f"{ns}pathData"))
            colors.append(path.get(f"{ns}fillColor"))
        self.assertEqual(len(set(paths)), 1)
        self.assertTrue(paths[0].startswith("M58.71,79.32"))
        self.assertEqual(colors, ["#FFFFFFFF"] * 5 + ["#FF263A75"])

    def test_tracker_catalog_results_can_be_matched_to_installed_sources(self):
        screen = self.text("app/src/main/java/eu/kanade/tachiyomi/ui/browse/trackersearch/TrackerCatalogSearchScreen.kt")
        self.assertIn("navigator.push(GlobalSearchScreen(match.title))", screen)
        self.assertIn("context.openInBrowser(match.tracking_url)", screen)

    def test_about_screen_and_in_app_icons_use_mekuri(self):
        source = self.text("app/src/main/java/eu/kanade/presentation/more/settings/screen/about/AboutScreen.kt")
        self.assertIn("https://github.com/mekuri-app/Mekuri", source)
        self.assertNotIn("https://komikku-app.github.io/privacy/", source)
        ns = "{http://schemas.android.com/apk/res/android}"
        for name in ("ic_komikku.xml", "ic_komikku_dark.xml"):
            root = ET.parse(ROOT / f"app/src/main/res/drawable/{name}").getroot()
            self.assertTrue(root.find("path").get(f"{ns}pathData").startswith("M58.71,79.32"))

    def test_updater_targets_mekka_not_upstream(self):
        source = self.text("app/src/main/java/eu/kanade/tachiyomi/data/updater/AppUpdateChecker.kt")
        self.assertNotIn('"komikku-app/komikku', source)
        self.assertIn('"mekuri-app/Mekuri"', source)
        config = self.text("gradle/build-logic/src/main/kotlin/mihon/gradle/BuildConfig.kt")
        self.assertIn('enableUpdater: Boolean = project.hasProperty("enable-updater")', config)
        self.assertIn('includeTelemetry: Boolean = project.hasProperty("include-telemetry")', config)

    def test_only_mekka_workflow_is_active_and_has_safe_defaults(self):
        active = ROOT / ".github/workflows"
        self.assertEqual(
            sorted(p.name for p in active.glob("*.yml")),
            ["mekka-ci.yml", "mekka-release.yml"],
        )
        workflow = self.text(".github/workflows/mekka-ci.yml")
        self.assertNotIn("-Pinclude-telemetry", workflow)
        self.assertNotIn("-Penable-updater", workflow)
        self.assertNotIn("secrets.", workflow)
        self.assertNotIn("sign-android-release", workflow)
        self.assertIn("./gradlew assembleDebug", workflow)
        self.assertIn("emulator-startup-smoke.sh", workflow)
        self.assertIn("arm64-release-install-smoke", workflow)
        self.assertIn("runs-on: ubuntu-24.04", workflow)
        self.assertIn("api-level: 29", workflow)
        self.assertIn("arch: arm64-v8a", workflow)
        self.assertIn("disable-linux-hw-accel: true", workflow)
        self.assertIn("emulator-boot-timeout: 3600", workflow)
        self.assertIn("emulator-arm64-install-smoke.sh", workflow)
        release = self.text(".github/workflows/mekka-release.yml")
        self.assertIn('Mekka-universal-$previous.apk', release)
        self.assertIn('Mekuri-universal-$previous.apk', release)


if __name__ == "__main__":
    unittest.main()
