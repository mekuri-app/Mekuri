import tempfile
import unittest
from pathlib import Path

from importlib.util import module_from_spec, spec_from_file_location

SCRIPT = Path(__file__).resolve().parents[1] / ".github/scripts/inspect_startup_benchmark_run.py"
SPEC = spec_from_file_location("inspect_startup_benchmark_run", SCRIPT)
assert SPEC and SPEC.loader
DIAGNOSTICS = module_from_spec(SPEC)
SPEC.loader.exec_module(DIAGNOSTICS)


class StartupBenchmarkDiagnosticsTest(unittest.TestCase):
    def test_confirms_expected_test_was_recorded_as_passed(self):
        with tempfile.TemporaryDirectory() as temporary_directory:
            root = Path(temporary_directory)
            (root / "TEST.xml").write_text(
                '<testsuite name="tachiyomi.macrobenchmark.ColdStartupBenchmark" tests="1">'
                '<testcase classname="tachiyomi.macrobenchmark.ColdStartupBenchmark" '
                'name="startupNoCompilation" /></testsuite>',
                encoding="utf-8",
            )

            status, details = DIAGNOSTICS.inspect_reports(
                root,
                "tachiyomi.macrobenchmark.ColdStartupBenchmark",
                "startupNoCompilation",
            )

        self.assertEqual(0, status)
        self.assertIn("Confirmed instrumentation test passed", details[-1])

    def test_reports_expected_test_failure(self):
        with tempfile.TemporaryDirectory() as temporary_directory:
            root = Path(temporary_directory)
            (root / "TEST.xml").write_text(
                '<testsuite name="tachiyomi.macrobenchmark.ColdStartupBenchmark" tests="1">'
                '<testcase classname="tachiyomi.macrobenchmark.ColdStartupBenchmark" '
                'name="startupNoCompilation"><failure message="instrumentation failed" />'
                '</testcase></testsuite>',
                encoding="utf-8",
            )

            status, details = DIAGNOSTICS.inspect_reports(
                root,
                "tachiyomi.macrobenchmark.ColdStartupBenchmark",
                "startupNoCompilation",
            )

        self.assertEqual(1, status)
        self.assertIn("instrumentation failed", "\n".join(details))
        self.assertIn("Expected test reported a failure", details[-1])

    def test_reports_when_expected_test_was_not_discovered(self):
        with tempfile.TemporaryDirectory() as temporary_directory:
            root = Path(temporary_directory)
            (root / "TEST.xml").write_text(
                '<testsuite name="tachiyomi.macrobenchmark.ColdStartupBenchmark" tests="0" />',
                encoding="utf-8",
            )

            status, details = DIAGNOSTICS.inspect_reports(
                root,
                "tachiyomi.macrobenchmark.ColdStartupBenchmark",
                "startupNoCompilation",
            )

        self.assertEqual(1, status)
        self.assertTrue(any("Expected test not recorded" in item for item in details))

    def test_reports_missing_instrumentation_reports(self):
        with tempfile.TemporaryDirectory() as temporary_directory:
            status, details = DIAGNOSTICS.inspect_reports(
                Path(temporary_directory) / "absent",
                "tachiyomi.macrobenchmark.ColdStartupBenchmark",
                "startupNoCompilation",
            )

        self.assertEqual(1, status)
        self.assertIn("No instrumentation XML reports found", details[0])


if __name__ == "__main__":
    unittest.main()
