# Current verification

The maintained default suite for save version 8 is:

```sh
sbt fullOptJS test balance/test
python3 -m unittest discover -s tests -p 'balance*_test.py'
python3 tests/ci_changes_test.py
python3 -m unittest discover -s tests -p 'package_site_test.py'
python3 scripts/check.py browser colony-ui
python3 scripts/check.py browser map
python3 scripts/check.py browser prestige
python3 scripts/check.py browser offline
python3 -m playwright install webkit
python3 scripts/check.py browser webkit
```

Install browser dependencies from requirements-browser.txt and install Playwright
Chromium first. Both browser scripts start their own localhost server and use
isolated contexts. The CI gate covers research, task geometry, live disclosures,
map/scout launch, prestige and persistent resource visibility at 390/1280px. The
map gate checks 320/390/1280px, reveal/study costs and reservations, deterministic
Knowledge, selection stability, depletion, storage blocking and reload. It also
checks sequential standard supply purchases and the purchased-upgrade disclosure
(default collapse, live purchase/tick stability and reload persistence), plus trail
assignment in groups of five, per-route scout reservations, finite manual/automatic
coexistence, resource/scout pauses, site-local UI and saved assignments.

For a development bundle, `sbt fastOptJS` plus `python3 tests/map_browser_smoke.py`
works without ANTIDLE_PRODUCTION. Production checks must use a fresh fullOptJS.
Failure screenshots use ANTIDLE_ARTIFACTS, which CI uploads on failure.

To check generated balance-report controls and importable milestone saves:

```sh
python3 tests/balance_browser_smoke.py /tmp/balance-output
```

Run `python3 scripts/check.py browser --help` to list groups. The runner uses
the production bundle and prints the artifact directory on failure. Use
`--artifacts PATH` to change it. The individual smoke scripts also support
focused development checks where documented.

Shared fixtures and browser helpers live in `browser_helpers.py`. The
[historical scenario index](historical/) lists retired XP, carousel, and
old-save checks and points to their current coverage. For a focused check of
numeric Chamber descriptions after `fastOptJS`, run
`python3 tests/chamber_details_smoke.py`. Use `python3 tests/outpost_info_smoke.py`
to check that Outpost details stay open as the colony updates and expands.

Offline checks exercise real service workers in regular temporary profiles and
the actual deployment package, including multi-window updates and failed releases.
See [OFFLINE.md](../docs/OFFLINE.md).

The production CI browser gate checks brood-list egg/larva/pupa SVGs, caste and
legacy entries, and a live stage transition in the phone disclosure/desktop tooltip.

The map browser gate also covers aphid relocation: visible costs, reserved housing,
saving an in-flight group and receiving it without regenerating insects or Knowledge.

The same gate checks territory guard research and its live claim preview. It
also checks that the next-round assignment survives reload and takes effect
only when the current contest ends.

Build-version checks compare the compiled commit link with the checkout and confirm
Settings/footer agreement and reload stability. The offline gate also checks that
the label remains available offline and unchanged while a new release waits.

`prestige_smoke.py` is now a maintained gate (its historical XP/trail scenario was
replaced). It checks the staged founding transaction and second-ring research at
320/390/1280px. Run after fastOptJS, or with ANTIDLE_PRODUCTION=1 after fullOptJS.
The PR workflow runs it in a separate five-minute step.


The production CI gate also checks milestone research through actual expedition
returns and worker maturation, purchases all three upgrades, and checks the scout
duration preview at 390/1280px. Engine coverage is in MilestoneResearchSuite.

Permanent milestone checks also earn a resource tier through live production,
verify its ×1.01 multiplier, preserve an open goal across ticks, and reload lower
holdings/current-run totals without losing lifetime progress or saved peaks.
ColonyMilestonesSuite covers exact compounding, fixed costs, overflow, forecasts,
finite-haul refunds, automation, prestige and legacy peak-field defaults.

After fastOptJS, `python3 tests/polish_visual_smoke.py` checks compact resource
values, digit alignment, control sizing, settings and queue empty state at
390/1280px. NumberPresentationSuite covers boundaries, signs and tiny values.

After fastOptJS, `python3 tests/polish_log_smoke.py` checks category filters, timestamps,
routine grouping and inline report expansion at 320/390/1280px. EventLogSuite
covers bounded retention, routine floods and old string-save compatibility.

After fastOptJS, `python3 tests/polish_memory_smoke.py` checks disclosure/map
restoration, new-colony fallback and invalid preference keys at 390/1280px.

After fastOptJS, `python3 tests/polish_map_smoke.py` checks active map study
progress, hidden site labels and mission completion at 390/1280px.

UI polish checks: after `sbt fastOptJS`, run
`python3 tests/polish_status_smoke.py` for shared activity states and real blockers
at phone/desktop widths. ActivityStatusSuite covers state classes and missing
construction materials. These checks use the development bundle.

Founding visibility regression: CI browser checks compare every visible resource
row with the fresh-game panel immediately after founding and after reload, and
repair an old untouched founding save without changing lifetime totals. The
prestige gate checks both introductory foundings at 320/390/1280px. Engine
ResourceVisibilitySuite covers all resource/caste flags, within-run retention,
permanent milestones and preserving active-run discovery history.

Mobile navigation: `python3 tests/mobile_navigation_smoke.py` checks 320/390px
bottom destinations, hidden unlocks, grouped screens, scroll restoration and
resizing to desktop. `select_tab` in browser_smoke navigates via visible controls
on both layouts; maintained production gates use it as well.

`python3 tests/mobile_resources_smoke.py` checks compact resource amounts, hidden
optional resources, full-capacity styling, depletion warnings, disclosure memory
and desktop resizing at 320/390px. Use `ANTIDLE_PRODUCTION=1` for both mobile
checks against fullOptJS. Resource-detail regressions explicitly expand the panel
through `expand_resources`; the compact-resource test verifies the default view.

`python3 tests/blocked_actions_smoke.py` uses the production bundle at
320/390/1280px to verify visible housing, scout/busy, queue, storage-capacity and
resource-shortage feedback. It also checks foodless egg orders and unfunded
chamber queueing remain enabled and action reasons are accessible descriptions.

The mobile-resource regression also checks the relocated catch-up control at
320/390/1280px: no decorative top header, no overlap, independence from resource
collapse, accelerated simulated ticks, and disappearance when stored time is empty.

`ANTIDLE_PRODUCTION=1 python3 tests/brood_layout_smoke.py` checks scoped feeding
help, independent Brood options, and always-visible Raise buttons with stable
positions through empty/large worker-and-scout queues, full brood, food pauses,
cancellation and live ticks at 320/390/1280px. It also checks that the
post-Nursery priority control fits, shifts live care and persists with the save.

The resource regression repeatedly switches source timing between absent, full,
full-countdown and depletion states, including changing number widths. It verifies
unchanged panel/cell geometry in collapsed and expanded phone views and desktop
rows, plus warning colors and complete accessible estimate labels.

Resource timing geometry checks also use a wider Linux numeric font to reproduce
PR #89's bold-value wrap at 320px, and assert every compact value stays on one
line and fits its cell without clipping. The mobile-resource launcher honors
CHROMIUM_PATH; GitHub Actions uses the pinned Playwright browser by default.

`python3 tests/task_controls_smoke.py` checks the production task UI at
320/390/1280px: persistent worker card folding and totals, a right-aligned
nonzero idle count, inline resource rates, aligned controls, mobile batch
assignment, and stable row geometry as buttons become blocked.

Brood disclosure tests block native toggle events and keep the browser clock
paused while asserting saved closed/open preferences and reload behavior. The
open-attribute observer must persist state without timer advances or retries.

Mobile navigation checks cover bottom sub-tab placement above the main bar,
fully unlocked Explore labels, primary Settings/Escape, restoring the previous
sub-tab and scroll, Milestones fallback before Lineage, and desktop resizing.

Exploration map and prestige regressions verify regular hex proportions, board
containment, 44px targets and two coincident edge endpoints for every axial
neighbor pair in the first and expanded rings at 320/390/1280px.

Map checks also verify that pointer selection uses a blue polygon border without
an inset shadow, and keyboard focus uses a distinct dashed polygon outline.

PR preview isolation: after `sbt fullOptJS`, run
`python3 tests/preview_browser_smoke.py`. It packages production plus two preview
subpaths on one origin, verifies the production worker bypass, canonical preview
URLs, saved-colony restoration, unchanged production/other-PR saves and isolated
UI preferences. See [preview lifecycle](../docs/CI-WORKFLOW.md#playable-pull-request-previews).

Brood layout checks cover worker/scout order counts with matching icons and
accessible labels, same-line spacing, founding visibility and stable controls.

Raise-egg badge checks verify queue, developing brood and adult counts, immediate
manual order feedback, cancellation, and founding small-worker counts.

Caste-icon regressions in task/brood checks verify the marked small-worker SVG,
unmarked standard heading, colony/Nest navigation consistency and icon changes
after Standard Worker Development, without changing control names or layout.

Nest navigation checks cover Brood/Jobs/Chambers icons, no standalone Jobs
primary button, remembered Jobs return, arrow keys within visible sub-tabs,
phone fit/desktop resize and live idle-worker counts after assignment.

Mobile resource checks require compact chips and detailed rows to be mutually
exclusive while preserving header/catch-up controls, saved expansion and timing
layout stability. Hidden summary data is not used as a disclosure description.

Resource navigation checks verify collapse on primary/sub-tab changes, keeping
expansion on active-tab clicks, saved closed state and unaffected desktop detail
visibility. UI flows explicitly expand resources before inspecting detailed rows.

Purchased mobile navigation checks require the list to open directly with no
visible disclosure heading; map purchase-history checks retain persistence and
verify desktop disclosure behavior.

Purchased help checks assert full-row description width and unchanged title/info
button geometry when toggled, including long upgrade names on narrow phones.

## Offline upgrade editor

Run `sbt balance/fastOptJS` and `python3 tests/upgrade_editor_browser_smoke.py`.
The browser test runs against a temporary balance file. It checks the top-down
tree, resource icons, edits to prices and prerequisite fields, dependency cycle
feedback, save/reload, conflicting saves and phone layout. Pass an output
directory to capture screenshots.
