"""Tests for the R7/R8 emulator diagnostic comparison."""

import importlib.util
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / ".github/scripts/compare_startup_diagnostics.py"
SPEC = importlib.util.spec_from_file_location("compare_startup_diagnostics", SCRIPT)
comparison = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(comparison)


class StartupDiagnosticsComparisonTest(unittest.TestCase):
    def report(self, am_total, pss):
        return {
            "emulator_metadata": "sdk=34\nabi=x86_64\n",
            "summaries": {
                "cold_process_launches": {
                    "am_total_time_ms": {"n": 5, "median": am_total},
                    "total_pss_kb": {"n": 5, "median": pss},
                    "displayed_ms": {"n": 0, "median": None},
                },
                "home_resumes": {},
            },
        }

    def test_computes_only_available_median_deltas(self):
        result = comparison.compare(self.report(1000, 10000), self.report(900, 9000))
        cold = result["groups"]["cold_process_launches"]["metrics"]
        self.assertEqual(cold["am_total_time_ms"]["candidate_vs_baseline_percent"], -10.0)
        self.assertEqual(cold["total_pss_kb"]["candidate_vs_baseline_percent"], -10.0)
        self.assertIsNone(cold["displayed_ms"]["candidate_vs_baseline_percent"])
        self.assertTrue(result["same_emulator_metadata"])

    def test_report_labels_proxy_and_missing_measurements(self):
        result = comparison.compare(self.report(1000, 10000), self.report(900, 9000))
        markdown = comparison.render_markdown(result, "r7-sha", "r8-sha")
        self.assertIn("not a physical-device performance claim", markdown)
        self.assertIn("Main-interface-ready is a tracing proxy", markdown)
        self.assertIn("n/a (n=0)", markdown)
        self.assertIn("R7 baseline commit: `r7-sha`", markdown)


if __name__ == "__main__":
    unittest.main()
