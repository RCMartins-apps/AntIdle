# Historical browser scenarios

These scripts record older releases and are excluded from the maintained browser
runner. The original responsive suite expects version 6 saves, the expedition
progression suite expects exploration XP, and the exploration and mobile
exploration suites expect the old destination chooser and carousel. The current
map and production UI groups cover the replacement flows.

## Feature-specific scenarios retired from the active suite

| Historical checks | Current coverage |
| --- | --- |
| Water, staffing, discovery, discovery badges, territory and raid destination cards | `map_browser_smoke.py` covers the current map, crews, storage limits and territory controls. `WaterStatisticsSuite`, `DiscoverySuite`, `TerritorySuite` and `RaidSuite` cover retained rules. |
| Royal Nursery and colony XP gates | `RoyalNurserySuite`, `ChamberCapacitySuite`, `brood_layout_smoke.py` and the current chamber details smoke cover construction, capacity, and brood. |
| Knowledge v6 restoration and passive XP trips | `KnowledgeEconomySuite`, `ExplorationSuite`, and the current map smoke cover finite Knowledge and save compatibility. |
| Compact and concise UI, UI polish, old colony management and foraging gates | The current production UI, blocked-actions, task-controls and mobile resource suites cover the current surfaces. Engine rules are covered by `ForagingSuite`, `ConstructionWaitSuite` and `ActionBlockersSuite`. |
| Default workers, lifecycle, repletes, outpost and Protein Storage legacy fixtures | `DefaultWorkersSuite`, `ColonyLifecycleSuite`, `RepleteSuite`, `OutpostSuite`, `OutpostProgressionSuite` and `ChamberCapacitySuite` exercise the current rules. The historical files retain the old browser assertions for reference. |

The old carousel selector lives here with its archived callers. These files
expect historical game revisions and are outside the current runner.
