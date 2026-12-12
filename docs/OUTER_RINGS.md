# Seeded outer rings

In Colony Workshop open Explore → Map layout → Generation rules. Add a ring
from 2 through 20. The configured seed applies to all new colonies using this
catalog. Remove all rules for the authored layout alone.

Each required resource gets a free tile first. Remaining sites draw from
the relative weights, where zero excludes a resource. Knowledge and finite
deposits sample inclusive whole-unit ranges. Preview seed runs the same
Scala generator as the game and balance runner. Coordinates already in the
authored map are unavailable. Generated tiles require Beyond the Woodland,
never provide unique discoveries, and each has a separate collection route.

Saves keep sampled coordinates, resources and quantities. A new seed,
different weights or removing generation will not reroll an existing colony.
Older saves retain their authored map. Founding creates a fresh layout.
If an author later occupies a saved coordinate, its generated tile moves to the nearest vacant outer coordinate while retaining its ID, contents and active destinations.
