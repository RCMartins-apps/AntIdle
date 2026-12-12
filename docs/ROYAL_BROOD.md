# Royal Brood tuning

Open Population → Caste → Daughter queen → Royal Brood in Colony Workshop.
Adult upkeep and Royal Nursery slots are independent settings.

A nurse-second is one nurse working for one second. The engine stores care
in nurse-ticks. Each stage ends on a tick boundary, so unused work at a
transition does not carry into the next stage. Full staffing assumes one
slot with all its nurses and enough supplies. The total includes laying
and all three stages, excluding upkeep after maturity.

Saved queens keep their completed care units and pause state. On reload,
the new stage thresholds apply to those units, capped at the new total.
Past spending is neither charged again nor refunded. Remaining care uses
the new rates. For example, with 1,500 earned units and a new egg target
of 1,000, the larva starts with 500 units already complete.
