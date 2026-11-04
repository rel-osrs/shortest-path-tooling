package shortestpath.pathfinder.sailing;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import shortestpath.WorldPointUtil;
import shortestpath.pathfinder.CollisionMap;
import shortestpath.pathfinder.PathStep;
import shortestpath.pathfinder.PathfinderConfig;
import shortestpath.pathfinder.SplitFlagMap;

/** Path smoothing ablation: one raw route per case, every smoothing setting applied to it. */
public class Ablation
{
	interface Smoother
	{
		int[] run(SailingMoves m, int start, int[] raw, int penalty, SailingCourse.MoveCheck check, SailingCourse.ArrivalCheck arr);
	}

	static final class Config
	{
		final String name;
		final Runnable knobs;
		final Smoother smoother;
		final double penaltyTicks;
		long legs, zig, single, nanos;
		double tiles;
		int worse;

		Config(String name, double penaltyTicks, Runnable knobs, Smoother smoother)
		{
			this.name = name;
			this.penaltyTicks = penaltyTicks;
			this.knobs = knobs;
			this.smoother = smoother;
		}
	}

	static void defaults()
	{
		SailingCourse.LOOKAHEAD = 160;
		SailingCourse.MISSES = 6;
		SailingCourse.ATTEMPTS = 4;
		SailingCourse.PASSES = 3;
		SailingCourse.MAX_LEG_TURN = 4;
		SailingCourse.REORDER = true;
		SailingCourse.DECOMPOSE = true;
	}

	static final Smoother COURSE = (m, s, raw, p, c, a) -> SailingCourse.straighten(m, s, raw, -1, p, c, a);

	// Alternative: swap neighbouring moves while that turns less and both still sail
	static int[] swap(SailingMoves m, int start, int[] raw, int penalty, SailingCourse.MoveCheck check, SailingCourse.ArrivalCheck arr)
	{
		int[] r = raw.clone();
		int n = r.length;
		int[] pos = new int[n + 1];
		boolean changed = true;
		for (int pass = 0; changed && pass < 50; pass++)
		{
			changed = false;
			pos[0] = start;
			for (int k = 0; k < n; k++)
			{
				pos[k + 1] = WorldPointUtil.dxdy(pos[k], m.dx(r[k]), m.dy(r[k]));
			}
			for (int i = 0; i + 1 < n; i++)
			{
				int a = r[i], b = r[i + 1];
				if (m.heading(a) == m.heading(b))
				{
					continue;
				}
				int before = turns(m, i > 0 ? r[i - 1] : -1, a) + turns(m, a, b) + turns(m, b, i + 2 < n ? r[i + 2] : -1);
				int after = turns(m, i > 0 ? r[i - 1] : -1, b) + turns(m, b, a) + turns(m, a, i + 2 < n ? r[i + 2] : -1);
				if (after >= before)
				{
					continue;
				}
				int mid = WorldPointUtil.dxdy(pos[i], m.dx(b), m.dy(b));
				if (!check.canSail(pos[i], b, i == 0) || !check.canSail(mid, a, false)
					|| i + 2 == n && arr != null && !arr.arrives(pos[n], m.heading(a)))
				{
					continue;
				}
				r[i] = b;
				r[i + 1] = a;
				pos[i + 1] = mid;
				changed = true;
			}
		}
		return r;
	}

	static int turns(SailingMoves m, int a, int b)
	{
		return a < 0 || b < 0 ? 0 : SailingCourse.turnSteps(m.heading(a), m.heading(b));
	}

	public static void main(String[] args)
	{
		CollisionMap map = new CollisionMap(SplitFlagMap.fromResources());
		PathfinderConfig config = new PathfinderConfig(map);
		List<Config> configs = new ArrayList<>();
		configs.add(new Config("raw (no smoothing)", 0.5, Ablation::defaults, (m, s, raw, p, c, a) -> raw));
		configs.add(new Config("full (current)", 0.5, Ablation::defaults, COURSE));
		configs.add(new Config("reorder only", 0.5, () -> { defaults(); SailingCourse.DECOMPOSE = false; }, COURSE));
		configs.add(new Config("decompose only", 0.5, () -> { defaults(); SailingCourse.REORDER = false; }, COURSE));
		configs.add(new Config("1 pass", 0.5, () -> { defaults(); SailingCourse.PASSES = 1; }, COURSE));
		configs.add(new Config("no turn penalty", 0.0, Ablation::defaults, COURSE));
		configs.add(new Config("turn penalty 2 ticks", 2.0, Ablation::defaults, COURSE));
		configs.add(new Config("lookahead 16", 0.5, () -> { defaults(); SailingCourse.LOOKAHEAD = 16; }, COURSE));
		configs.add(new Config("lookahead 40", 0.5, () -> { defaults(); SailingCourse.LOOKAHEAD = 40; }, COURSE));
		configs.add(new Config("1 attempt", 0.5, () -> { defaults(); SailingCourse.ATTEMPTS = 1; }, COURSE));
		configs.add(new Config("legs <= 45 deg apart", 0.5, () -> { defaults(); SailingCourse.MAX_LEG_TURN = 2; }, COURSE));
		configs.add(new Config("no miss limit", 0.5, () -> { defaults(); SailingCourse.MISSES = 1000; }, COURSE));
		configs.add(new Config("lean: decomp,1 pass,1 att", 0.5, () -> { defaults(); SailingCourse.REORDER = false; SailingCourse.PASSES = 1; SailingCourse.ATTEMPTS = 1; }, COURSE));
		configs.add(new Config("lean + 45 deg", 0.5, () -> { defaults(); SailingCourse.REORDER = false; SailingCourse.PASSES = 1; SailingCourse.ATTEMPTS = 1; SailingCourse.MAX_LEG_TURN = 2; }, COURSE));
		configs.add(new Config("lean + lookahead 64", 0.5, () -> { defaults(); SailingCourse.REORDER = false; SailingCourse.PASSES = 1; SailingCourse.ATTEMPTS = 1; SailingCourse.LOOKAHEAD = 64; }, COURSE));
		configs.add(new Config("lean, penalty 1 tick", 1.0, () -> { defaults(); SailingCourse.REORDER = false; SailingCourse.PASSES = 1; SailingCourse.ATTEMPTS = 1; }, COURSE));
		configs.add(new Config("swap (alternative)", 0.5, Ablation::defaults, Ablation::swap));
		configs.add(new Config("swap then full", 0.5, Ablation::defaults,
			(m, s, raw, p, c, a) -> SailingCourse.straighten(m, s, swap(m, s, raw, p, c, a), -1, p, c, a)));
		int cases = 0;
		for (Object[] r : Bench.ROUTES)
		{
			int start = WorldPointUtil.packWorldPoint((int) r[1], (int) r[2], 0);
			int target = WorldPointUtil.packWorldPoint((int) r[3], (int) r[4], 0);
			for (double speed : Bench.SPEEDS)
			{
				SailingMoves moves = SailingMoves.forSpeed(speed);
				for (String boat : Bench.BOATS)
				{
					BoatHull hull = Bench.hull(boat);
					SailingPathfinder.STRAIGHTEN = false;
					SailingPathfinder pf = new SailingPathfinder(config, start, Set.of(target), null, moves, hull);
					pf.run();
					SailingPathfinder.STRAIGHTEN = true;
					if (!pf.getResult().isReached())
					{
						continue;
					}
					cases++;
					List<PathStep> path = pf.getResult().getPathSteps();
					int[] raw = new int[path.size() - 1];
					for (int i = 1; i < path.size(); i++)
					{
						raw[i - 1] = moves.indexOf(WorldPointUtil.unpackWorldX(path.get(i).getPackedPosition()) - WorldPointUtil.unpackWorldX(path.get(i - 1).getPackedPosition()),
							WorldPointUtil.unpackWorldY(path.get(i).getPackedPosition()) - WorldPointUtil.unpackWorldY(path.get(i - 1).getPackedPosition()));
					}
					SailingSearch s = new SailingSearch(moves, hull, new int[]{target}, new int[]{target});
					SailingCourse.MoveCheck check = (from, move, first) -> s.canSail(map, WorldPointUtil.unpackWorldX(from),
						WorldPointUtil.unpackWorldY(from), 0, move, first);
					int end = path.get(path.size() - 1).getPackedPosition();
					SailingCourse.ArrivalCheck arr = end == target ? null : (p, h) -> s.arrivedTarget(p, h) != WorldPointUtil.UNDEFINED;
					long rawLegs = 0;
					for (Config c : configs)
					{
						c.knobs.run();
						int penalty = (int) Math.round(c.penaltyTicks * speed * SailingMoves.LENGTH_UNITS_PER_TILE);
						int[] out = null;
						long best = Long.MAX_VALUE;
						for (int rep = 0; rep < 5; rep++)
						{
							long t0 = System.nanoTime();
							out = c.smoother.run(moves, start, raw, penalty, check, arr);
							best = Math.min(best, System.nanoTime() - t0);
						}
						c.nanos += best;
						measure(c, moves, out);
						if (c.name.startsWith("raw"))
						{
							rawLegs = legsOf(moves, out);
						}
						else if (legsOf(moves, out) > rawLegs)
						{
							c.worse++;
						}
					}
				}
			}
		}
		defaults();
		System.out.printf("%d reachable cases%n%-24s %6s %6s %7s %9s %9s %6s%n", cases, "smoothing", "legs", "zigzag", "1-move", "tiles", "ms total", "worse");
		for (Config c : configs)
		{
			System.out.printf("%-24s %6d %6d %7d %9.0f %9.1f %6d%n", c.name, c.legs, c.zig, c.single, c.tiles, c.nanos / 1e6, c.worse);
		}
	}

	static long legsOf(SailingMoves m, int[] r)
	{
		long legs = 0;
		for (int i = 0; i < r.length; i++)
		{
			if (i == 0 || m.heading(r[i]) != m.heading(r[i - 1]))
			{
				legs++;
			}
		}
		return legs;
	}

	static void measure(Config c, SailingMoves m, int[] r)
	{
		List<int[]> runs = new ArrayList<>();
		for (int i = 0; i < r.length; i++)
		{
			c.tiles += Math.hypot(m.dx(r[i]), m.dy(r[i]));
			if (i == 0 || m.heading(r[i]) != m.heading(r[i - 1]))
			{
				runs.add(new int[]{m.heading(r[i]), 1});
			}
			else
			{
				runs.get(runs.size() - 1)[1]++;
			}
		}
		c.legs += runs.size();
		for (int i = 1; i + 1 < runs.size(); i++)
		{
			if (runs.get(i)[1] == 1)
			{
				c.single++;
			}
			if (runs.get(i - 1)[0] == runs.get(i + 1)[0])
			{
				c.zig++;
			}
		}
	}
}
