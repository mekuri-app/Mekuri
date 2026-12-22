"""Check release note generation without requiring Android tooling."""

import importlib.util
import unittest
from pathlib import Path
from unittest.mock import patch

SCRIPT = Path(__file__).resolve().parents[1] / ".github/scripts/release-notes.py"
spec = importlib.util.spec_from_file_location("mekka_release_notes", SCRIPT)
release_notes = importlib.util.module_from_spec(spec)
spec.loader.exec_module(release_notes)


class ReleaseNotesTest(unittest.TestCase):
    def test_r1_includes_changelog_and_universal_advice(self):
        with patch.object(release_notes, "git", return_value=""):
            notes = release_notes.notes("r1")
        self.assertIn("### New", notes)
        self.assertIn("### Improve", notes)
        self.assertIn("### Fix", notes)
        self.assertIn("universal APK", notes)
        self.assertNotIn("Full Changelog", notes)

    def test_invalid_release_tags_are_rejected(self):
        for tag in ("", "r0", "r01", "r-1", "r1;echo", "r2100000001", "v1"):
            with self.subTest(tag=tag), self.assertRaises(ValueError):
                release_notes.notes(tag)

    def test_r6_release_notes_include_major_feature_areas(self):
        with patch.object(release_notes, "git", return_value="r1\nr2\nr3\nr4\nr5"):
            with patch.object(release_notes.subprocess, "run") as run:
                run.return_value.returncode = 0
                notes = release_notes.notes("r6")
        self.assertIn("AniList, MyAnimeList, Kitsu, and Shikimori", notes)
        self.assertIn("exact normalized credit matches", notes)
        self.assertIn("cancellable buffered I/O", notes)
        self.assertIn("compare/r5...r6", notes)

    def test_r7_release_notes_cover_opt_in_diagnostics_without_auto_upload_claims(self):
        with patch.object(release_notes, "git", return_value="r1\nr2\nr3\nr4\nr5\nr6"):
            with patch.object(release_notes.subprocess, "run") as run:
                run.return_value.returncode = 0
                notes = release_notes.notes("r7")
        self.assertIn("explicit, persistent diagnostics-consent", notes)
        self.assertIn("report uploads remain unconfigured", notes)
        self.assertIn("compare/r6...r7", notes)

    def test_r8_release_notes_cover_reader_bitmap_memory_work(self):
        with patch.object(release_notes, "git", return_value="r1\nr2\nr3\nr4\nr5\nr6\nr7"):
            with patch.object(release_notes.subprocess, "run") as run:
                run.return_value.returncode = 0
                notes = release_notes.notes("r8")
        self.assertIn("Release decoded double-page source and merged bitmaps", notes)
        self.assertIn("compare/r7...r8", notes)

    def test_readme_release_process_targets_r8(self):
        readme = (SCRIPT.parents[2] / "README.md").read_text(encoding="utf-8")
        self.assertIn("run the workflow with tag `r8`", readme)
        self.assertIn("`r8` builds as `0.1.8`", readme)
        self.assertNotIn("After R5 changes are merged", readme)

    def test_missing_release_section_is_rejected(self):
        with self.assertRaisesRegex(ValueError, "section"):
            release_notes.notes("r999")

    def test_release_number_must_increase(self):
        with patch.object(release_notes, "git", return_value="r1\nr2"):
            with self.assertRaisesRegex(ValueError, "newer"):
                release_notes.notes("r1")

    def test_previous_reachable_mekka_tag_creates_compare_link(self):
        with patch.object(release_notes, "git", return_value="r1\nr3\nv999"), \
             patch.object(release_notes.subprocess, "run") as run, \
             patch.object(release_notes.Path, "read_text", return_value="## [r4] - Unreleased\n### Fix\n- Tested\n"):
            run.return_value.returncode = 0
            notes = release_notes.notes("r4")
        self.assertIn("https://github.com/mekuri-app/Mekuri/compare/r3...r4", notes)


if __name__ == "__main__":
    unittest.main()
