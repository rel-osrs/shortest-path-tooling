package shortestpath.pathfinder.sailing;

import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.function.IntUnaryOperator;
import shortestpath.WorldPointUtil;
import shortestpath.pathfinder.CollisionMap;
import shortestpath.pathfinder.SplitFlagMap;
import shortestpath.pathfinder.astar.SeaEnds;
import shortestpath.sailing.SeaArea;

/**
 * Full trips on mpickering/sailing-transports: walk from a town to a mooring, board the player's boat, sail to a
 * target at sea. Replays how the router meets SailingSeaEnds' target links: each is offered at (walk to its mooring +
 * its bound), the cheapest entry is taken, a bound is raised by refine() until the leg is sailed, and the route ends
 * when a sailed leg is the cheapest entry. Only the sailing side is timed; the walk costs come from one BFS per town.
 * <p>
 * Three ways to bound and guide a leg: FIELD (the branch: straight line and coarse grids for the first bound, then the
 * distance field from the targets, which also guides the leg's search), GRID (the same first bound, then the leg's
 * search guided by the coarse grids or the straight line), LINE (the straight line for both). Every trip must cost the
 * same under all three.
 * <p>
 * Fleets: SHIPWRIGHT (one boat docked at Port Sarim, boarded there or at any mooring with a shipwright) and EVERYWHERE
 * (a boat at every mooring it fits: the most links, the field's best case).
 * Usage: TripBench out.json [warmup] [rounds]
 */
public class TripBench
{
	static final Object[][] STARTS = {
		{"Lumbridge", 3222, 3218}, {"Falador", 2964, 3378}, {"East Ardougne", 2662, 3305}, {"Yanille", 2606, 3093},
		{"Seers' Village", 2725, 3485}, {"Teleport anywhere", -1, -1},
	};
	static Object[][] TARGETS = {
		{"off the Pandemonium", 3074, 2983}, {"off Catherby", 2797, 3410}, {"Corsair Cove", 2585, 2843},
		{"Port Tyras", 2142, 3117}, {"Wyrmscraig", 2515, 2160}, {"Storm Tempor rocks", 3125, 2869},
	};
	static final SailingVessel.Kind[] KINDS = {SailingVessel.Kind.RAFT, SailingVessel.Kind.SKIFF, SailingVessel.Kind.SLOOP};
	static final double SPEED = Double.parseDouble(System.getProperty("speed", "2.0"));
	static final String[] FLEETS = {"shipwright", "everywhere"};
	enum Mode { FIELD, GRID, LINE }
	// SailingSeaEnds' steps
	static final int GROWTH_TICKS = 32, STEP_TICKS = 24, BOARD = SailingMooring.BOARD_TICKS;

	static final class Link
	{
		SailingMooring mooring;
		int walk;
		int[] castOff;
		int exact = -1;
		SailingSolver solver;
		boolean searched, touched;
	}

	static final class Stats
	{
		long nodes, guideNanos;
		int offered, refined, searched;
		int cost = -1;
		String via = "-";
	}

	public static void main(String[] args) throws Exception
	{
		int warmup = args.length > 1 ? Integer.parseInt(args[1]) : 1;
		int rounds = args.length > 2 ? Integer.parseInt(args[2]) : 3;
		CollisionMap map = new CollisionMap(SplitFlagMap.fromResources());
		SailingWaters waters = SailingWaters.of(map);
		List<SailingMooring> moorings = moorings(map);
		SailingMooring dock = moorings.stream().filter(m -> m.name().equals("Port Sarim")).findFirst().orElseThrow();
		System.out.printf("%d landable moorings, %d with a shipwright%n", moorings.size(), moorings.stream().filter(SailingMooring::shipwright).count());
		TARGETS = withOpenSea(map, waters, moorings, 4);
		for (Object[] t : TARGETS)
		{
			int target = WorldPointUtil.packWorldPoint((int) t[1], (int) t[2], 0);
			if (!waters.contains(target)) System.out.println("NOT SEA: " + t[0]);
		}
		StringBuilder json = new StringBuilder("[\n");
		for (Object[] s : STARTS)
		{
			if (System.getProperty("start") != null && !((String) s[0]).startsWith(System.getProperty("start"))) continue;
			int start = WorldPointUtil.packWorldPoint((int) s[1], (int) s[2], 0);
			// Teleport anywhere: every mooring reached for nothing, so the links compete on their legs alone
			Map<Integer, Integer> walk = (int) s[1] < 0 ? zero(moorings) : walk(map, start, moorings);
			System.out.printf("%s: walks to %d moorings%n", s[0], walk.size());
			for (Object[] t : TARGETS)
			{
				int target = WorldPointUtil.packWorldPoint((int) t[1], (int) t[2], 0);
				for (SailingVessel.Kind kind : KINDS)
				{
					SailingVessel vessel = SailingVessel.of(kind, (int) Math.round(SPEED * 128)).withAreas(SeaArea.ALL);
					for (String fleet : FLEETS)
					{
						StringBuilder line = new StringBuilder(String.format(Locale.ROOT, "%-15s -> %-20s %-5s %-10s",
							s[0], t[0], kind.name().toLowerCase(Locale.ROOT), fleet));
						int cost = Integer.MIN_VALUE;
						for (Mode mode : Mode.values())
						{
							double[] ms = new double[rounds], gms = new double[rounds];
							Stats stats = null;
							for (int i = 0; i < warmup + rounds; i++)
							{
								long t0 = System.nanoTime();
								stats = trip(map, waters, moorings, dock, walk, target, vessel, fleet, mode);
								if (i >= warmup)
								{
									ms[i - warmup] = (System.nanoTime() - t0) / 1e6;
									gms[i - warmup] = stats.guideNanos / 1e6;
								}
							}
							Arrays.sort(ms);
							Arrays.sort(gms);
							if (cost != Integer.MIN_VALUE && cost != stats.cost) line.append(" COST DIFFERS");
							cost = stats.cost;
							line.append(String.format(Locale.ROOT, " | %s %7.1f ms (guide %6.1f) %2d/%2d/%2d links %8d nodes", mode,
								ms[rounds / 2], gms[rounds / 2], stats.refined, stats.searched, stats.offered, stats.nodes));
							json.append(json.length() > 2 ? ",\n" : "").append(String.format(Locale.ROOT,
								"{\"start\":\"%s\",\"target\":\"%s\",\"boat\":\"%s\",\"fleet\":\"%s\",\"mode\":\"%s\",\"ms\":%.2f,\"guideMs\":%.2f,"
									+ "\"offered\":%d,\"refined\":%d,\"searched\":%d,\"nodes\":%d,\"cost\":%d,\"via\":\"%s\"}",
								s[0], t[0], kind.name().toLowerCase(Locale.ROOT), fleet, mode, ms[rounds / 2], gms[rounds / 2],
								stats.offered, stats.refined, stats.searched, stats.nodes, stats.cost, stats.via));
						}
						System.out.println(line.append(String.format(Locale.ROOT, " | cost %d", cost)));
					}
				}
			}
		}
		try (PrintWriter out = new PrintWriter(args[0]))
		{
			out.print(json.append("\n]\n"));
		}
	}

	/** One trip's sailing: the target links, then taking the cheapest entry until a sailed leg is. */
	static Stats trip(CollisionMap map, SailingWaters waters, List<SailingMooring> moorings, SailingMooring dock,
		Map<Integer, Integer> walk, int target, SailingVessel vessel, String fleet, Mode mode)
	{
		Stats stats = new Stats();
		BoatHull hull = vessel.hull();
		SailingMoves moves = vessel.moves();
		SeaTargets targets = new SeaTargets(map, waters, new int[] {target});
		List<Link> links = new ArrayList<>();
		PriorityQueue<int[]> queue = new PriorityQueue<>((a, b) -> Integer.compare(a[0], b[0]));
		// SailingSeaEnds.addTargetLinks
		for (SailingMooring mooring : moorings)
		{
			Integer walked = walk.get(mooring.landTile());
			if (walked == null || !mooring.fits(vessel)) continue;
			if (fleet.equals("shipwright") && mooring != dock && !mooring.shipwright()) continue;
			int[] castOff = waters.castOff(map, mooring, vessel);
			int sailed = targets.straightLineTicks(vessel, hull, castOff);
			if (sailed == SeaEnds.NO_LINK) continue;
			if (!targets.reachable(vessel, hull, castOff)) continue;
			int bound = sailed;
			if (mode != Mode.LINE)
			{
				int cells = targets.cellTicks(vessel, hull, castOff);
				if (cells == SeaEnds.NO_LINK) continue;
				bound = Math.max(sailed, cells);
			}
			targets.sailedToBy(hull, moves);
			Link link = new Link();
			link.mooring = mooring;
			link.walk = walked;
			link.castOff = castOff;
			links.add(link);
			queue.add(new int[] {walked + BOARD + bound, links.size() - 1, 0});
			stats.offered++;
		}
		// The grids' cell distances from the target, as cellTicks made them (GRID guides the leg's search with them)
		HullSea sea = waters.forHull(map, vessel, hull);
		short[][] cells = mode == Mode.GRID ? sea.arrivalDistances(target, hull.arrivalReach(moves)) : null;
		try
		{
			while (!queue.isEmpty())
			{
				int[] entry = queue.poll();
				Link link = links.get(entry[1]);
				if (entry[2] == 1)
				{
					stats.cost = entry[0];
					stats.via = link.mooring.name();
					return stats;
				}
				int bound = entry[0] - link.walk;
				if (!link.touched) stats.refined++;
				link.touched = true;
				int refined = refine(map, waters, targets, link, bound, vessel, target, cells, sea, mode, stats);
				if (refined == SeaEnds.NO_LINK) continue;
				boolean sailed = refined <= bound && link.exact >= 0;
				queue.add(new int[] {link.walk + (sailed ? link.exact : refined), entry[1], sailed ? 1 : 0});
			}
			return stats;
		}
		finally
		{
			for (Link link : links) if (link.solver != null) link.solver.release();
		}
	}

	// SailingSeaEnds.refineTarget for a target link; GRID and LINE skip the field
	static int refine(CollisionMap map, SailingWaters waters, SeaTargets targets, Link link, int bound, SailingVessel vessel,
		int target, short[][] cells, HullSea sea, Mode mode, Stats stats)
	{
		if (link.exact >= 0) return link.exact;
		if (link.solver == null)
		{
			IntUnaryOperator estimate = null;
			if (mode == Mode.FIELD)
			{
				long g0 = System.nanoTime();
				SeaField field = targets.field(vessel.moves());
				field.growTo(bound - BOARD + GROWTH_TICKS);
				int ticks = SeaTargets.fieldTicks(field, link.castOff);
				stats.guideNanos += System.nanoTime() - g0;
				if (ticks == Integer.MAX_VALUE) return SeaEnds.NO_LINK;
				if (BOARD + ticks > bound) return BOARD + ticks;
				int cap = field.reachedTicks();
				estimate = tile ->
				{
					int t = field.ticks(tile);
					return t == Integer.MAX_VALUE ? SailingSolver.NO_ROUTE : Math.min(t, cap);
				};
			}
			else if (mode == Mode.GRID)
			{
				estimate = gridEstimate(vessel, target, cells, sea);
			}
			SailingQuery query = SailingQuery.of(vessel.moves(), vessel.hull()).withTargets(new int[] {target})
				.landingOn(waters.landing(map, vessel, vessel.hull()));
			link.solver = new SailingSolver(map, estimate == null ? query : query.withEstimate(estimate));
			link.solver.castOff(link.castOff, 0);
			link.searched = true;
			stats.searched++;
		}
		SailingSolver solver = link.solver;
		SailingLeg[] leg = new SailingLeg[1];
		solver.advance(bound - BOARD + STEP_TICKS, () -> ++stats.nodes < 0, new SailingSolver.Listener()
		{
			@Override
			public boolean target(int t, int node)
			{
				leg[0] = solver.leg(node, t);
				return false;
			}
		});
		if (leg[0] != null)
		{
			link.exact = BOARD + leg[0].cost();
			solver.release();
			link.solver = null;
			return link.exact;
		}
		int frontier = solver.frontier();
		if (frontier == SailingSolver.EXHAUSTED)
		{
			solver.release();
			link.solver = null;
			return SeaEnds.NO_LINK;
		}
		return Math.max(bound, BOARD + frontier);
	}

	// The coarse grids' bound or the straight line, whichever is more (as MpBench -Dmode=grid)
	static IntUnaryOperator gridEstimate(SailingVessel vessel, int target, short[][] cells, HullSea sea)
	{
		BoatHull hull = vessel.hull();
		SailingMoves moves = vessel.moves();
		SeaGrid axis = sea.axisGrid(), rotated = sea.rotatedGrid();
		double reach = hull.reach() + Math.sqrt(2) / 2, top = moves.topSpeed();
		double cheb = moves.chebyshevSpeed(), manh = moves.manhattanSpeed();
		int tx = WorldPointUtil.unpackWorldX(target), ty = WorldPointUtil.unpackWorldY(target);
		return tile ->
		{
			double line = Math.max(0, Math.hypot(WorldPointUtil.unpackWorldX(tile) - tx, WorldPointUtil.unpackWorldY(tile) - ty) - reach) / top;
			int a = axis.cell(tile), r = rotated.cell(tile);
			if (a < 0 || r < 0) return (int) line;
			int da = cells[0][a], dr = cells[1][r];
			if (da == SeaGrid.UNREACHED || dr == SeaGrid.UNREACHED) return SailingSolver.NO_ROUTE;
			double grid = Math.max(SeaGrid.CELL * (da - 1) / cheb, SeaGrid.CELL * (dr - 1) / manh);
			return (int) Math.max(line, Math.max(0, grid));
		};
	}

	/**
	 * The targets plus {@code count} open-sea tiles (seeded, so the same each run) at least 80 tiles from every berth,
	 * where every kind of boat fits: far from any mooring, so which mooring to sail from is not obvious.
	 */
	static Object[][] withOpenSea(CollisionMap map, SailingWaters waters, List<SailingMooring> moorings, int count)
	{
		List<Integer> candidates = new ArrayList<>();
		java.util.function.IntPredicate sloop = waters.landing(map, SailingVessel.of(SailingVessel.Kind.SLOOP, 256).withAreas(SeaArea.ALL),
			SailingVessel.of(SailingVessel.Kind.SLOOP, 256).hull());
		waters.forEachTile(tile ->
		{
			if (WorldPointUtil.unpackWorldPlane(tile) != 0 || waters.area(tile) != null || !sloop.test(tile)) return;
			for (SailingMooring m : moorings) if (Tiles.distance(tile, m.berthTile()) < 80) return;
			candidates.add(tile);
		});
		java.util.Collections.sort(candidates);
		java.util.Random random = new java.util.Random(7);
		Object[][] out = Arrays.copyOf(TARGETS, TARGETS.length + count);
		for (int i = 0; i < count; i++)
		{
			int tile = candidates.get(random.nextInt(candidates.size()));
			out[TARGETS.length + i] = new Object[] {"open sea " + WorldPointUtil.unpackWorldX(tile) + "," + WorldPointUtil.unpackWorldY(tile),
				WorldPointUtil.unpackWorldX(tile), WorldPointUtil.unpackWorldY(tile)};
		}
		return out;
	}

	static Map<Integer, Integer> zero(List<SailingMooring> moorings)
	{
		Map<Integer, Integer> walk = new HashMap<>();
		for (SailingMooring m : moorings) walk.put(m.landTile(), 0);
		return walk;
	}

	/** The walk from start to every mooring land tile it reaches, one tick a tile (the router's walking step). */
	static Map<Integer, Integer> walk(CollisionMap map, int start, List<SailingMooring> moorings)
	{
		Map<Integer, Integer> wanted = new HashMap<>();
		for (SailingMooring m : moorings) wanted.put(m.landTile(), -1);
		Map<Integer, Integer> found = new HashMap<>();
		Map<Integer, Integer> seen = new HashMap<>();
		ArrayDeque<Integer> queue = new ArrayDeque<>();
		seen.put(start, 0);
		queue.add(start);
		while (!queue.isEmpty() && found.size() < wanted.size())
		{
			int tile = queue.poll();
			int cost = seen.get(tile);
			if (wanted.containsKey(tile)) found.put(tile, cost);
			for (int next : map.ordinaryWalkingNeighbors(tile))
			{
				if (seen.putIfAbsent(next, cost + 1) == null) queue.add(next);
			}
		}
		return found;
	}

	/** The moorings from the branch's moorings.tsv whose land tile is walkable (SailingSeaEnds.landable). */
	static List<SailingMooring> moorings(CollisionMap map) throws IOException
	{
		List<SailingMooring> out = new ArrayList<>();
		try (InputStream in = TripBench.class.getResourceAsStream("/sailing/moorings.tsv"))
		{
			for (String line : new String(in.readAllBytes(), StandardCharsets.UTF_8).split("\n"))
			{
				if (line.isBlank() || line.startsWith("#")) continue;
				String[] f = line.split("\t", -1);
				int land = point(f[1]), berth = point(f[2]);
				Set<SailingVessel.Kind> vessels = EnumSet.noneOf(SailingVessel.Kind.class);
				if (!f[6].trim().isEmpty()) for (String v : f[6].split(",")) vessels.add(SailingVessel.Kind.valueOf(v.trim()));
				SailingMooring m = new SailingMooring(out.size(), f[0], land, berth, null, null, vessels,
					f[7].trim().isEmpty() ? -1 : Integer.parseInt(f[7].trim()), f[8].trim().equals("yes"));
				if (!map.isBlocked(WorldPointUtil.unpackWorldX(land), WorldPointUtil.unpackWorldY(land), 0)) out.add(m);
			}
		}
		return out;
	}

	static int point(String text)
	{
		String[] p = text.trim().split(" ");
		return WorldPointUtil.packWorldPoint(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2]));
	}
}
