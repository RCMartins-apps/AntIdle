# Changing balance and unlock timing

The game and the balance runner share upgrade and exploration definitions.
The game uses a handcrafted finite map. Older XP pacing baselines are historical.

## Colony Workshop

From the repository root:

```sh
python3 scripts/upgrade_editor.py
```

Open `http://127.0.0.1:8765`. The editor uses Python 3, Node.js and the
project's existing sbt installation and dependency cache. Run the normal
project setup once to populate that cache. The editor build uses cached
dependencies and the page calls only the local server. Use `--sbt /path/to/sbt`
if needed or `--skip-build` to reopen using the last engine build.
On Windows, the launcher automatically resolves `sbt.bat` or `sbt.cmd`
through `cmd.exe`. If sbt is not on `PATH`, pass its full path, for example
`python scripts/upgrade_editor.py --sbt C:\\tools\\sbt\\bin\\sbt.bat`.

To check saved catalogs from the terminal after editing JSON, run:

```sh
python3 scripts/upgrade_editor.py --validate
```

This checks all six balance catalogs with the Workshop's engine validators.
It reports invalid files and any available record and field details, exits
nonzero on failure, and leaves the catalogs untouched. Pass `--skip-build` to
reuse an existing balance runner.

The Workshop header stays visible while you scroll the active editor.
In **Upgrades**, the tree and upgrade settings have separate scroll areas.
On narrow screens, scroll the workspace below the header to move between them.

Read the tree top to bottom. Lines link required upgrade purchases. Exploration
research uses Local Exploration as an ordinary prerequisite. The tree and cost
inputs use the game's resource icons.
Select an upgrade to edit its prices, required purchases, discovery and
other reveal gates. Add or remove links in **Prerequisites**. The new links
appear immediately. Use **Rearrange tree** to move cards into dependency order
when ready, or change **Per row** to wrap wide tiers between one and eight cards.
Search by title or stable ID and press Enter to jump to the matching node.
**Title and help** edits player-facing copy. **Bonuses** lets you add, edit,
or remove multiple typed effects. Production percentages target Sugar
Collectors, Scraps Gatherers, Aphid Tenders or Dew Gatherers. Expedition slots add to the concurrent
expedition limit. The game generates effect help from the catalog.

**Save changes** writes the edited fields to
[`src/main/balance/upgrades.json`](../src/main/balance/upgrades.json).
The game and simulator read this file at build time. Rebuild with
`sbt fastOptJS` to play locally, or run the balance lab for a new pacing report.
The editor checks for unknown references and dependency cycles before saving.
**Restore defaults** resets the current upgrade to the catalog snapshot embedded
in the current editor build.
**Revert edits** resets unsaved changes to the last loaded or saved values.

In **Upgrades → selected upgrade → Bonuses**, **Scout travel time reduction**
applies to new reveal and search departures. Reductions add together up to 90%,
then existing crew size and outpost support adjust the time. **Collection trail
efficiency** adds percentage points to the 60% base rate up to 100%. It scales
both yield and supply use on safe trails. Scout Wayfinding and Trail Logistics
use these same effects. Active scouts keep their scheduled return, and trail
guide requirements and finite deposits continue to use their existing rules.

### Brood pacing research

**Queen laying time reduction** subtracts percentage points from the base
interval, down to 1% of its original duration, before chamber speed applies.
A cooldown already in progress keeps its scheduled end. **Brood Nurse care**
adds percentages to the baseline care contribution on future ticks. Existing
brood keeps accumulated care. Queen’s Rhythm and Nurse Training use these
entries in the stock catalog. Carry the corresponding entries forward when
rebuilding with a pre-change custom catalog.

### Population balance

In **Colony Workshop → Population**, select a caste. Ordinary brood exposes
egg, larval and pupal care time at one care unit per tick. Standard worker and
scout larvae also expose their total sugar and protein requirement. Small and
emergency brood remain food-free. Emergency brood keeps its fixed care profile.
Repletes and daughter queens expose their applicable adult settings. Royal brood
retains its separate staged-care mechanic.

New eggs snapshot their care times and larval food when laid. Old saves without
a snapshot keep the shipped care profile for brood already underway. New adults
sample their lifespan on maturation or promotion, including Colony Nutrition,
and existing cohorts keep their saved expiry. Adult upkeep uses the active
catalog each tick. Rebuild the game to apply changes. Workshop comparisons
apply each variant independently.

## Explore balance

In **Colony Workshop → Explore**, choose a ring and coordinate. Each site has
a base search time for one scout and a finite Knowledge budget split across its
three searches. Safe collection routes have separate finite deposits and base
trip times. The editor warns when the first ring yields less Knowledge than
the shipped research and outpost budget. Changes apply after rebuilding the
game, and Workshop comparisons run each variant with its own catalog.

Open **Explore → Scout missions** for the baseline reveal and search times,
whole sugar per scout and allowed crew range within 1–3. **Preview crews**
calculates the selected site's cost and duration for each allowed crew before
research and station effects. Leave a site's base search time blank to inherit
the default. Existing explicit overrides remain in force. New settings apply
at departure, so a mission already in flight keeps its return tick.

Open **Explore → Map layout** to select a placed or empty hex. Give a new
hex a stable ID, choose its coordinates and unlock gate, then add it to the
draft. Set **Discovery priority** and click **Update selected hex** to change an
existing site. Higher integers reveal first among unlocked, unexplored sites.
With priorities 3, 2, 1, 1, 1, 1 the first two sites are fixed and the last four
are shuffled per colony. Omitted priorities default to 1. The simulator uses
the same seed and selection rules as the game.

Existing collection routes can be moved between sites. The game retains
revealed hex IDs and the destination of a new reveal mission across layout edits.
Keep shipped IDs because missions and discoveries depend on them.

To add a reusable route, open **Explore → Map layout → Reusable collection
routes**, select **Create a route**, and fill in the cargo, deposit, crew,
supplies and optional discovery requirement. **Add route** also attaches it
to the selected hex. Select the saved route from another hex and choose
**Attach to this hex** to give it an independent deposit. Custom route and
hex IDs identify depleted deposits and in-flight hauls, so keep those IDs
stable when tuning a live colony. An in-flight haul keeps its reserved cargo.

Discovery thresholds, initial reveal time and raid balance remain engine-defined.
Existing saves preserve discovery counts,
Knowledge already awarded and cumulative deposit depletion. Changing a deposit
sets the new total, so a reduction below previously used stock leaves it empty.
Active missions keep their saved return time and reserved haul. An active search
awards its corresponding share of the edited Knowledge budget when it returns.
Active collection trails use the edited trip time for their ongoing rate.

## Compare a draft

Choose **Balanced colony**, **Growth first**, or **Exploration first** and
select **Compare draft** before saving. The Workshop uses the selected policy,
seed 42, and a four-hour simulated limit or first founding for both runs.
Results show the saved and draft balance IDs, milestone times, time without
sugar, and starvation deaths side by side. If the scenario or draft changes,
the previous result is marked out of date.

Each run uses an isolated simulator process and temporary inputs and checkpoints.
**Cancel comparison** stops the run. To compare the other catalog, open its editor.

### Research storage

**Storage capacity** supports Sugar, Protein, Water, Resin and Tunneling Space.
The amount is displayed in game units. Owned bonuses add to the capacity from
Colony Base, chambers and, for water, living repletes. The game rebuilds
those capacities from research ownership when loading a save. Founding
resets research ownership and its added capacity.

### Canonical upgrade catalog

The JSON file contains every upgrade's price, title, help, prerequisites and
reveal thresholds. The game and simulator load the same catalog by stable
upgrade ID. Saves keep ownership, so rebuilding after an edit applies the
new value to existing colonies. Cost values use the engine's fixed-point units.

The `bonuses` list can be omitted for upgrades with no catalog-driven effects.
Each production entry uses type `productionPercent`, a source
(`sugarCollectors`, `scrapsGatherers`, `aphidTenders`, or `dewGatherers`), and
a whole percentage from 1 to 100.
Production bonuses stack multiplicatively in stable upgrade declaration order,
then in list order within each upgrade, rounding down
to a fixed-point unit after each multiplier. Sugar bonuses apply to collectors
before inherited production and milestones. Protein bonuses apply to scraps
gatherers before storage limits. Aphid bonuses raise sugar output without
raising protein upkeep. Dew bonuses apply to the active region’s water rate. Other kinds of ongoing output and expedition
rewards retain their existing rules.

**Extra slots** adds together the owned bonuses for each target independently.
Colony slots add to base housing, chambers and outposts. Brood places add to
the base and Queen Chamber capacity used by the lay queue, alongside Nursery
care places. Royal Brood slots add to Royal Nursery capacity. The expedition
limit still receives one slot from each of the two shipped research entries.
The save retains upgrade ownership, and founding resets that ownership.

When adding an upgrade effect, define its typed payload and gameplay behavior,
then declare its fields, choices, defaults and bounds in `UpgradeTuning`.
The editor and catalog validator read that declaration, so supported
choice and integer fields require no effect-specific browser code.

### Chamber costs and capacities

Open **Chambers** in Colony Workshop to edit the construction catalog
in [chambers.json](../src/main/balance/chambers.json). The editor shows ordinary
game units. The file stores fixed-point amounts like the upgrade catalog.
Each resource's price is its base multiplied by the multiplier raised to
the current level (up to exponent 100), plus the per-level amount times that
level. An optional cap limits the result to its base plus its own per-level
amount. Level zero is the first purchase.

Rebuild the game or simulator to apply edits. The game recalculates prices
for existing queue entries when loading the colony.

Use **+ Add bonus** to choose a supported effect and **×** to remove it.
Any chamber can use the shared storage, slot, laying speed, and production
effects. Bonuses apply per purchased level and add across chamber types.
Starting housing, brood places, and storage come from Colony Base.
Protein Storage research adds 100 capacity and activates the protein bonuses
from purchased chamber levels.

Protein bonuses require Protein Storage. Extra aphid housing requires Aphid
Shelters. Waste storage becomes active when waste is unlocked. Knowledge
storage is unlimited by default and can be set in Colony Base. Chamber production
percentages add across chambers and apply after research bonuses. New laying
orders use the updated speed, and orders already laying keep their original timing.

The game and simulator use the same catalog. Version 8 saves store purchased
chamber levels and resource amounts. On load, capacity comes from the current
Colony Base, chambers, research, repletes and outposts. Version 7 saves migrate
Queen and Food Storage by subtracting their old starter level. Starting stock
is applied only at founding. Excess resources stay spendable and lower housing
limits block new commitments while existing animals remain. Existing waste
follows the waste system’s capacity rules.

## Where to edit

Paths below start at `src/main/scala/pt/rcmartins/antidle/`.

| Change | Definition |
| --- | --- |
| Map coordinates and discovery priority | Colony Workshop → Explore → Map layout |
| Site Search times, finite Knowledge, safe deposits and collection times | `src/main/balance/exploration.json` |
| Upgrade price, title/help or reveal prerequisites | Offline upgrade editor, with defaults in `game/balance/UpgradeBalance.scala` |
| Stable upgrade/save identity and display order | `model/UpgradesData.scala`; preserve existing `name` values |
| Collection discovery, duration, crew, costs or rewards | `game/ExplorationDestination.scala`, the destination's named arguments |
| Scout studies needed to find a discovery | `game/DiscoveryProgression.scala`, the discovery's `trips` |
| Expedition Supplies tiers/prices/reveal requirements | Offline upgrade editor, `ExpeditionSupplies1`–`3` |
| Expedition slots beyond the first | Workshop → Upgrades → Expedition Coordination I and II → Revealed sites and expedition slot bonus |
| Linear haul scaling, 5–50-worker bounds and step | `game/ExplorationProgression.scala` |
| Automatic trail efficiency and guide ratio | `game/PheromoneTrails.scala`; see [rate analysis](EXPLORATION.md#shared-paths-collection-automation) |
| Supplies/scout multipliers | `game/ExplorationProgression.scala` |

For example, to reveal Brood Care later, change its
`minimumRevealedSites` in `UpgradeBalance`, retaining `nursery = true` and
the Local Exploration prerequisite. To change Collect Resin's access, edit its
site studies or `requiredDiscovery` in the destination catalog. Its UI and departure validation
share `progressionUnlocked`; no second copy of that discovery check needs editing.
These are examples of tuning points, not recommended balance changes.

## What an unlock means

`UpgradeRequirements` describes when a colony **earns visibility**. Fields combine
with AND. Upgrade prerequisites require purchases, not merely visible research.
A discovery requires its survey count; revealing the hex alone does not find it.

Most visibility is earned history: `status.show` persists even if a prerequisite
later falls below its threshold. For example, losing a small worker doesn't hide
Standard Worker Development again. Purchased research remains visible in state.
Resource visibility is current-colony history: it latches through spending/losses
and resets on founding. Lifetime statistics and milestone bonuses persist.

`earlyResearch` retains the existing Nest/Upgrades-tab/known-Knowledge
alternative checks. Exploration research declares Local Exploration in its
ordinary `upgrades` prerequisites.

`UpgradeResearch.isVisible` owns those history and Knowledge rules.
`canPurchase` additionally checks that the upgrade isn't bought and that its
current price is affordable. `purchase` validates again, spends once and applies
normal reconciliation. UI buttons, actions and the balance runner use it. Keep
these distinctions when adding a requirement: don't accidentally relock earned
research or treat affordability as its reveal condition.

Collection visibility checks revealed/studied sites and discoveries. A visible route still requires available workers,
and scouts when a raid needs a guide,
supplies and a free expedition slot to depart. Sending scouts away doesn't hide
routes. Global access to the Explore tab is checked separately by the launch
engine. Preserve this visibility-versus-current-availability distinction.

## Numbers and effects

- Resources/counts generally use fixed-point `u = 10000`; five sugar is `5L * u`.
- Destination `sugarPerWorker` is **whole sugar per worker**. The worker count is
  already in `u`; do not multiply that field by `u` a second time.
- Durations use ticks, at five ticks/second. Prefer `seconds * TicksPerSecond`.
- Reveal/study counts are ordinary integers, not fixed-point resources. Knowledge is fixed-point.
- Discoveries use completed scout studies, not worker-trip counts.

Descriptions in the upgrade catalog describe effects; the implementation of
those effects stays with the relevant mechanic. Changing help text alone never
changes production. Follow these locations and update/derive any matching help
when changing an effect:

| Effect | Implementation |
| --- | --- |
| Collector base yield, diminishing returns, Foraging Techniques | `game/Constants.scala`, `game/Foraging.scala` |
| Mandibles and Brood Care speed | `game/ColonyDevelopment.scala`, `game/BroodProgression.scala` |
| Aphid output/upkeep and slots | `game/AphidHusbandry.scala` |
| Protein storage and chamber bonuses | `game/ChamberBonuses.scala` |
| Lifespan/Colony Nutrition | `game/PopulationAging.scala` |
| Covered Trails and Seed Processing | `game/OutpostProgression.scala` |
| Default Workers, Queen's Routine, construction queue | `game/DefaultWorkerAssignment.scala`, `game/AutomaticBrood.scala`, `game/Construction.scala` |

Upgrade metadata/prerequisites and map/collection definitions remain shared. Brood, chambers, research effects and outpost mechanics
aren't all moved into one global balance file. Keep shared values with their
mechanic and extract further tuning points when working on that mechanic.

## A safe iteration

1. Save a baseline with `python3 scripts/balance.py --out /tmp/balance-before`.
2. Change one cost, site threshold or prerequisite. Preserve save IDs and hidden advanced
   content. Keep displayed prices/requirements derived from the same definitions.
3. Run `sbt fullOptJS test balance/test` and the relevant browser smoke checks.
4. Run the same policies/seeds with a fresh build and
   `--baseline /tmp/balance-before/report.json`; avoid a stale `--skip-build`.
5. Check milestone deltas, decisions and resource/labor curves. Budget exhaustion
   or a policy wait isn't proof of a softlock. Import a nearby milestone save and
   play at normal speed, including less optimized choices.

See [Balance lab](../tools/balance/README.md) for CLI details. Ask players whether
goals were clear, choices meaningful and waits satisfying. The ≥80% enjoyment
aspiration needs real feedback; faster simulated progress alone isn't success.

### Colony Base

The **Colony Base** tab edits the starting stock, base storage and starting slot
counts in [colony-base.json](../src/main/balance/colony-base.json). The Workshop
shows resource quantities in game units. The file stores fixed-point amounts
and whole slot counts. Empty Knowledge storage means unlimited capacity.
Starting stock is granted at founding. Draft comparisons use the same catalog
as the game and include the Colony Base draft in their balance fingerprint.

The **Jobs** section of Colony Base edits Sugar Collector output and its
per-worker diminishing return, Water Collector output, and Aphid Tender sugar
output, protein consumption and staffing ratio. Rates are per second in the
Workshop and use increments of 0.0005 to represent a whole fixed-point unit per
tick. Setting the sugar penalty to zero makes base forage output linear.
Aphid starter stock and relocation batches remain ten aphids each. A new
tending ratio changes how many workers the currently housed aphids support.
The game, estimates, and draft comparison simulator use the same catalog.

### Custom research

In **Colony Workshop → Upgrades → Upgrade tree**, choose **+ New upgrade**.
Give the draft a stable ID beginning with `custom-`, then configure its costs,
requirements and benefits in the inspector. The initial benefit is protein
storage. You can also use the existing production and expedition slot effects.
Save and rebuild to use the new catalog in the game. To exercise it in the
terminal simulator, add its ID to the policy's upgrade order.

Display names can change without affecting purchases. Existing saves receive
new rows as unpurchased. If a custom ID is removed from the catalog, it no
longer grants benefits or appears in research, and saving drops the retired
purchase record. Preserve identifiers when editing live balance.
