"""Run the same production browser groups locally and in CI."""

import argparse
import json
import os
from pathlib import Path
import subprocess
import sys
from time import monotonic

ROOT = Path(__file__).resolve().parents[1]
BUNDLE = ROOT / "target/scala-2.13/antidle-opt/main.js"


def run_browser(group, artifacts):
    if not BUNDLE.is_file():
        print("Production browser bundle missing. Run `sbt fullOptJS` first.", file=sys.stderr)
        return 2

    artifacts = artifacts.resolve()
    artifacts.mkdir(parents=True, exist_ok=True)
    env = dict(os.environ, ANTIDLE_PRODUCTION="1", ANTIDLE_ARTIFACTS=str(artifacts))
    for label, budget, scripts in group:
        print(f"Running {label}", flush=True)
        deadline = monotonic() + budget * 60
        for script in scripts:
            try:
                result = subprocess.run(
                    [sys.executable, str(ROOT / "tests" / script)],
                    cwd=ROOT, env=env, timeout=max(0, deadline - monotonic()), check=False,
                )
            except subprocess.TimeoutExpired:
                print(f"{label} exceeded {budget} minutes while running {script}. Artifacts: {artifacts}", file=sys.stderr)
                return 1
            if result.returncode:
                print(f"{script} failed. Artifacts: {artifacts}", file=sys.stderr)
                return result.returncode

    print(f"Browser checks passed. Artifacts: {artifacts}")
    return 0


WEBKIT_GROUP = "webkit"

BROWSER_GROUPS = {
    "colony-ui": (
        ("production UI", 5, ("ci_browser_smoke.py",)),
        ("mobile navigation and resources", 3, ("mobile_navigation_smoke.py", "mobile_resources_smoke.py")),
        ("stable brood layout", 3, ("brood_layout_smoke.py",)),
        ("task controls", 3, ("task_controls_smoke.py",)),
        ("blocked-action feedback", 3, ("blocked_actions_smoke.py",)),
    ),
    "map": (("exploration and trails", 5, ("map_browser_smoke.py",)),),
    "prestige": (("prestige and outer-map progression", 5, ("prestige_smoke.py",)),),
    WEBKIT_GROUP: (("WebKit phone smoke", 3, ("webkit_smoke.py",)),),
    "offline": (
        ("offline play and updates", 5, ("offline_browser_smoke.py",)),
        ("preview save and worker isolation", 3, ("preview_browser_smoke.py",)),
    ),
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    browser = commands.add_parser("browser", help="Run a production browser group")
    browser.add_argument("group", choices=BROWSER_GROUPS)
    browser.add_argument("--artifacts", type=Path, default=ROOT / "test-results")
    commands.add_parser("browser-matrix", help="Print the GitHub Actions browser matrix")
    args = parser.parse_args()
    if args.command == "browser-matrix":
        print(json.dumps({"include": [
            {"suite": group, "engine": "webkit" if group == WEBKIT_GROUP else "chromium"}
            for group in BROWSER_GROUPS
        ]}))
        return 0
    return run_browser(BROWSER_GROUPS[args.group], args.artifacts)


if __name__ == "__main__":
    sys.exit(main())
