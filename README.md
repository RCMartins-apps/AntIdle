# Ant Idle

A browser-based incremental game about growing an ant colony. [Play Ant Idle](https://rcmartins-apps.github.io/AntIdle/).

## Run locally

Install Java, sbt, and Python 3. The sbt version is pinned in [project/build.properties](project/build.properties).

```sh
python3 scripts/dev.py game --watch
```

Open the URL printed by the launcher. Omit `--watch` for a one-time build.
Use `--port 8766` if the default port is busy. On Windows, use `python` if
`python3` is unavailable. Run `python scripts/dev.py doctor` to check the local
toolchain.

## Main commands

| Task | Command |
| --- | --- |
| Build and run engine and balance tests | `sbt fullOptJS test balance/test` |
| Check Scala formatting | `sbt scalafmtCheckAll balance/scalafmtCheckAll scalafmtSbtCheck` |
| Open Colony Workshop | `python3 scripts/upgrade_editor.py` |
| Run a seeded balance simulation | `python3 scripts/balance.py --out /tmp/antidle-balance --policy balanced --seed 42 --hours 1` |
| Package a release after `fullOptJS` | `python3 scripts/package_site.py --out /tmp/antidle-site` |
| Check production browser flows after `fullOptJS` | `python3 scripts/check.py browser colony-ui` |
| Check packaged offline play after `fullOptJS` | `python3 scripts/check.py browser offline` |

Workshop and the balance simulator also require Node.js. Workshop runs at [localhost:8765](http://localhost:8765).

Install the browser test dependencies once.

```sh
python3 -m pip install -r tests/requirements-browser.txt
python3 -m playwright install chromium
```

## Saves and offline play

The game saves in the current browser. Use **Download backup** in Settings to keep a copy. To install or play offline, open the deployed game online and wait for **Available offline**. [Offline support](docs/OFFLINE.md)

## Documentation

- [Development guide](AGENTS.md), [browser checks](tests/README.md), and [CI and previews](docs/CI-WORKFLOW.md)
- [Colony Workshop and balance tuning](docs/BALANCING.md) and [balance simulator](tools/balance/README.md)
- [Exploration](docs/EXPLORATION.md), [milestones](docs/MILESTONES.md), and [prestige](docs/PRESTIGE.md)
- [Game direction](docs/VISION.md), [design decisions](docs/DECISIONS.md), and [project handoff](docs/HANDOFF.md)
