import json
import sys
import tempfile
import unittest
from unittest.mock import patch
from importlib.util import module_from_spec, spec_from_file_location
from pathlib import Path

SCRIPT = Path(__file__).resolve().parents[1] / ".github/scripts/summarize_startup_diagnostics.py"
SPEC = spec_from_file_location("summarize_startup_diagnostics", SCRIPT)
assert SPEC and SPEC.loader
SUMMARY = module_from_spec(SPEC)
SPEC.loader.exec_module(SUMMARY)


class StartupDiagnosticsSummaryTest(unittest.TestCase):
    def test_parses_android_start_times_frame_drawn_and_memory(self):
        with tempfile.TemporaryDirectory() as temporary_directory:
            run = Path(temporary_directory) / "runs" / "cold-01"
            run.mkdir(parents=True)
            (run / "am-start.txt").write_text(
                "Status: ok\nLaunchState: COLD\nTotalTime: 1280\nWaitTime: 1301\n",
                encoding="utf-8",
            )
            (run / "start-uptime-ms.txt").write_text("10000\n", encoding="utf-8")
            (run / "logcat.txt").write_text(
                "Displayed app.mekka.dev/eu.kanade.MainActivity: +1s100ms\n"
                "Fully drawn app.mekka.dev/eu.kanade.MainActivity: +1s800ms\n"
                "I/Mekuri: Mekuri.MainInterfaceReady uptimeMs=11800\n"
                "I/Mekuri: Mekuri.Migration.StepComplete version=4.0 durationMs=25\n"
                "I/Mekuri: Mekuri.Migration.StepComplete version=7.0 durationMs=35\n"
                "I/Mekuri: Mekuri.Migration.WaitComplete durationMs=75\n",
                encoding="utf-8",
            )
            (run / "meminfo.txt").write_text(" TOTAL PSS: 123,456\n TOTAL RSS: 234,567\n", encoding="utf-8")
            (run / "gfxinfo.txt").write_text(
                " Total frames rendered: 88\n Janky frames: 3 (3.4%)\n"
                " 50th percentile: 8ms\n 90th percentile: 16ms\n"
                " 95th percentile: 24ms\n 99th percentile: 32ms\n",
                encoding="utf-8",
            )

            result = SUMMARY.parse_run(run)

        self.assertEqual("ok", result["status"])
        self.assertEqual("COLD", result["launch_state"])
        self.assertEqual(1280, result["am_total_time_ms"])
        self.assertEqual(1100, result["displayed_ms"])
        self.assertEqual(1800, result["fully_drawn_ms"])
        self.assertEqual(1800, result["main_interface_ready_ms"])
        self.assertEqual(
            [{"version": "4.0", "duration_ms": 25}, {"version": "7.0", "duration_ms": 35}],
            result["migration_steps"],
        )
        self.assertEqual(75, result["migration_await_ms"])
        self.assertEqual(2, result["migration_step_count"])
        self.assertEqual(60, result["migration_duration_ms"])
        self.assertEqual(123456, result["total_pss_kb"])
        self.assertEqual(234567, result["total_rss_kb"])
        self.assertEqual(3, result["janky_frames"])
        self.assertEqual({"p50": 8, "p90": 16, "p95": 24, "p99": 32}, result["frame_percentiles_ms"])
        self.assertEqual(24, result["frame_p95_ms"])

    def test_summary_reports_n_median_spread_and_variability(self):
        samples = [
            {"sample": "cold-01", "am_total_time_ms": 100},
            {"sample": "cold-02", "am_total_time_ms": 120},
            {"sample": "cold-03", "am_total_time_ms": 200},
        ]

        result = SUMMARY.summarize(samples, "am_total_time_ms")

        self.assertEqual(3, result["n"])
        self.assertEqual(120, result["median"])
        self.assertEqual(100, result["min"])
        self.assertEqual(200, result["max"])
        self.assertEqual([("cold-01", 100), ("cold-02", 120), ("cold-03", 200)], result["samples"])

    def test_github_notice_exposes_compact_medians_and_missing_sample_counts(self):
        samples = [
            {
                "sample": "cold-01",
                "am_total_time_ms": 800,
                "am_wait_time_ms": 820,
                "displayed_ms": 700,
                "fully_drawn_ms": 1200,
                "main_interface_ready_ms": 900,
                "total_pss_kb": 120000,
                "janky_frames": 5,
                "frame_p95_ms": 24,
                "frame_p99_ms": 40,
                "fatal_or_anr": False,
            },
            {
                "sample": "cold-02",
                "am_total_time_ms": 1000,
                "am_wait_time_ms": 1020,
                "displayed_ms": None,
                "fully_drawn_ms": 1400,
                "main_interface_ready_ms": 1100,
                "total_pss_kb": 140000,
                "janky_frames": 7,
                "frame_p95_ms": None,
                "frame_p99_ms": None,
                "fatal_or_anr": True,
            },
        ]

        notice = SUMMARY.github_notice("Cold process launches", samples)

        self.assertIn("samples=2", notice)
        self.assertIn("AM TotalTime=900ms (n=2)", notice)
        self.assertIn("Displayed=700ms (n=1)", notice)
        self.assertIn("Frame p95=24ms (n=1)", notice)
        self.assertIn("crash/ANR samples=1", notice)

    def test_report_keeps_resume_samples_separate_from_cold_launches(self):
        with tempfile.TemporaryDirectory() as temporary_directory:
            root = Path(temporary_directory)
            runs = root / "runs"
            runs.mkdir()
            for name, launch_state in (
                ("initial-launch", "COLD"),
                ("cold-01", "COLD"),
                ("resume-01", "HOT"),
            ):
                run = runs / name
                run.mkdir()
                (run / "am-start.txt").write_text(
                    f"Status: ok\nLaunchState: {launch_state}\nTotalTime: 100\nWaitTime: 101\n",
                    encoding="utf-8",
                )
                (run / "start-uptime-ms.txt").write_text("1000\n", encoding="utf-8")
                (run / "logcat.txt").write_text("", encoding="utf-8")
                (run / "meminfo.txt").write_text("", encoding="utf-8")
                (run / "gfxinfo.txt").write_text("", encoding="utf-8")
            (root / "device.txt").write_text("sdk=34\n", encoding="utf-8")
            json_output = root / "summary.json"
            markdown_output = root / "summary.md"
            with patch.object(
                sys,
                "argv",
                [
                    str(SCRIPT),
                    "--root",
                    str(root),
                    "--json-output",
                    str(json_output),
                    "--markdown-output",
                    str(markdown_output),
                ],
            ):
                status = SUMMARY.main()
            report = json.loads(json_output.read_text(encoding="utf-8"))
            markdown = markdown_output.read_text(encoding="utf-8")

        self.assertEqual(0, status)
        self.assertEqual(["COLD"], [run["launch_state"] for run in report["cold_process_launches"]])
        self.assertEqual(["HOT"], [run["launch_state"] for run in report["home_resumes"]])
        self.assertEqual(["initial-launch"], [run["sample"] for run in report["initial_launch_after_ci_install"]])
        self.assertEqual(
            0,
            report["summaries"]["initial_launch_after_ci_install"]["migration_duration_ms"]["median"],
        )
        self.assertIn("not presented as a Macrobenchmark warm launch", markdown)
        self.assertIn("not a guaranteed fresh-data install", markdown)


if __name__ == "__main__":
    unittest.main()
