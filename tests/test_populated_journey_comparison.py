"""Tests for reporting Android frame and memory diagnostics from populated journeys."""

import importlib.util
import unittest
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / ".github/scripts/compare_populated_journey.py"
SPEC = importlib.util.spec_from_file_location("compare_populated_journey", SCRIPT)
comparison = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(comparison)


class PopulatedJourneyComparisonTest(unittest.TestCase):
    def sample(self, p95, pss, refresh_rate=60.0):
        return {
            "scenario": "populated_library_scroll",
            "fixture_manga_count": 160,
            "fixture_chapter_count": 2240,
            "journey_repetitions": 3,
            "refresh_rate_hz": refresh_rate,
            "frame_count": 100,
            "frame_p50_ms": 8.0,
            "frame_p90_ms": p95 - 1.0,
            "frame_p95_ms": p95,
            "frame_p99_ms": None,
            "phase_timings_ms": {
                "library_scroll_ms": 1000,
                "details_ms": 500,
                "navigation_ms": 1500,
                "background_resume_ms": 800,
                "activity_recreation_ms": 700,
            },
            "frames_over_refresh_budget_percent": 10.0,
            "process_pss_kb": pss,
            "native_heap_allocated_bytes": 1000,
            "elapsed_ms": 8000,
            "android_deadline_janky_percent": 12.0,
            "frame_android_deadline_p50_ms": 18.0,
            "frame_android_deadline_p95_ms": 24.0,
            "frames_over_nominal_budget_within_android_deadline_percent": 70.0,
            "frame_unknown_delay_p95_ms": 0.5,
            "frame_input_handling_p95_ms": 0.2,
            "frame_animation_p95_ms": 0.3,
            "frame_layout_measure_p95_ms": 1.2,
            "frame_draw_p95_ms": 2.3,
            "frame_sync_p95_ms": 0.8,
            "frame_command_issue_p95_ms": 0.6,
            "frame_swap_buffers_p95_ms": 1.0,
            "phase_frame_metrics": {
                phase: {
                    "frame_count": 20,
                    "frame_p50_ms": 8.0,
                    "frame_p90_ms": p95 - 1.0,
                    "frame_p95_ms": p95,
                    "frame_p99_ms": p95 + 1.0,
                    "android_deadline_janky_percent": jank,
                    "frame_android_deadline_p50_ms": 18.0,
                    "frame_android_deadline_p95_ms": 24.0,
                    "frames_over_nominal_budget_within_android_deadline_percent": 70.0,
                    "frame_unknown_delay_p95_ms": 0.5,
                    "frame_input_handling_p95_ms": 0.2,
                    "frame_animation_p95_ms": 0.3,
                    "frame_layout_measure_p95_ms": 1.2,
                    "frame_draw_p95_ms": 2.3,
                    "frame_sync_p95_ms": 0.8,
                    "frame_command_issue_p95_ms": 0.6,
                    "frame_swap_buffers_p95_ms": 1.0,
                }
                for phase, jank in {
                    "library_scroll": 14.0,
                    "details": 9.0,
                    "navigation": 11.0,
                    "background_resume": 8.0,
                    "activity_recreation": 7.0,
                }.items()
            },
        }

    def test_compares_frame_and_memory_metrics_without_inventing_missing_values(self):
        result = comparison.compare(self.sample(20.0, 10000), self.sample(18.0, 11000))
        self.assertTrue(result["same_refresh_rate"])
        self.assertEqual(result["metrics"]["frame_p90_ms"]["r8_vs_r7_percent"], -10.53)
        self.assertEqual(result["metrics"]["frame_p95_ms"]["r8_vs_r7_percent"], -10.0)
        self.assertEqual(result["metrics"]["android_deadline_janky_percent"]["r8"], 12.0)
        self.assertEqual(result["metrics"]["frame_p95_ms"]["r7"], 20.0)
        self.assertEqual(result["metrics"]["frame_p95_ms"]["r8"], 18.0)
        self.assertEqual(result["metrics"]["process_pss_kb"]["r8_vs_r7_percent"], 10.0)
        self.assertEqual(result["metrics"]["phase_navigation_ms"]["r8_vs_r7_percent"], 0.0)
        self.assertIsNone(result["metrics"]["frame_p99_ms"]["r8_vs_r7_percent"])
        self.assertTrue(result["same_workload"])

    def test_phase_metrics_are_compared_separately(self):
        result = comparison.compare(self.sample(20.0, 10000), self.sample(18.0, 11000))
        self.assertEqual(result["metrics"]["phase_library_scroll_frame_count"]["r7"], 20)
        self.assertEqual(result["metrics"]["phase_library_scroll_frame_p95_ms"]["r7"], 20.0)
        self.assertEqual(result["metrics"]["phase_library_scroll_android_deadline_janky_percent"]["r8"], 14.0)
        self.assertEqual(result["metrics"]["phase_navigation_frame_p95_ms"]["r8"], 18.0)

    def test_compact_notice_surfaces_paired_workload_metrics(self):
        result = comparison.compare(self.sample(20.0, 10000), self.sample(18.0, 11000))
        notice = comparison.compact_notice(result)
        self.assertIn("same_workload=true", notice)
        self.assertIn("frame_p95=R7 20 ms / R8 18 ms", notice)
        self.assertIn("android_deadline_jank=R7 12 % / R8 12 %", notice)
        self.assertIn("deadline_p95=R7 24 ms / R8 24 ms", notice)
        self.assertIn("nominal_overrun_within_deadline=R7 70 % / R8 70 %", notice)
        self.assertIn("scroll_deadline_p95=R7 24 ms / R8 24 ms", notice)
        self.assertIn("scroll_nominal_overrun_within_deadline=R7 70 % / R8 70 %", notice)
        self.assertIn("scroll_layout_draw_p95=R7 1.2 ms / R8 1.2 ms / R7 2.3 ms / R8 2.3 ms", notice)
        self.assertIn("phase_frame_p95_ms=library_scroll=R7 20 ms / R8 18 ms", notice)
        self.assertIn("phase_deadline_jank=library_scroll=R7 14 % / R8 14 %", notice)
        self.assertIn("phase_frame_p95_ms=", notice)
        self.assertIn("activity_recreation=R7 20 ms / R8 18 ms", notice)
        self.assertIn("end_pss=R7 10000 KB / R8 11000 KB", notice)
        self.assertIn("navigation=R7 1500 ms / R8 1500 ms", notice)

    def test_report_marks_different_fixtures_as_incomparable(self):
        baseline = self.sample(20.0, 10000)
        candidate = self.sample(18.0, 11000)
        candidate["fixture_manga_count"] = 159
        result = comparison.compare(baseline, candidate)
        self.assertFalse(result["same_workload"])

    def test_report_marks_different_repetition_counts_as_incomparable(self):
        baseline = self.sample(20.0, 10000)
        candidate = self.sample(18.0, 11000)
        candidate["journey_repetitions"] = 2
        self.assertFalse(comparison.compare(baseline, candidate)["same_workload"])

    def test_report_explains_refresh_budget_and_memory_snapshot_limits(self):
        result = comparison.compare(self.sample(20.0, 10000), self.sample(18.0, 11000))
        markdown = comparison.render(result, "r7-sha", "r8-sha")
        self.assertIn("not three independent installs or a statistically powered physical-device result", markdown)
        self.assertIn("UI Automator action durations", markdown)
        self.assertIn("SurfaceFlinger FrameTimeline plus sched/gfx/view events", markdown)
        self.assertIn("not peak memory", markdown)
        self.assertIn("R7 commit: `r7-sha`", markdown)


if __name__ == "__main__":
    unittest.main()
