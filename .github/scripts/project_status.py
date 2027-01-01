#!/usr/bin/env python3
"""Build a compact, evidence-based GitHub Actions and porting status report."""

from __future__ import annotations

import json
import os
import statistics
import sys
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from pathlib import Path

API = "https://api.github.com"
WORKFLOW = "apple-kmp-framework.yml"
ROOT = Path(__file__).resolve().parents[2]


def parse_time(value: str | None) -> datetime | None:
    if not value:
        return None
    return datetime.fromisoformat(value.replace("Z", "+00:00"))


def duration(start: str | None, end: str | None, now: datetime) -> float | None:
    begin = parse_time(start)
    if begin is None:
        return None
    finish = parse_time(end) or now
    return max(0.0, (finish - begin).total_seconds())


def pretty(seconds: float | None) -> str:
    if seconds is None:
        return "未知"
    minutes = round(seconds / 60)
    return f"{minutes // 60}h {minutes % 60}m" if minutes >= 60 else f"{minutes}m"


def api_get(path: str, token: str) -> dict | list:
    request = urllib.request.Request(
        API + path,
        headers={
            "Accept": "application/vnd.github+json",
            "User-Agent": "rikkahub-project-status",
            **({"Authorization": f"Bearer {token}"} if token else {}),
        },
    )
    with urllib.request.urlopen(request, timeout=20) as response:
        return json.load(response)


def main() -> int:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    repo = os.environ.get("GH_REPOSITORY", "yhx122/RikkaHub-Apple")
    token = os.environ.get("GH_TOKEN", "")
    now = datetime.now(timezone.utc)
    workflow = api_get(f"/repos/{repo}/actions/workflows/{WORKFLOW}/runs?per_page=40", token)
    runs = workflow.get("workflow_runs", [])
    selected = [run for run in runs if run["status"] in ("queued", "in_progress")]
    selected.extend(run for run in runs if run["status"] == "completed")
    active_runs = [run for run in selected if run["status"] in ("queued", "in_progress")]
    completed_runs = [run for run in selected if run["status"] == "completed"][:12]
    selected = sorted(active_runs + completed_runs, key=lambda item: item["created_at"], reverse=True)

    def load_jobs(run: dict) -> tuple[int, list[dict]]:
        details = api_get(f"/repos/{repo}/actions/runs/{run['id']}/jobs?per_page=100", token)
        return run["id"], details.get("jobs", [])

    with ThreadPoolExecutor(max_workers=6) as pool:
        jobs_by_run = dict(pool.map(load_jobs, selected))
    historical_durations: dict[str, list[float]] = {}
    historical_queue: list[float] = []
    for run in selected:
        jobs = jobs_by_run[run["id"]]
        for job in jobs:
            elapsed = duration(job.get("started_at"), job.get("completed_at"), now)
            if job.get("status") == "completed" and elapsed is not None and elapsed > 0:
                historical_durations.setdefault(job["name"], []).append(elapsed)
                queue_delay = duration(run.get("created_at"), job.get("started_at"), now)
                if queue_delay is not None:
                    historical_queue.append(queue_delay)

    progress = json.loads((ROOT / "docs/porting/PROGRESS.json").read_text(encoding="utf-8"))
    category_labels = {
        "apple_verified": "完整实现并经当前 SHA Apple 验证",
        "implemented_unverified": "已实现但未经过当前 SHA Apple 验证",
        "partial": "部分实现或只有基础框架",
        "not_ported": "尚未移植",
    }
    categories = {key: {"id": key, "label": label, "weight_percent": 0} for key, label in category_labels.items()}
    for group in progress["groups"]:
        categories[group["state"]]["weight_percent"] += group["weight_percent"]
    if sum(group["weight_percent"] for group in progress["groups"]) != 100:
        raise ValueError("PROGRESS.json feature weights must total exactly 100")
    score = progress["score"]
    verified = categories["apple_verified"]["weight_percent"]
    unverified = categories["implemented_unverified"]["weight_percent"]
    partial = categories["partial"]["weight_percent"]
    missing = categories["not_ported"]["weight_percent"]
    overall = round(
        verified * score["apple_verified_credit"]
        + unverified * score["implemented_unverified_credit"]
        + partial * score["partial_credit"]
    )

    lines = [
        "# RikkaHub-Apple live status",
        f"Updated {now.strftime('%Y-%m-%d %H:%M UTC')} · workflow history: latest {len(selected)} runs",
        "",
        "## Product porting progress",
        f"- **Overall:** {overall}% (estimated remaining scope: {100 - overall}%)",
        f"- Complete and Apple-verified: {verified}%",
        f"- Implemented, Apple validation pending: {unverified}%",
        f"- Partial/framework only: {partial}%",
        f"- Not ported: {missing}%",
        f"- Scoring: {score['explanation']}",
        f"- Basis SHA: `{progress['basis_sha']}`; this is a manually maintained feature-scope estimate.",
        "",
        "### Largest remaining gaps",
    ]
    lines.extend(f"- {gap}" for gap in progress["top_gaps"])
    lines += ["", "### Weighted feature groups", "| Feature group | Weight | State |", "|---|---:|---|"]
    state_names = {key: value["label"] for key, value in categories.items()}
    lines.extend(f"| {group['label']} | {group['weight_percent']}% | {state_names[group['state']]} |" for group in progress["groups"])
    lines += ["", "## Apple CI queue and runtime", "| Run | SHA | Status / failed step | Queue elapsed / estimate | Runtime elapsed | Historical job average | ETA |", "|---|---|---|---:|---:|---:|---:|"]

    queue_estimate = (
        (statistics.median(historical_queue), statistics.quantiles(historical_queue, n=4)[2])
        if len(historical_queue) >= 4
        else None
    )
    active_eta: list[float] = []
    for run in selected:
        status = run["status"]
        jobs = jobs_by_run.get(run["id"], [])
        queue_elapsed = duration(run.get("created_at"), run.get("run_started_at"), now)
        queue_text = pretty(queue_elapsed) if status == "queued" else "—"
        if status == "queued" and queue_estimate:
            queue_text += f" / wait p50–p75 {pretty(queue_estimate[0])}–{pretty(queue_estimate[1])}"
        elif status == "queued":
            queue_text += " / 未知（无足够历史）"
        run_elapsed = duration(run.get("run_started_at"), None, now) if status == "in_progress" else duration(run.get("run_started_at"), run.get("updated_at"), now)
        expected = []
        averages = []
        for job in jobs:
            samples = historical_durations.get(job["name"], [])
            average = statistics.mean(samples) if samples else None
            if average is not None:
                averages.append(average)
            if job.get("status") != "completed" and average is not None:
                job_elapsed = duration(job.get("started_at"), None, now)
                expected.append(max(0.0, average - (job_elapsed or 0.0)))
        avg_text = pretty(statistics.mean(averages)) if averages else "未知"
        eta_seconds = max(expected) if expected else None
        eta_text = pretty(eta_seconds)
        if status == "queued" and queue_estimate:
            eta_text = f"等待 p50–p75 + {pretty(statistics.mean(averages)) if averages else '历史运行时未知'}"
        elif status == "queued":
            eta_text = "未知"
        elif status == "in_progress" and eta_seconds is not None:
            active_eta.append(eta_seconds)
        sha = run["head_sha"][:12]
        url = run["html_url"]
        failure = ""
        if run.get("conclusion") not in (None, "success"):
            failed_jobs = [job for job in jobs if job.get("conclusion") == "failure"]
            failed_steps = [step["name"] for job in failed_jobs for step in job.get("steps", []) if step.get("conclusion") == "failure"]
            failure = f" / {', '.join(failed_steps or [job['name'] for job in failed_jobs]) or run['conclusion']}"
        status_text = f"{status}{'/' + run['conclusion'] if run.get('conclusion') else ''}{failure}"
        lines.append(f"| [#{run['run_number']}]({url}) | `{sha}` | {status_text} | {queue_text} | {pretty(run_elapsed)} | {avg_text} | {eta_text} |")
        if status == "in_progress":
            for job in jobs:
                if job.get("status") == "completed":
                    continue
                samples = historical_durations.get(job["name"], [])
                average = statistics.mean(samples) if samples else None
                elapsed = duration(job.get("started_at"), None, now)
                remaining = max(0.0, average - (elapsed or 0.0)) if average is not None and elapsed is not None else None
                lines.append(f"| ↳ {job['name']} / {job['status']} | runner `{job.get('runner_name') or '未分配'}` | — | — | {pretty(elapsed)} | {pretty(average)} | {pretty(remaining)} |")

    lines += ["", "Expected time is based on recent completed runs of the same job and observed queue delays. A queued run has no reliable start estimate when history is insufficient; these are estimates, not guarantees."]
    if active_eta:
        lines.append(f"- Current in-progress validations: largest observed historical ETA is about {pretty(max(active_eta))}; completion time remains runner-capacity dependent.")
    else:
        lines.append("- Full Apple validation completion ETA: unknown until a Runner starts the queued batch.")
    output = "\n".join(lines) + "\n"
    print(output)
    summary = os.environ.get("GITHUB_STEP_SUMMARY")
    if summary:
        with open(summary, "a", encoding="utf-8") as stream:
            stream.write(output)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
