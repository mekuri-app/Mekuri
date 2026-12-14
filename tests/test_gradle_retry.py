import os
from pathlib import Path
import subprocess
import tempfile
import unittest


SCRIPT = Path(__file__).resolve().parents[1] / ".github/scripts/run-gradle-check.sh"


class GradleRetryTest(unittest.TestCase):
    def run_check(self, failures, error):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            (root / "gradlew").write_text(
                "#!/usr/bin/env bash\n"
                "n=0; [[ ! -f count ]] || n=$(cat count)\n"
                "n=$((n + 1)); echo $n > count\n"
                f"if (( n <= {failures} )); then echo '{error}'; exit 1; fi\n"
                "exit 0\n"
            )
            (root / "gradlew").chmod(0o755)
            (root / "sleep").write_text("#!/usr/bin/env bash\nexit 0\n")
            (root / "sleep").chmod(0o755)
            env = dict(os.environ, PATH=f"{root}:{os.environ['PATH']}", RUNNER_TEMP=str(root))
            result = subprocess.run([str(SCRIPT), "testDebugUnitTest"], cwd=root, env=env, capture_output=True, text=True)
            return result, int((root / "count").read_text())

    def test_retries_explicit_rate_limit_and_recovers(self):
        result, count = self.run_check(2, "Could not download: Received status code 429 from server")
        self.assertEqual((result.returncode, count), (0, 3))
        self.assertIn("retrying Gradle", result.stderr)

    def test_rate_limit_eventually_fails(self):
        result, count = self.run_check(3, "Could not resolve: HTTP 429")
        self.assertEqual((result.returncode, count), (1, 3))
        self.assertIn("::error::", result.stderr)

    def test_does_not_retry_a_test_that_merely_logs_a_rate_limit(self):
        result, count = self.run_check(1, "Assertion failed after HTTP 429")
        self.assertEqual((result.returncode, count), (1, 1))

    def test_does_not_retry_compiler_failure(self):
        result, count = self.run_check(1, "Kotlin compiler error")
        self.assertEqual((result.returncode, count), (1, 1))
        self.assertNotIn("retrying Gradle", result.stderr)


if __name__ == "__main__":
    unittest.main()
