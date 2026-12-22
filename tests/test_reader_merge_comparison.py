"""Tests for comparing generated high-resolution reader merge workloads."""

import importlib.util
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / ".github/scripts/compare_reader_merge.py"
SPEC = importlib.util.spec_from_file_location("compare_reader_merge", SCRIPT)
comparison = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(comparison)


class ReaderMergeComparisonTest(unittest.TestCase):
    def sample(self, merge_times, pss_delta, native_delta):
        return {
            "scenario": "repeated_high_resolution_double_page_merge_and_decode",
            "repetitions": 3,
            "page_width_px": 1600,
            "page_height_px": 2400,
            "center_margin_px": 24,
            "merge_durations_ms": merge_times,
            "encoded_page_bytes": [5_000_000, 5_100_000, 4_900_000],
            "process_pss_peak_observed_kb": 420_000,
            "process_pss_peak_observed_delta_kb": pss_delta,
            "native_heap_peak_observed_bytes": 95_000_000,
            "native_heap_peak_observed_delta_bytes": native_delta,
            "image_quality": "decoded dimensions and solid color regions verified after JPEG encoding",
        }

    def test_compares_repeated_merge_and_observed_memory_metrics(self):
        result = comparison.compare(
            self.sample([12.0, 10.0, 11.0], 80_000, 70_000_000),
            self.sample([9.0, 8.0, 10.0], 60_000, 50_000_000),
        )
        self.assertTrue(result["same_workload"])
        self.assertTrue(result["image_quality_validated"])
        self.assertEqual(result["r7"]["merge_median_ms"], 11.0)
        self.assertEqual(result["r8"]["merge_median_ms"], 9.0)
        self.assertEqual(result["merge_time_delta_percent"], -18.18)
        self.assertEqual(result["pss_peak_observed_delta_percent"], -25.0)

    def test_marks_different_fixture_dimensions_incomparable(self):
        baseline = self.sample([12.0], 80_000, 70_000_000)
        candidate = self.sample([9.0], 60_000, 50_000_000)
        candidate["page_width_px"] = 1200
        result = comparison.compare(baseline, candidate)
        self.assertFalse(result["same_workload"])

    def test_report_clearly_labels_observed_memory_as_non_peak_evidence(self):
        result = comparison.compare(
            self.sample([12.0, 10.0, 11.0], 80_000, 70_000_000),
            self.sample([9.0, 8.0, 10.0], 60_000, 50_000_000),
        )
        report = comparison.render(result, "r7", "r8")
        self.assertIn("not a guaranteed peak", report)
        self.assertIn("not the full reader UI", report)
        self.assertIn("image integrity checks passed on both versions: `true`", report)


if __name__ == "__main__":
    unittest.main()
