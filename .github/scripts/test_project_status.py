from __future__ import annotations

import importlib.util
import io
import os
import tempfile
import unittest
from contextlib import redirect_stdout
from datetime import datetime, timedelta, timezone
from pathlib import Path
from unittest.mock import patch

MODULE_PATH = Path(__file__).with_name("project_status.py")
SPEC = importlib.util.spec_from_file_location("project_status", MODULE_PATH)
status = importlib.util.module_from_spec(SPEC)
assert SPEC.loader is not None
SPEC.loader.exec_module(status)


class ProjectStatusTests(unittest.TestCase):
    def test_duration_uses_now_for_active_jobs(self) -> None:
        begin = datetime(2027, 1, 1, 12, tzinfo=timezone.utc)
        now = begin + timedelta(minutes=4)
        self.assertEqual(status.duration(begin.isoformat(), None, now), 240)

    def test_report_shows_running_and_failed_jobs_and_fixed_progress(self) -> None:
        now = datetime.now(timezone.utc)
        stamp = lambda offset: (now + timedelta(minutes=offset)).isoformat().replace("+00:00", "Z")
        run_list = {
            "workflow_runs": [
                {"id": 2, "run_number": 72, "head_sha": "b" * 40, "status": "in_progress", "conclusion": None, "created_at": stamp(-8), "run_started_at": stamp(-7), "updated_at": stamp(-1), "html_url": "https://example.test/72"},
                {"id": 1, "run_number": 71, "head_sha": "a" * 40, "status": "completed", "conclusion": "failure", "created_at": stamp(-30), "run_started_at": stamp(-29), "updated_at": stamp(-20), "html_url": "https://example.test/71"},
            ]
        }
        job_results = {
            2: {"jobs": [{"name": "Native API compile", "status": "in_progress", "conclusion": None, "started_at": stamp(-7), "completed_at": None, "runner_name": "runner-arm64", "steps": []}]},
            1: {"jobs": [{"name": "Xcode Release", "status": "completed", "conclusion": "failure", "started_at": stamp(-29), "completed_at": stamp(-20), "runner_name": "runner-arm64", "steps": [{"name": "Swift build", "conclusion": "failure"}]}]},
        }

        def fake_api(path: str, _token: str) -> dict:
            if "/workflows/" in path:
                return run_list
            run_id = int(path.split("/runs/")[1].split("/")[0])
            return job_results[run_id]

        with tempfile.NamedTemporaryFile(delete=False) as summary:
            summary_path = summary.name
        try:
            with patch.object(status, "api_get", side_effect=fake_api), patch.dict(os.environ, {"GH_REPOSITORY": "test/repo", "GITHUB_STEP_SUMMARY": summary_path}), redirect_stdout(io.StringIO()) as output:
                self.assertEqual(status.main(), 0)
            report = output.getvalue()
            self.assertIn("28%", report)
            self.assertIn("in_progress", report)
            self.assertIn("runner-arm64", report)
            self.assertIn("failure", report)
            self.assertIn("Swift build", report)
            self.assertIn("72%", report)
            self.assertIn("28%", Path(summary_path).read_text(encoding="utf-8"))
        finally:
            Path(summary_path).unlink(missing_ok=True)


if __name__ == "__main__":
    unittest.main()
