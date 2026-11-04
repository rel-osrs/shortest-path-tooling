# Sailing pathfinding experiments

Goal: every sailing search under 1 second, with straighter routes, in as little code as possible. This folder holds
the variants built to get there, how they compare, and the harness that measured them. The plugin change that came
out of it is on `shortest-path` branch `ccr-cf883d95-l6xae4` (normal A\* + an unreachability proof + a turn cost).

All numbers: the `sailing-routes` suite's 9 routes × 4 boats (none, raft, skiff, sloop) × 2 speeds (1.5, 3.0) = 72
searches (60 reachable, 12 not), on a 4-core container, median of 3–5 runs after warm-up. Searches are single-threaded.
Run-to-run noise is about ±5%, so only differences bigger than that are called out.

## Why searches were slow

The collision map has 7M open tiles on plane 0, and walkable land counts as open: the sea is four separate open areas
(2.46M, 1.0M, 313k and 249k tiles) cut off from land by the blocked coast strip. A target on land, or in water too
narrow for the hull, can't be reached, and the search found that out by flooding the whole sea: 4M queued tiles,
5 seconds (the cutoff). Reachable searches were never the problem: the worst took 290 ms.

Searching *back* from the target settles it cheaply: the mainland's walkable land is 274k tiles (25 ms to flood), and
from inside the Elid Delta a skiff or sloop can reach the target from only 35–352 tiles.

## The four versions

| | how it searches | built from | cache |
|---|---|---|---|
| **A\*** | the plugin's exact tile search (16 boat moves, hull swept per move), plus `SailingReach` | nothing | none |
| **grid *S*** ("1/4 search space") | A\* over waypoints every *S* tiles with Best Path's 16 links, then the exact search kept to a band round that route | free-tile map | free-tile map |
| **hpa1** (HPA\*) | clusters of 32×32 tiles, entrances on their borders, A\* over entrances, then the exact search kept to the clusters on that route | free-tile map | clusters |
| **hpa4** (both) | the same HPA\*, but clusters of 8×8 waypoints of the *S*=4 grid | free-tile map | clusters |

*S*=2 is a quarter of the tiles; Best Path's own spacing is 8 (a quarter of the waypoints of spacing 4), so 2, 4 and 8
were all tried. The free-tile map treats the boat as a disk: radius 1 (raft, skiff, no hull) or 2 (sloop) tiles clear,
from the hull's blocked-tile bitmaps. Every guided version falls back to plain A\* when its corridor doesn't lead to the
target, so all of them stay exact (whole boat moves, hull checked), and all of them use `SailingReach`.

### Results

| version | reachable total | worst reachable | worst unreachable | worst, cold cache | longer | code added |
|---|---|---|---|---|---|---|
| **A\*** | 3291 ms | 246 ms | 275 ms | 269 ms | – | 0 |
| grid2 | 3317 ms | 205 ms | 671 ms | 787 ms | +0.06% | ~2.5k tokens |
| grid4 | 1887 ms | 127 ms | 601 ms | 692 ms | +0.01% | ~2.5k tokens |
| grid8 | 2159 ms | 163 ms | 477 ms | 689 ms | 0% | ~2.5k tokens |
| hpa1 | **1430 ms** | **106 ms** | 581 ms | 5545 ms | +0.09% | ~3.3k tokens |
| hpa4 | 1783 ms | 122 ms | 507 ms | 790 ms | +0.13% | ~3.3k tokens |

Code added is on top of the A\* change (~2.7k tokens net, chars ÷ 3.5); none of the guided versions fell back on a
reachable route once their corner bug was fixed (below). Unreachable routes always fall back. These were measured
before the turn cost below replaced the straightening pass; that changes all versions alike.

### Differences

- **Every version keeps every search under 1 s once warm.** Only A\* also does from cold, and only A\* has no session
  state. None gets the 60 reachable searches under 1 s in total.
- **grid2 doesn't pay:** its waypoint search (31k waypoints, ~180 ms on the longest route) costs as much as the exact
  search it saves. grid4 is the sweet spot of the grids; grid8's corridor is coarse enough that the exact search inside
  it does 30% more work.
- **HPA\* on tiles is fastest warm but needs its clusters built first**: one flood per entrance across 1024 tiles per
  cluster, 5.5 s cold on the longest route. It would need building at login (and memory to keep it). On the waypoint
  grid (hpa4) a cluster is 64 cells, so it builds as it goes for ~25% more search time.
- **Unreachable targets are worse with a guide:** its own search floods the abstraction before giving up (budgeted at
  32k nodes), then the exact fallback proves the target unreachable anyway.
- **The exact search inside the corridor dominates the guided versions** (16 hull checks per tile). Giving it a
  distance-to-go field over the corridor's cells cut nodes 20–25% but made routes 3–9% longer (the cell steps overstate
  distance, so the search turns greedy) and wasn't faster; dropped.
- **Abstractions disagree with the exact search at corners.** The first link check sampled the line every half tile,
  which slips diagonally between two blocked tiles; routes leaked across land (Port Sarim to Catherby went over
  Asgarnia) and fell back. Stepping the line exactly as `SailingSearch.canSailLine` does fixed it.

**Chosen: A\*** — it meets the 1 s goal with the least code and no precomputed or cached state; the guides halve the
longest routes (250 → ~110 ms) for 2.5–3.3k more tokens. hpa4 is the one to add if that matters later.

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

## Final plugin change

| | before | after |
|---|---|---|
| worst unreachable search | 5.0 s | 250 ms |
| unreachable searches, total (12) | 47.9 s | 2.1 s |
| worst reachable search | 288 ms | 290 ms |
| reachable searches, total (60) | 3.47 s | 3.36 s |
| legs / zigzags / 1-move legs | 871 / 238 / 176 | 698 / 169 / 78 |
| distance sailed | 27442 | 27559 (+0.4%) |

~2.7k tokens net (291 lines added including tests, 18 removed): `SailingReach` (new), a turn cost, and four
measured speed-ups (per-heading hull shape slots instead of boxed `ConcurrentHashMap` keys, skipping targets out of the
hull's reach before its shape, sorted goal arrays instead of a `HashSet`, and reading each tile's flags once when
building blocked-tile bitmaps).

## Reproducing

The plugin's Gradle build needs `repo.runelite.net`; the harness doesn't. It copies the sailing search with stubs for
the client and `PathfinderConfig` (`build_shim.py`) and compiles it with `javac`.

```
DEPS=<deps> ./harness/run.sh <shortest-path> PortedTests        # the plugin's sailing tests, ported
DEPS=<deps> ./harness/run.sh <shortest-path> Bench out.json 2 5 # time, nodes, legs per route (-DreachableOnly=true)
DEPS=<deps> OVERLAY=plugin-variant-tree EXTRA=harness/variants ./harness/run.sh <shortest-path> VariantBench out.json 3
DEPS=<deps> OVERLAY=plugin-variant-tree EXTRA=harness/ablation KNOBS=1 ./harness/run.sh <shortest-path> Ablation
DEPS=<deps> OVERLAY=plugin-variant-tree EXTRA=harness/ablation KNOBS=1 ./harness/run.sh <shortest-path> TurnCost
python3 harness/vsum.py out.json   # summarise VariantBench
```

`<deps>` needs lombok, jsr305, jetbrains annotations, gson and slf4j jars, and `runelite-api/` (the
`runelite-api/src/main/java` folder of a `runelite/runelite` checkout). `plugin-variant-tree/` is the sailing package
as it was when the variants and the smoothing pass were measured: it adds the corridor hook (`SailingSearch.corridor`,
`SailingPathfinder.restrictTo`) the guides use, and still has `SailingCourse`.
