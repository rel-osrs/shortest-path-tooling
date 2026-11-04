# Sailing pathfinding experiments

Goal: every sailing search under 1 second, with straighter routes, in as little code as possible, keeping the
plugin's exact A\* tile search. This folder holds what was measured on the way and the harness that measured it. The
plugin change is on `shortest-path` branch `ccr-cf883d95-l6xae4` (an unreachability proof + a turn cost).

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
| worst unreachable search | 5.0 s | 216 ms |
| unreachable searches, total (12) | 47.9 s | ~2 s |
| worst reachable search | 288 ms | 177 ms |
| reachable searches, total (60) | 3.47 s | 2.45 s |
| legs / zigzags / 1-move legs | 871 / 238 / 176 | 679 / 158 / 66 |
| distance sailed | 27442 | 27629 (+0.7%) |

~2.7k tokens net (about 290 lines added including tests): `SailingReach` (new), a turn cost, a weighted estimate, and four
measured speed-ups (per-heading hull shape slots instead of boxed `ConcurrentHashMap` keys, skipping targets out of the
hull's reach before its shape, sorted goal arrays instead of a `HashSet`, and reading each tile's flags once when
building blocked-tile bitmaps).

## Reproducing

The plugin's Gradle build needs `repo.runelite.net`; the harness doesn't. It copies the sailing search with stubs for
the client and `PathfinderConfig` (`build_shim.py`) and compiles it with `javac`.

```
DEPS=<deps> ./harness/run.sh <shortest-path> PortedTests        # the plugin's sailing tests, ported
DEPS=<deps> ./harness/run.sh <shortest-path> Bench out.json 2 5 # time, nodes, legs per route (-DreachableOnly=true)
DEPS=<deps> OVERLAY=smoothing-tree EXTRA=harness/ablation KNOBS=1 ./harness/run.sh <shortest-path> Ablation
DEPS=<deps> OVERLAY=smoothing-tree EXTRA=harness/ablation KNOBS=1 ./harness/run.sh <shortest-path> TurnCost
```

`<deps>` needs lombok, jsr305, jetbrains annotations, gson and slf4j jars, and `runelite-api/` (the
`runelite-api/src/main/java` folder of a `runelite/runelite` checkout). `smoothing-tree/` is the sailing package as it
was when the straightening pass was measured: it still has `SailingCourse`.
