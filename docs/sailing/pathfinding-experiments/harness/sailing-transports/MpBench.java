package shortestpath.pathfinder.sailing;

import java.io.PrintWriter;
import java.util.Arrays;
import java.util.Locale;
import shortestpath.WorldPointUtil;
import shortestpath.pathfinder.CollisionMap;
import shortestpath.pathfinder.SplitFlagMap;
import shortestpath.pathfinder.astar.SeaEnds;
import shortestpath.sailing.SeaArea;

/**
 * mpickering/sailing-transports' search from a boat at sea to a target at sea, as SailingSeaEnds sails a direct link
 * (bodies-of-water check, SeaField estimate, the leg's search a step at a time as the bound rises), or with -Dmode=line
 * the solver alone with its straight-line estimate. Writes the same JSON as Bench.
 * Usage: MpBench out.json [warmup] [rounds]; -Dspeeds=1.5,3.0 and -Donly=<route name prefix> narrow it down
 */
public class MpBench
{
	static final Object[][] ROUTES = {
		{"Port Sarim to the Pandemonium", 3048, 3184, 3074, 2983},
		{"Port Sarim to Catherby", 3053, 3187, 2797, 3410},
		{"Musa Point to Corsair Cove", 2961, 3150, 2585, 2843},
		{"Ardougne to Port Tyras", 2663, 3259, 2142, 3117},
		{"Past the rocks off Mudskipper Point", 2948, 3074, 3074, 2983},
		{"Ruins of Unkah past the Elid Delta islands", 3143, 2847, 3273, 2738},
		{"Through the Storm Tempor rocks", 2928, 2842, 3125, 2869},
		{"Charred Island to Wyrmscraig", 2672, 2452, 2515, 2160},
		{"Open sea diagonal (Karamja)", 2948, 3074, 2995, 3112},
	};
	static final SailingVessel.Kind[] KINDS = {SailingVessel.Kind.RAFT, SailingVessel.Kind.SKIFF, SailingVessel.Kind.SLOOP};
	static final double[] SPEEDS = java.util.Arrays.stream(System.getProperty("speeds", "1.5,3.0").split(",")).mapToDouble(Double::parseDouble).toArray();
	// SailingSeaEnds' steps
	static final int GROWTH_TICKS = 32, STEP_TICKS = 24;

	static long nodes, fieldNanos;
	static String why;

	public static void main(String[] args) throws Exception
	{
		String mode = System.getProperty("mode", "field");
		int warmup = args.length > 1 ? Integer.parseInt(args[1]) : 1;
		int rounds = args.length > 2 ? Integer.parseInt(args[2]) : 3;
		CollisionMap map = new CollisionMap(SplitFlagMap.fromResources());
		long t0 = System.nanoTime();
		SailingWaters waters = SailingWaters.of(map);
		System.out.printf(Locale.ROOT, "SailingWaters.of: %.0f ms (once per collision map)%n", (System.nanoTime() - t0) / 1e6);
		StringBuilder json = new StringBuilder("[\n");
		for (Object[] r : ROUTES)
		{
			if (System.getProperty("only") != null && !((String) r[0]).startsWith(System.getProperty("only"))) continue;
			int start = WorldPointUtil.packWorldPoint((int) r[1], (int) r[2], 0);
			int target = WorldPointUtil.packWorldPoint((int) r[3], (int) r[4], 0);
			for (double speed : SPEEDS)
			{
				for (SailingVessel.Kind kind : KINDS)
				{
					SailingVessel vessel = SailingVessel.of(kind, (int) Math.round(speed * 128)).withAreas(SeaArea.ALL);
					double[] ms = new double[rounds];
					SailingLeg leg = null;
					long n = 0;
					double[] fms = new double[rounds];
					for (int i = 0; i < warmup + rounds; i++)
					{
						nodes = 0;
						fieldNanos = 0;
						why = "";
						long s = System.nanoTime();
						leg = "line".equals(mode) ? line(map, waters, vessel, start, target) : "grid".equals(mode) ? grid(map, waters, vessel, start, target) : field(map, waters, vessel, start, target);
						if (i >= warmup) { ms[i - warmup] = (System.nanoTime() - s) / 1e6; fms[i - warmup] = fieldNanos / 1e6; }
						n = nodes;
					}
					Arrays.sort(ms);
					Arrays.sort(fms);
					double med = ms[rounds / 2];
					String boat = kind.name().toLowerCase(Locale.ROOT);
					StringBuilder path = new StringBuilder();
					double tiles = 0;
					int legs = 0, ticks = 0;
					if (leg != null)
					{
						int heading = -2;
						for (int i = 0; i < leg.size(); i++)
						{
							int p = leg.point(i);
							path.append(i == 0 ? "" : ",").append('[').append(WorldPointUtil.unpackWorldX(p)).append(',')
								.append(WorldPointUtil.unpackWorldY(p)).append(']');
							if (i > 0)
							{
								int q = leg.point(i - 1);
								tiles += Math.hypot(WorldPointUtil.unpackWorldX(p) - WorldPointUtil.unpackWorldX(q),
									WorldPointUtil.unpackWorldY(p) - WorldPointUtil.unpackWorldY(q));
								if (leg.heading(i) != heading) legs++;
								heading = leg.heading(i);
							}
						}
						// The moves' own ticks, without any turn charge the search added
						SailingMoves moves = vessel.moves();
						for (int i = 1; i < leg.size(); i++)
						{
							int ddx = WorldPointUtil.unpackWorldX(leg.point(i)) - WorldPointUtil.unpackWorldX(leg.point(i - 1));
							int ddy = WorldPointUtil.unpackWorldY(leg.point(i)) - WorldPointUtil.unpackWorldY(leg.point(i - 1));
							for (int m = 0; m < moves.size(); m++)
							{
								if (moves.heading(m) == leg.heading(i) && moves.dx(m) == ddx && moves.dy(m) == ddy)
								{
									ticks += moves.ticks(m);
									break;
								}
							}
						}
					}
					System.out.printf(Locale.ROOT, "%-42s %-5s %.1f %8.1f ms (field %6.1f) %8d nodes %s%n", r[0], boat, speed, med, fms[rounds / 2], n,
						leg == null ? "NOT REACHED " + why : String.format(Locale.ROOT, "%5d ticks %4d legs %6.1f tiles", ticks, legs, tiles));
					json.append(json.length() > 2 ? ",\n" : "").append(String.format(Locale.ROOT,
						"{\"route\":\"%s\",\"boat\":\"%s\",\"speed\":%s,\"reached\":%b,\"ms\":%.2f,\"fieldMs\":%.2f,\"nodes\":%d,\"legs\":%d,\"ticks\":%d,\"tiles\":%.1f,\"path\":[%s]}",
						r[0], boat, speed, leg != null, med, fms[rounds / 2], n, legs, ticks, tiles, path));
				}
			}
		}
		try (PrintWriter out = new PrintWriter(args[0]))
		{
			out.print(json.append("\n]\n"));
		}
	}

	static int[] startTiles(CollisionMap map, SailingWaters waters, SailingVessel vessel, BoatHull hull, int start)
	{
		int x = WorldPointUtil.unpackWorldX(start), y = WorldPointUtil.unpackWorldY(start), z = WorldPointUtil.unpackWorldPlane(start);
		return waters.contains(start) && waters.allows(vessel, start) && hull.fits(map, x, y, z) ? new int[] {start} : new int[0];
	}

	/** SailingSeaEnds' direct link: addStartLinks, then refineTarget called with each bound it returns. */
	static SailingLeg field(CollisionMap map, SailingWaters waters, SailingVessel vessel, int start, int target)
	{
		BoatHull hull = vessel.hull();
		int[] from = startTiles(map, waters, vessel, hull, start);
		if (from.length == 0)
		{
			why = "(start not a boat state)";
			return null;
		}
		SeaTargets targets = new SeaTargets(map, waters, new int[] {target});
		int bound = targets.straightLineTicks(vessel, hull, from);
		if (bound == SeaEnds.NO_LINK || !targets.reachable(vessel, hull, from))
		{
			why = "(no link: bodies of water)";
			return null;
		}
		targets.sailedToBy(hull, vessel.moves());
		SailingSolver solver = null;
		SailingLeg[] leg = new SailingLeg[1];
		try
		{
			while (true)
			{
				if (solver == null)
				{
					SeaField field = targets.field(vessel.moves());
					long f0 = System.nanoTime();
					field.growTo(bound + GROWTH_TICKS);
					fieldNanos += System.nanoTime() - f0;
					int ticks = SeaTargets.fieldTicks(field, from);
					if (ticks == Integer.MAX_VALUE)
					{
						why = "(no link: field ran dry)";
						return null;
					}
					if (ticks > bound)
					{
						bound = ticks;
						continue;
					}
					int cap = field.reachedTicks();
					SailingSolver made = new SailingSolver(map, SailingQuery.of(vessel.moves(), hull).withTargets(new int[] {target})
						.withEstimate(tile ->
						{
							int t = field.ticks(tile);
							return t == Integer.MAX_VALUE ? SailingSolver.NO_ROUTE : Math.min(t, cap);
						})
						.landingOn(waters.landing(map, vessel, hull)));
					made.castOff(from, 0);
					solver = made;
				}
				SailingSolver s = solver;
				s.advance(bound + STEP_TICKS, () -> ++nodes < 0, new SailingSolver.Listener()
				{
					@Override
					public boolean target(int t, int node)
					{
						leg[0] = s.leg(node, t);
						return false;
					}
				});
				if (leg[0] != null) return leg[0];
				int frontier = s.frontier();
				if (frontier == SailingSolver.EXHAUSTED)
				{
					why = "(search exhausted)";
					return null;
				}
				bound = Math.max(bound, frontier);
			}
		}
		finally
		{
			if (solver != null) solver.release();
		}
	}

	/**
	 * The bodies check, then the solver guided by the hull's coarse grids (SeaGrid, 8-tile cells, as cellTicks bounds
	 * a target link) or the straight line, whichever is more. The grids are made once per boat kind; per query only
	 * their cell distances from the target.
	 */
	static SailingLeg grid(CollisionMap map, SailingWaters waters, SailingVessel vessel, int start, int target)
	{
		BoatHull hull = vessel.hull();
		SailingMoves moves = vessel.moves();
		int[] from = startTiles(map, waters, vessel, hull, start);
		if (from.length == 0)
		{
			why = "(start not a boat state)";
			return null;
		}
		SeaTargets targets = new SeaTargets(map, waters, new int[] {target});
		if (!targets.reachable(vessel, hull, from))
		{
			why = "(no link: bodies of water)";
			return null;
		}
		long f0 = System.nanoTime();
		HullSea sea = waters.forHull(map, vessel, hull);
		short[][] cells = sea.arrivalDistances(target, hull.arrivalReach(moves));
		fieldNanos += System.nanoTime() - f0;
		SeaGrid axis = sea.axisGrid(), rotated = sea.rotatedGrid();
		double reach = hull.reach() + Math.sqrt(2) / 2, top = moves.topSpeed();
		double cheb = moves.chebyshevSpeed(), manh = moves.manhattanSpeed();
		int tx = WorldPointUtil.unpackWorldX(target), ty = WorldPointUtil.unpackWorldY(target);
		SailingSolver solver = new SailingSolver(map, SailingQuery.of(moves, hull).withTargets(new int[] {target})
			.withEstimate(tile ->
			{
				double line = Math.max(0, Math.hypot(WorldPointUtil.unpackWorldX(tile) - tx, WorldPointUtil.unpackWorldY(tile) - ty) - reach) / top;
				int a = axis.cell(tile), r = rotated.cell(tile);
				if (a < 0 || r < 0) return (int) line;
				int da = cells[0][a], dr = cells[1][r];
				if (da == SeaGrid.UNREACHED || dr == SeaGrid.UNREACHED) return SailingSolver.NO_ROUTE;
				double grid = Math.max(SeaGrid.CELL * (da - 1) / cheb, SeaGrid.CELL * (dr - 1) / manh);
				return (int) Math.max(line, Math.max(0, grid));
			})
			.landingOn(waters.landing(map, vessel, hull)));
		solver.castOff(from, 0);
		SailingLeg[] leg = new SailingLeg[1];
		solver.advance(Integer.MAX_VALUE - 1, () -> ++nodes < 0, new SailingSolver.Listener()
		{
			@Override
			public boolean target(int t, int node)
			{
				leg[0] = solver.leg(node, t);
				return false;
			}
		});
		solver.release();
		if (leg[0] == null) why = "(search exhausted)";
		return leg[0];
	}

	/** The solver alone, heading straight for the target, no field and no bodies check. */
	static SailingLeg line(CollisionMap map, SailingWaters waters, SailingVessel vessel, int start, int target)
	{
		BoatHull hull = vessel.hull();
		int[] from = startTiles(map, waters, vessel, hull, start);
		if (from.length == 0)
		{
			why = "(start not a boat state)";
			return null;
		}
		SailingSolver solver = new SailingSolver(map, SailingQuery.of(vessel.moves(), hull).withTargets(new int[] {target})
			.landingOn(waters.landing(map, vessel, hull)));
		solver.castOff(from, 0);
		SailingLeg[] leg = new SailingLeg[1];
		solver.advance(Integer.MAX_VALUE - 1, () -> ++nodes < 0, new SailingSolver.Listener()
		{
			@Override
			public boolean target(int t, int node)
			{
				leg[0] = solver.leg(node, t);
				return false;
			}
		});
		solver.release();
		if (leg[0] == null) why = "(search exhausted)";
		return leg[0];
	}
}
