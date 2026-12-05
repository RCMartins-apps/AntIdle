# Handoff

## 2026-11-28

Available upgrades use the Build Queue's net income and wait calculation.
Forecasts appear for positive waits at current production rates. The empty
state is centered and research goals and purchased history remain available.

Verified Scala formatting, the production build, and live forecast changes
at 390px and 1280px. Manual preview approval is pending.

See [issue #187](https://github.com/RCMartins-apps/AntIdle/issues/187).

Brood removes its outer divider lines and block spacing. A single aging
forecast uses caste icons with accessible names. Positive upcoming losses
use bold red counts. The five-minute window, active-aging gate, home
scope, and Brood options disclosure still apply.

Verified Scala formatting, the development build, and Brood layout at
320px, 390px, and 1280px, including neutral zero counts, highlighted
upcoming losses, and removal of the outer spacing and rules.

See [issue #186](https://github.com/RCMartins-apps/AntIdle/issues/186).

Run live tick accounting on the browser monotonic clock. On reload, clamp backward wall-clock elapsed time to zero and retain the existing cap on forward elapsed time. Preserve partial ticks in the saved wall-time anchor.

Verified the clock model and deterministic balance suites, along with browser coverage for live clock shifts, backward and forward reload, and existing autosave behavior.

See [issue #175](https://github.com/RCMartins-apps/AntIdle/issues/175).

Settings resets saved disclosures, resource expansion and the selected map site in the active browser namespace. It applies defaults immediately and clears only UI preference keys.

Verified the Scala.js builds, mobile navigation at 320px and 390px, and packaged PR preview isolation for colony, backup, playtest and other preference namespaces.

See [issue #172](https://github.com/RCMartins-apps/AntIdle/issues/172).

## 2026-11-28

The installed app can check for a deployed release from the footer. A staged
release can be applied after saving the active colony and closing other game
windows. The game stays open if saving or installing fails.

The production build, packaging tests, and offline browser tests at 390px and
1280px passed before syncing the interface preference reset from main. The
browser tests covered offline installation, save failure, and multiple windows.

## 2026-12-05 · Colony Base checkpoint

Issue #254 is in progress on `feat/ready-254`. The catalog defines founding
stock and initial storage and slots. Workshop edits use the shared save review,
history and draft recovery. Simulator comparisons include the base catalog.
Sixteen focused Scala tests, the simulator build and a mobile Workshop
save/reload check passed.

The next step is a versioned save migration. Translate the old Queen and Food
Storage starter levels to purchased levels while preserving the prices of the
next purchases. Recompute capacities from the editable base, purchased levels,
research, repletes and outposts. Keep stock, occupants and queued construction
when a new capacity is below the amount already held. The checkpoint still uses
the existing save format and starter levels. Validate repeated loading of both
formats before opening a PR.
