"""Gate on CodeQL severity without printing descriptions, paths, snippets or input data."""
import json
import sys
from pathlib import Path


def blockers(report):
    runs = report.get("runs")
    if not runs:
        raise ValueError("Missing CodeQL runs")
    count = 0
    for run in runs:
        driver = run.get("tool", {}).get("driver", {})
        tools = [driver, *run.get("tool", {}).get("extensions", [])]
        rules = {r["id"]: r for tool in tools for r in tool.get("rules", [])}
        if not rules or not isinstance(run.get("results"), list):
            raise ValueError("Incomplete CodeQL run")
        for result in run["results"]:
            rule = rules.get(result.get("ruleId"))
            if not rule:
                raise ValueError("Unknown CodeQL rule")
            score = float(rule.get("properties", {}).get("security-severity", 0))
            if not 0 <= score <= 10:
                raise ValueError("Invalid security severity")
            level = result.get("level", rule.get("defaultConfiguration", {}).get("level"))
            count += int(level == "error" or score >= 7.0)
    return count


def main(folder):
    files = list(Path(folder).glob("*.sarif"))
    if not files:
        raise SystemExit("No CodeQL results. Check the analysis job.")
    try:
        total = sum(blockers(json.loads(f.read_text())) for f in files)
    except (OSError, ValueError, KeyError, TypeError, AttributeError):
        raise SystemExit("Incomplete CodeQL results. Review the analysis job.") from None
    if total:
        raise SystemExit(f"Review {total} blocking CodeQL result(s) in GitHub code scanning.")
    print(f"Checked {len(files)} CodeQL report(s). Review lower-severity alerts in GitHub.")


if __name__ == "__main__":
    main(sys.argv[1])
