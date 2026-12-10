"""Inspect a colony backup offline with AntIdle's production decoder."""

import argparse
from pathlib import Path
import subprocess
import sys

from balance import ROOT, balance_bundle


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("backup", type=Path, help="Path to a downloaded or copied colony backup")
    args = parser.parse_args()
    try:
        bundle = balance_bundle()
        with args.backup.open("rb") as source:
            return subprocess.run(
                ["node", str(bundle), "--inspect-save"], cwd=ROOT, stdin=source, check=False
            ).returncode
    except (OSError, ValueError) as error:
        print(f"Could not inspect save. {error}", file=sys.stderr)
        return 2


if __name__ == "__main__":
    sys.exit(main())
