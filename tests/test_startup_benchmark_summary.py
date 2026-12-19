"""Tests for the CI Macrobenchmark result summarizer."""

import json
import sys
import tempfile
import unittest
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT / ".github/scripts"))

from summarize_startup_benchmarks import benchmark_results, metric_notices, render_summary  # noqa: E402


class StartupBenchmarkSummaryTest(unittest.TestCase):
    def test_reads_only_requested_class_and_renders_metric_statistics(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            result_path = root / "device" / "app.mekka.benchmark-benchmarkData.json"
            result_path.parent.mkdir()
            result_path.write_text(
                json.dumps(
                    {
                        "context": {
                            "build": {"model": "CI Emulator", "version": {"sdk": 34}},
                        },
                        "benchmarks": [
                            {
                                "name": "startupNoCompilation",
                                "className": "tachiyomi.macrobenchmark.ColdStartupBenchmark",
                                "metrics": {
                                    "timeToInitialDisplayMs": {
                                        "minimum": 100.0,
                                        "median": 120.0,
                                        "maximum": 150.0,
                                    },
                                    "Mekuri.Migration.awaitMaxMs": {
                                        "minimum": 5.0,
                                        "median": 7.0,
                                        "maximum": 9.0,
                                    },
                                },
                                "sampledMetrics": {
                                    "frameDurationCpuMs": {
                                        "P50": 2.0,
                                        "P90": 4.0,
                                        "P95": 5.0,
                                        "P99": 8.0,
                                    },
                                },
                            },
                            {
                                "name": "startupNoCompilation",
                                "className": "tachiyomi.macrobenchmark.WarmStartupBenchmark",
                                "metrics": {},
                                "sampledMetrics": {},
                            },
                        ],
                    },
                ),
                encoding="utf-8",
            )

            matches = benchmark_results(root, "tachiyomi.macrobenchmark.ColdStartupBenchmark")
            summary, raw = render_summary(
                "cold",
                "tachiyomi.macrobenchmark.ColdStartupBenchmark",
                matches,
            )

            self.assertEqual(len(matches), 1)
            self.assertIn("CI Emulator", summary)
            self.assertIn("`timeToInitialDisplayMs` | 120.00 | 100.00 | 150.00", summary)
            self.assertIn("`Mekuri.Migration.awaitMaxMs` | 7.00 | 5.00 | 9.00", summary)
            self.assertIn("`frameDurationCpuMs` | — | — | — | 2.00 | 4.00 | 5.00 | 8.00", summary)
            self.assertEqual(len(raw["benchmarks"]), 1)
            notices = metric_notices("cold", matches)
            self.assertTrue(any("timeToInitialDisplayMs" in notice for notice in notices))
            self.assertTrue(any("Mekuri.Migration.awaitMaxMs" in notice for notice in notices))
            self.assertTrue(any("frameDurationCpuMs" in notice for notice in notices))

    def test_missing_results_fail_instead_of_claiming_success(self):
        with self.assertRaisesRegex(ValueError, "No Macrobenchmark JSON result"):
            render_summary("cold", "tachiyomi.macrobenchmark.ColdStartupBenchmark", [])

    def test_corrupt_json_is_ignored(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "broken.json"
            path.write_text("not JSON", encoding="utf-8")
            self.assertEqual(
                benchmark_results(Path(directory), "tachiyomi.macrobenchmark.ColdStartupBenchmark"),
                [],
            )


if __name__ == "__main__":
    unittest.main()
