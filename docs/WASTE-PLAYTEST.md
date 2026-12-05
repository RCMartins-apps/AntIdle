# Waste playtest

Run the deterministic comparison with `sbt 'testOnly *WastePlaytestSuite'`.
It advances the shipped brood and waste rules five ticks per simulated second.
Each case starts with a level-two Nursery, 100 waste, six standard larvae, 12
workers and enough food to keep feeding. The burst starts with larvae near the
end of feeding. The sustained and full-buffer cases replenish the six larvae
each tick to isolate upkeep under a steady feeding load.

| Scenario | Add one Waste Chamber | Staff one Waste Carrier |
| --- | --- | --- |
| Late brood burst, 180 seconds | All places usable immediately. The buffer ends at 112/250. | One place reopens after 6.8 seconds and all are available after 10.8 seconds. The buffer clears. |
| Sustained brood, 180 seconds | All places usable for 66.8 seconds. At the end, storage is full and two places are blocked. | One place reopens after 6.8 seconds and all are available after 13.4 seconds. The buffer clears. |

In a separate 60-second full-buffer run with continued feeding, neither
place reopened without intervention. One carrier reopened both places as in
the sustained case and left 10 waste after 60 seconds.

The first chamber costs 1,200 sugar and 750 tunneling space. It buys immediate
room for a burst and keeps workers available for other jobs. A carrier costs
one worker for as long as it is assigned. With six feeding larvae, the observed
production is 1.5 waste per second and one carrier clears 3 per second. Temporary
staffing can reopen the full buffer without a chamber purchase. Sustained
staffing prevents that load from filling storage again.

The prototype keeps the shipped rules and adds one conditional estimate in
Brood. When waste blocks a place and one more carrier can be assigned, the
meter shows the projected net waste rate with that worker. The estimate uses
the same feeding and carrying calculation as the simulation. The measured
times are simulated times, including when those ticks are advanced by Saved time.
