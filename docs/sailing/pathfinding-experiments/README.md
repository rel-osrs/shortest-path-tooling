# Sailing pathfinding experiments

Goal: every sailing search under 1 second, with straighter routes, in as little code as possible, keeping the
plugin's exact A\* tile search. This folder holds what was measured on the way and the harness that measured it. The
plugin change is on `shortest-path` branch `ccr-cf883d95-l6xae4` (an unreachability proof + a turn cost).

All numbers: the `sailing-routes` suite's 9 routes × 4 boats (none, raft, skiff, sloop) × 2 speeds (1.5, 3.0) = 72
searches (60 reachable, 12 not), on a 4-core container, median of 3–5 runs after warm-up. Searches are single-threaded.
Run-to-run noise is about ±5%, so only differences bigger than that are called out. The container's speed also drifts by
10–15% over hours, so before/after figures come from runs alternated back to back.

## Why searches were slow

The collision map has 7M open tiles on plane 0, and walkable land counts as open: the sea is four separate open areas
(2.46M, 1.0M, 313k and 249k tiles) cut off from land by the blocked coast strip. A target on land, or in water too
narrow for the hull, can't be reached, and the search found that out by flooding the whole sea: 4M queued tiles,
5 seconds (the cutoff). Reachable searches were never the problem: the worst took 290 ms.

Searching *back* from the target settles it cheaply: the mainland's walkable land is 274k tiles (25 ms to flood), and
from inside the Elid Delta a skiff or sloop can reach the target from only 35–352 tiles.

## Path smoothing

Same 60 reachable routes. Legs are runs of one heading; zigzags are A-B-A heading runs; 1-move legs are legs one move
long (jitter).

### Removing features of the straightening pass (`SailingCourse`, ~3.5k tokens)

| setting | legs | zigzags | 1-move | tiles | time, all 60 |
|---|---|---|---|---|---|
| no smoothing | 871 | 238 | 176 | 27442 | 0 |
| full pass | 813 | 198 | 145 | 27459 | 99 ms |
| reorder moves only | 828 | 200 | 154 | 27442 | 7 ms |
| exact 1–2 heading legs only | 813 | 198 | 145 | 27459 | 97 ms |
| 1 pass (not 3) | 814 | 199 | 146 | 27459 | 63 ms |
| no turn penalty | 829 | 201 | 155 | 27442 | 98 ms |
| turn penalty 2 ticks (not 0.5) | 788 | 189 | 141 | 27573 | 102 ms |
| lookahead 16 / 40 (not 160) | 832 / 818 | 210 / 205 | 152 / 147 | | |
| 1 attempt (not 4) | 811 | 195 | 146 | 27458 | 100 ms |
| legs ≤ 45° apart | 815 | 197 | 146 | 27454 | 66 ms |
| no miss limit | 813 | 198 | 145 | 27459 | 289 ms |
| swap neighbouring moves (alternative) | 868 | 236 | 173 | 27442 | 0.4 ms |
| swap, then full pass | 809 | 192 | 140 | 27457 | 93 ms |

Reordering is redundant (the exact-heading legs include every regrouping); passes, attempts and lookahead beyond 40
barely matter; the turn penalty does.

### Charging for turns in the search instead

| search turn cost | then smoothed | legs | zigzags | 1-move | tiles | search total |
|---|---|---|---|---|---|---|
| a thousandth of a tile (before) | no | 871 | 238 | 176 | 27442 | 3389 ms |
| 0.75 tile per heading change | no | 775 | 200 | 122 | 27482 | 3464 ms |
| **1.5 tiles per heading change** | **no** | **698** | **169** | **78** | **27559** | **3355 ms** |
| 1.5 tiles per heading change | yes | 674 | 149 | 74 | 27561 | 3841 ms |
| 3 tiles per heading change | no | 610 | 122 | 44 | 27768 | 3776 ms |
| 0.5 tile per 22.5° turned | no | 779 | 209 | 118 | 27468 | 3471 ms |

A turn cost in the search beats the whole pass for one constant: 1.5 tiles per heading change gives 20% fewer legs and
56% fewer one-move jogs for 0.4% more distance, at the same search time. The search keeps one cost per tile rather than
per tile and heading, so with a real turn cost it is no longer exactly optimal; the 0.4% is that, and buys the
straighter route. Chosen; the straightening pass is gone.

## Overstating the estimate

With the turn cost in, weighting the search's straight-line estimate makes it head for the target rather than widen:

| estimate weight, turn cost | reachable total | worst | legs | zigzags | 1-move | tiles |
|---|---|---|---|---|---|---|
| 1.0, 1.5 tiles | 2.9–3.1 s | 229 ms | 698 | 169 | 78 | 27559 |
| 1.05, 1.5 tiles | 2.5–2.7 s | 181 ms | 727 | | | 27569 |
| 1.1, 1.5 tiles | 2.0 s | 150 ms | 762 | | | 27626 |
| **1.05, 2 tiles** | **2.45 s** | **182 ms** | **679** | **158** | **66** | **27629** |
| 1.1, 2.5 tiles | 2.2–2.3 s | 163 ms | 676 | 136 | 51 | 27737 |

A weight alone buys speed with legs (a greedier search hugs the first coast it meets); raising the turn cost with it
wins them back. Chosen: 1.05 and 2 tiles, 14% quicker and smoother than the turn cost alone for 0.25% further.

## Final plugin change

| | before | after |
|---|---|---|
| worst unreachable search | 5.1 s | 218 ms |
| unreachable searches, total (12) | 44.5 s | 1.8 s |
| worst reachable search | 185–233 ms | 177–187 ms |
| reachable searches, total (60) | 2.75–2.92 s | 2.37–2.49 s (−15%) |
| legs / zigzags / 1-move legs | 871 / 238 / 176 | 679 / 158 / 66 |
| distance sailed | 27442 | 27629 (+0.7%) |

Reachable times are three alternated rounds. An earlier version of this table gave 3.47 s → 2.45 s: the two were
measured hours apart, and the gain is about 15%, not 30%.

~2.7k tokens net (about 290 lines added including tests): `SailingReach` (new), a turn cost, a weighted estimate, and four
measured speed-ups (per-heading hull shape slots instead of boxed `ConcurrentHashMap` keys, skipping targets out of the
hull's reach before its shape, sorted goal arrays instead of a `HashSet`, and reading each tile's flags once when
building blocked-tile bitmaps).

## Against mpickering/sailing-transports

That branch (at `a5c64b23`) folds sailing into the A\* router. A boat at sea sails to a target at sea by a direct link
(`SailingSeaEnds`):
- a check that the start's and target's bodies of water connect (precomputed per boat kind into the collision map);
- a distance field (`SeaField`) grown out from the target;
- a hull search (`SailingSolver`) towards the target, with the field as its estimate.

Moves cost ticks, and turning is free. `harness/sailing-transports/` runs that link outside the router, the way
`refineTarget` steps it, on the same routes. It covers only raft, skiff and sloop (that model needs a hull), with every
part fitted. The branch's own (newer) collision map is used, and every figure comes from three rounds alternated with
the two above.

| 42 routes all four reach | original | this branch | sailing-transports | its solver alone, straight-line estimate |
|---|---|---|---|---|
| total | 1.79–1.88 s | 1.44–1.50 s | 4.30–4.82 s | 1.44–2.12 s |
| worst | 183–233 ms | 159–185 ms | 406–472 ms | 145–292 ms |
| growing the distance field | | | 2.85–2.89 s | |
| nodes | 2.65M | 2.31M | 1.70M | 1.75M |
| legs / zigzags / 1-move legs | 587 / 154 / 120 | 455 / 106 / 42 | 1580 / 661 / 788 | 1562 / 679 / 742 |
| tiles sailed | 18096 | 18234 | 18427 | 18439 |

- **The distance field costs more than it saves on these routes.** It is about 60% of the time, and it hardly cuts the
  nodes: 1.70M against 1.75M for the straight line, and more than the straight line on three of the eight routes. Its
  step costs are set low enough that no move is overestimated, which makes it weaker than the straight line in open
  water. It can pay back when the straight line crosses a lot of land, or when one field serves many links in a query.
- **A coarse grid does the field's job for a few milliseconds.** The branch already keeps 8×8-tile grids of each hull's
  water (`SeaGrid`, made once per boat kind in about 260 ms). It uses them only for a mooring link's first bound. As the
  hull search's estimate instead (the more of that bound and the straight line), on the same routes in two alternated
  rounds:

  | estimate | total | worst | nodes | making it |
  |---|---|---|---|---|
  | straight line | 1.5–1.9 s | 132–303 ms | 1.80M | |
  | distance field | 5.1–5.6 s | 457–557 ms | 1.75M | 3.1–3.4 s |
  | coarse grid or straight line | 1.79–1.83 s | 152–178 ms | 1.70M | 0.11 s (2.5 ms a query) |

  Every route costs the same ticks under all three. The grid's bound at the start is as tight as the field's:
  - Port Sarim to Catherby: 316 against 290, of 340 real;
  - Ardougne to Port Tyras: 652 against 628, of 714;
  - Musa Point to Corsair Cove: 376 against 434, of 448.

  It is tighter where it sees channels too narrow for the hull, which the field takes as open. A sharper estimate
  barely cuts these searches, though: they cost about the same with the straight line.
- **On full trips the distance field guides well but costs as much to build as it saves.** `TripBench` replays how
  the router meets the branch's target links:
  - each link is offered at the walk to its mooring plus its bound;
  - the cheapest entry is taken, and its bound is raised until the leg is sailed;
  - the route ends when a sailed leg is the cheapest entry.

  The set is 360 trips, 348 with a route:
  - starts: 5 towns, walking only (each reaches 7 moorings), and a "teleport anywhere" start that reaches all 60
    moorings for nothing;
  - targets: 6 sea targets, plus 4 open-sea tiles at least 80 tiles from any berth;
  - each of raft, skiff and sloop at 2 tiles a tick;
  - two fleets: one boat docked at Port Sarim, boarded there or at the 16 shipwrights, and a boat at every mooring.

  Each guide was timed in three rounds, alternated per trip. Every trip costs the same under all three.

  | 348 trips | total | worst | of which growing the field | legs sailed | nodes |
  |---|---|---|---|---|---|
  | distance field (the branch) | 80.8 s | 927 ms | 49.1 s | 368 | 36.8M |
  | coarse grid or straight line | 80.8 s | 1728 ms | | 465 | 87.9M |
  | straight line | 70.3 s | 1590 ms | | 523 | 91.4M |

  Here, unlike from open water, the field is a much better guide: legs set out from cast-off tiles in harbours, where
  the straight line points into land, and the field cuts the nodes 2.4×. On the 80 trips where it rules out a leg
  without sailing it, it is fastest: 24.2 s against 30.9 s for the grid and 27.7 s for the straight line. It also halves
  the worst trips, such as Lumbridge to open sea at 1580,2107 by skiff: 778 ms against 1.6–1.7 s.

  Growing it takes 61% of its time, though, so overall it ties the grid and is 15% slower than the straight line. With
  one boat and shipwrights it is 35% slower than the straight line, and it ties with a boat at every mooring. The
  8×8-tile grid is too coarse to guide a leg out of a harbour: its nodes are close to the straight line's. It earns
  its place only as the first bound.
- **Free turns make jagged routes.** At 1.5 tiles a tick, the 21 routes have 1225 legs against this branch's 242. At 3
  tiles a tick (longer moves) the gap is smaller: 355 against 213.
- **Unreachable targets.** The water bodies rule out 10 of its 12 in under 4 ms. These include a raft from Ardougne to
  Port Tyras: that route crosses fetid and crystal-flecked water, which a raft can't take the parts for, and this branch
  and the original sail it anyway because they don't model restricted water. The exception is a skiff into the Elid Delta:
  - The layer puts the target's tiles in the skiff's open-sea body, linked to the start's.
  - No skiff search arrives, at any speed from 0.5 to 8 tiles a tick, and a skiff set out from the target expands only
    200–400 nodes before its search runs dry.
  - So the search floods 2.4M nodes, 1.45–2.23 s, before it gives up. This branch takes 0.12–0.17 s for those searches.
- Its `BoatHull` still looks shapes up by boxed `Long` keys in a `ConcurrentHashMap`, which the per-heading slots here
  replaced.

## Straightening sailing-transports' routes

Its search costs a move its ticks and nothing for turning, and ticks are whole numbers, so many routes tie. Which one
wins is arbitrary, and it zigzags. `harness/sailing-transports/patch_turns.py` adds a turn charge to a local copy of
its search, for measuring only:
- costs are scaled by K (ticks × K), and each change of heading adds P;
- the solver still takes and reports ticks;
- with K = 1024 and P = 1 a turn only breaks ties: no route's ticks change.

This is the same 42 at-sea routes (raft, skiff and sloop at 1.5 and 3 tiles a tick) on its real direct-link search
(bodies check, distance field, hull search), in two alternated rounds:

| turn charge | legs | zigzags | 1-move legs | ticks | tiles | time | worst |
|---|---|---|---|---|---|---|---|
| none (the branch) | 1580 | 661 | 788 | 8954 | 18427 | 4.88–5.19 s | 486–590 ms |
| **tie-break only** | **533** | **126** | **93** | **8954** | **18431** | **5.26–5.33 s** | **494–545 ms** |
| ¼ tick a turn | 532 | 119 | 90 | 8955 | 18436 | 5.31–5.39 s | 568–570 ms |
| ½ tick a turn | 484 | 112 | 68 | 8975 | 18508 | 5.12–5.29 s | 461–517 ms |
| 1 tick a turn | 420 | 81 | 36 | 9009 | 18578 | 5.55–5.73 s | 495–563 ms |
| 2 ticks a turn | 368 | 51 | 11 | 9076 | 18735 | 5.00–6.24 s | 508–563 ms |

The tie-break alone gives:
- a third of the legs, and an eighth of the one-move jogs (at 1.5 tiles a tick, 1225 legs become 278);
- exactly the same ticks on all 42 routes;
- 35% more nodes and 3–8% more time, with every route still under 0.6 s.

Because no time changes, the branch's model ("turning is free") and its transport times stay as they are. A charge
of a tick a turn straightens further for 0.6% more ticks. That makes turning cost time in the model, so its legs
would have to be timed again.

`sailing-transports-tie-break.patch` implements it on the branch (at `a5c64b23`), with a test and a line in its
design doc. Its four files change by 45 lines added and 16 removed:
- `SailingSearch` counts costs in 1024ths of a tick and charges one unit a turn;
- `SailingSolver` takes and gives ticks as before.

Checked against the patched branch:
- its `SailingSolverTest` passes, with a stand-in for `TestWorldData`; the new test fails without the patch, where
  that leg turns 20 times;
- 230 legs from `transports/sailing_*.tsv`, re-sailed at every speed they were timed at, take exactly the table's
  ticks;
- the 42 routes above give the tie-break row exactly.

Its Gradle build and full test suite were not run here: the build can't reach `repo.runelite.net`.

What the tie-break costs elsewhere, on the patched branch against the branch, with the same routes and ticks either
way:

| search | branch | with the tie-break | nodes |
|---|---|---|---|
| a mooring-to-mooring leg, as drawn and as `sailingData` times it (88 legs, two runs) | 22.4–25.5 s | 29.6–31.3 s (+23–32%) | |
| full trips from Lumbridge (58, `TripBench`, its distance field, median of 3) | 17.2 s, worst 1013 ms | 18.8 s, worst 1321 ms | +27% |

![Port Sarim to Catherby, skiff at 1.5 tiles a tick: the branch (80 legs) and with the tie-break (17), both 340 ticks](sailing-transports-tie-break.png)

## Can a drawn route be sailed as drawn?

`../mechanics.md` describes how a boat really moves:
- every tick on a heading moves the same quarter-tile step;
- the boat turns one heading a tick, moving along each heading in between, and so usually changes sub-tile;
- the game checks the hull at the boat's sub-tile.

The branch's moves agree with the first rule. Its search, though, turns at once ("turning is free") and keeps the boat
on one spot in its tile.

`harness/sailing-transports/ReplayCheck.java` sails each drawn route by the game's rules:
- the player sets each new heading on the tick the route turns;
- the boat turns the shorter way;
- it starts on its tile's centre, already at speed.

For every tick, it measures how far the boat is from the drawn line, and checks the branch's hull at the boat's real
sub-tile. The same 42 routes:

| drawn by | routes a tile or more off the line | worst | routes whose hull meets a blocked tile, sailed for real | the same, following the drawn route exactly |
|---|---|---|---|---|
| the branch | 38 | 9.25 tiles | 34 | 0 |
| the branch with the tie-break | 30 | 9.25 tiles | 31 | 0 |

Each straight run points the right way. Each turn, though, leaves the boat shifted sideways for the rest of the
leg, by up to several tiles at 3 tiles a tick, and the shifts add up. Followed exactly, no route meets a blocked tile;
sailed with the game's turns, three in four do. Fewer turns help, but the route can only be drawn as the boat sails
it if the search moves the boat as the game does: a heading and a sub-tile in its state, and at most one heading of
turn a tick. The turning rule beyond two headings and the hull on diagonal headings are still unconfirmed
(`../mechanics.md`).

## Reproducing

The plugin's Gradle build needs `repo.runelite.net`; the harness doesn't. It copies the sailing search with stubs for
the client and `PathfinderConfig` (`build_shim.py`) and compiles it with `javac`.

```
DEPS=<deps> ./harness/run.sh <shortest-path> PortedTests        # the plugin's sailing tests, ported
DEPS=<deps> ./harness/run.sh <shortest-path> Bench out.json 2 5 # time, nodes, legs per route (-DreachableOnly=true)
DEPS=<deps> OVERLAY=smoothing-tree EXTRA=harness/ablation KNOBS=1 ./harness/run.sh <shortest-path> Ablation
DEPS=<deps> OVERLAY=smoothing-tree EXTRA=harness/ablation KNOBS=1 ./harness/run.sh <shortest-path> TurnCost
DEPS=<deps> ./harness/sailing-transports/run.sh <sailing-transports checkout> out.json 2 5   # JAVA_OPTS=-Dmode=line|grid
DEPS=<deps> MAIN=TripBench ./harness/sailing-transports/run.sh <sailing-transports checkout> trips.json 1 3
DEPS=<deps> TURNS=1 JAVA_OPTS="-DturnScale=1024 -DturnPenalty=1" ./harness/sailing-transports/run.sh <sailing-transports checkout> T-1-1.json 1 3
```

`<deps>` needs lombok, jsr305, jetbrains annotations, gson and slf4j jars, and `runelite-api/` (the
`runelite-api/src/main/java` folder of a `runelite/runelite` checkout). `smoothing-tree/` is the sailing package as it
was when the straightening pass was measured: it still has `SailingCourse`.
