# Balance lab

This developer tool runs the **actual Scala.js game engine**, one tick at a time,
without waiting for wall-clock time. No balances or resources are substituted.
It does not ship in the game's browser bundle.

```sh
python3 scripts/balance.py --out /tmp/balance-before
# After changing game values, rebuild and compare:
python3 scripts/balance.py --out /tmp/balance-after --baseline /tmp/balance-before/report.json
# Quick focused experiment:
python3 scripts/balance.py --out /tmp/balance-short --policy balanced --seed 42 --hours 1
```

Requires Java/sbt, Node and Python 3 (standard library only). Use `--sbt PATH`
when sbt isn't on PATH. Output directories must be new. Open `index.html` directly
in a browser: it has no server or external assets. `report.json` contains the
complete machine-readable results, `milestones.csv` supports spreadsheets and
`checkpoints/**/*.save.txt` can be pasted into the game's **Settings → Import**
dialog. Choose **Open in playtest slot** to load the checkpoint in a separate
colony. Autosaves, manual saves, and reloads use the playtest slot until you
choose **Return to regular colony**. JSON checkpoints use the normal game save
schema. They contain the actual simulated colony, not a staged
approximation. Saves are stamped at export; importing days later can store offline
time as usual, which you can choose not to spend during a pacing check.

The historical pre-map comparison is recorded in [INITIAL_RESULTS.md](INITIAL_RESULTS.md).
Version 7 uses the [handcrafted map](../../docs/EXPLORATION.md); rebuild before running it.
Its first measured run is recorded in [MAP_RESULTS.md](MAP_RESULTS.md). The linear
collection/Shared Paths pass is measured in [TRAIL_RESULTS.md](TRAIL_RESULTS.md).

Use the [Colony Workshop](../../docs/BALANCING.md#colony-workshop)
to explore dependencies and change prices and unlocks before the `balance-after`
run. Saving in the editor writes the same override file used by game builds and
the simulator's rebuild.

## What is simulated

`BalanceSimulator` calls `TickUpdater.updateAllData(data)` at the real five
ticks per simulated second. The browser controller schedules autosaves separately.
The browser and runner share pure unlock reconciliation and the same post-action
normalization. Actions use the normal engine's cost/eligibility helpers. The
world seed drives discoveries, aging and other random outcomes. Offline time
multipliers are not spent. Prestige is the normal reset with normal inheritance.

The default configuration has two seeds and three policies. They differ in
population targets, party sizes (multiples of five, from 5 to 50), additional scouts beyond a two-scout colony target and how many workers are reserved
for digging, brood care and aphids. The policy `aphids` value means worker tenders;
policies relocate additional groups of ten aphids to populate their housing. They share explicit research priorities and use scouts to reveal/study sites, then workers to collect needed resources.
Change `tools/balance/default.json` or pass another file with `--config` to test
hypotheses. Policy names are labels, not promises of optimal play. Research only
considers the first visible unfinished priority; this is intentionally inspectable.

Each policy makes at most one strategic decision every five simulated seconds.
A decision can batch orders/assignments, so the count is **not literal UI clicks**.
The runner uses the same starting provisions, worker production and emergency
recovery as the browser. Current policies
pursue safe exploration/discoveries, the outpost and royal brood; they don't
model voluntary raids/territory or every possible upgrade/expansion. Targets
and these rules are policy assumptions, not changes to game rules.

## Reproducible pacing scenarios

Run the balanced policy with seed 42 and stop at the first founding:

```sh
python3 scripts/balance.py --out /tmp/pacing-before --policy balanced --seed 42 --foundings 1
# After a balance change:
python3 scripts/balance.py --out /tmp/pacing-after --policy balanced --seed 42 --foundings 1 \
  --baseline /tmp/pacing-before/report.json
```

The report highlights three intervals: colony start to the first small worker,
the first revealed hex to the first completed Ring 1 · (0, -1) search, and Royal
Nursery completion to the first daughter ready to found. Each row links to a
normal save at the start of that interval. Replay it in the playtest slot
at normal speed. The longest recorded wait describes that policy's missing
prerequisites during the interval. An unfinished interval stays visible with
any available checkpoint. The baseline column compares exact simulated time
and has no pass threshold.

### Initial baseline

Balanced policy, seed 42, current engine at `d04a5cd` with scenario
instrumentation. The colony founded at 1h 32m 50s.

| Scenario | Elapsed | Longest policy wait | Replay from |
| --- | ---: | --- | --- |
| First worker | 20.4s | Brood development or housing · 15.4s | `colony-0-founding-start.save.txt` |
| First safe search | 1m 30.0s | Scouts, supplies or storage · 25.0s | `colony-0-first-hexagon.save.txt` |
| Raise first daughter queen | 10m 24.8s | Scouts, supplies or storage · 1m 15.0s | `colony-0-royal-nursery.save.txt` |

All three saves are under `checkpoints/balanced-42/` in the generated report.

## Reading results

- Milestones report both total time and time since that colony's founding.
  Baseline deltas match policy name, seed, milestone and colony. Check the full
  configuration before treating a delta as a controlled comparison.
- Stocks and workforce samples help connect delays to labor allocation, dwindling
  reserves and population. Samples can miss brief changes. Resource occupancy is
  tick-exact but includes time **before resource unlock**, so zero doesn't always
  mean a shortage. At-capacity ticks mean potential unused production, not an
  automatically bad result.
- Waits are episodes where **this policy chose no action**, with its next goal and
  missing prerequisites. The game might offer other useful actions. They are not
  proof of a forced wait or softlock. A run that misses its goal ends as
  `budget_exhausted`, not "impossible".
- Starvation and aging deaths use the engine's permanent statistics. Event logs
  cap at 20,000 entries; total decision counts still include all actions. Samples
  adapt to roughly 5,000/run. Larger budgets/seeds still take CPU and disk space.
- Provenance includes the effective Workshop balance ID shown in Settings, the commit, source hash, simulator config hash, Node version and execution
  time. Commit custom configurations to make experiments reproducible. Reusing a
  bundle with `--skip-build` is convenient but may be stale after editing code.

## From numbers to fun

Use the tool to find suspicious stretches, then import a nearby checkpoint and
play **at normal speed** for a few minutes. Ask: was the next goal clear; were
there useful choices; did an upgrade feel worth its cost; was waiting rewarding
or merely empty? A fast bot cannot answer those questions. Compare a small,
controlled change against the same policies and seeds, then manually check the
parts whose timings moved. Avoid adjusting every number until one bot wins.

A useful first workflow is: save a baseline, pick one uncomfortable milestone,
look at its preceding stocks/decisions, change one lever, rerun and spot-check.
Early-game, exploration, outpost and queen-rearing checkpoints make this much
less work than replaying the entire game after every update.

## Verification

```sh
sbt test balance/test
python3 -m unittest discover -s tests -p 'balance*_test.py'
```

Tests check determinism, real resource costs, valid save round-trips, no free
resources without gathering, and pure/browser unlock parity. PR CI runs the
Scala suites alongside the existing production browser gate. Long progression
benchmarks are developer experiments, not pass/fail claims about fun.

For a generated report and checkpoint browser check (after `fullOptJS`):

```sh
python3 tests/balance_browser_smoke.py /tmp/balance-before
```

Founding policies select the introductory Understandings atomically: Shared Paths
first, Beyond the Woodland second. For third-colony coverage, use a configuration
with `foundings: 3`; outer-map milestones record range ownership, reveal and study.
The policy can research outer upgrades and its aphid target still counts tenders.

Default policies include the new milestone research priorities. They still pay
normal costs and meet this-run goals through actual mission returns and births.

## Inspect a colony backup

Run `sbt balance/fastOptJS` once, then run
`python3 scripts/inspect_save.py path/to/colony.save.txt` from the repository root.
This works offline with Node and the built runner. It reports the source save
version, migration steps, and the resulting chamber levels. Malformed or
unsupported backups return a nonzero exit code. The input file is opened read-only.
