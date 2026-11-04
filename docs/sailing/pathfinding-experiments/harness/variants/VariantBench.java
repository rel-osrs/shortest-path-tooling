package shortestpath.pathfinder.sailing;

import java.io.FileWriter;
import java.io.IOException;
import java.util.Arrays;
import java.util.BitSet;
import java.util.List;
import java.util.Set;
import shortestpath.WorldPointUtil;
import shortestpath.pathfinder.CollisionMap;
import shortestpath.pathfinder.PathStep;
import shortestpath.pathfinder.PathfinderConfig;
import shortestpath.pathfinder.PathfinderResult;
import shortestpath.pathfinder.SplitFlagMap;

/** Times each guide variant (plus the plain search) on Bench.ROUTES, cold and warm. Usage: VariantBench out.json [warm] */
public class VariantBench
{
	static final String[] VARIANTS = System.getProperty("variants", "astar,grid2,grid4,grid8,hpa1,hpa4").split(",");

	static CollisionMap map;
	static PathfinderConfig config;
	// session caches, per radius
	static Guides.Free[] free = new Guides.Free[3];
	static java.util.HashMap<String, Guides.Hpa> hpas = new java.util.HashMap<>();

	static int radius(String boat)
	{
		return boat.equals("sloop") ? 2 : 1;
	}

	static Guides.Free free(int r)
	{
		if (free[r] == null)
		{
			free[r] = new Guides.Free(map, r);
		}
		return free[r];
	}

	static final class Run
	{
		double ms, guideMs;
		boolean reached, fallback, guided;
		int nodes, legs, guideNodes;
		double tiles;
		List<PathStep> path;
	}

	static Run run(String variant, int start, int target, SailingMoves moves, String boat)
	{
		Run out = new Run();
		long t0 = System.nanoTime();
		BoatHull hull = Bench.hull(boat);
		int w = (int) Math.ceil(hull == null ? 2 : hull.reach()) + 4;
		BitSet corridor = null;
		int sx = WorldPointUtil.unpackWorldX(start), sy = WorldPointUtil.unpackWorldY(start);
		int tx = WorldPointUtil.unpackWorldX(target), ty = WorldPointUtil.unpackWorldY(target);
		int[] stats = new int[1];
		boolean withField = variant.endsWith("f");
		String base = withField ? variant.substring(0, variant.length() - 1) : variant;
		if (base.startsWith("grid"))
		{
			int s = Integer.parseInt(base.substring(4));
			Guides.Grid g = new Guides.Grid(free(radius(boat)), s);
			int[] pts = Guides.coarse(g, sx, sy, tx, ty, (hull == null ? 2 : hull.reach() + 1) + s, stats);
			corridor = pts == null ? null : Guides.band(pts, w + 2 * s);
			out.guided = true;
		}
		else if (base.startsWith("hpa"))
		{
			int s = Integer.parseInt(base.substring(3));
			String key = radius(boat) + "/" + s;
			Guides.Hpa hpa = hpas.computeIfAbsent(key, k -> new Guides.Hpa(new Guides.Grid(free(radius(boat)), s), 32 / s));
			corridor = hpa.route(sx, sy, tx, ty, w + 2 * s, stats);
			out.guided = true;
		}
		int[] field = corridor != null && withField ? Guides.field(corridor, tx, ty, w + 8) : null;
		out.guideNodes = stats[0];
		out.guideMs = (System.nanoTime() - t0) / 1e6;
		SailingPathfinder pf = new SailingPathfinder(config, start, Set.of(target), null, moves, hull);
		if (corridor != null)
		{
			pf.restrictTo(corridor, field);
		}
		pf.run();
		out.nodes = pf.getResult().getNodesChecked();
		if (!pf.getResult().isReached() && out.guided)
		{
			out.fallback = true;
			pf = new SailingPathfinder(config, start, Set.of(target), null, moves, hull);
			pf.run();
			out.nodes += pf.getResult().getNodesChecked();
		}
		out.ms = (System.nanoTime() - t0) / 1e6;
		PathfinderResult res = pf.getResult();
		out.reached = res.isReached();
		out.path = res.getPathSteps();
		int prev = -1;
		for (int i = 1; i < out.path.size(); i++)
		{
			int dx = WorldPointUtil.unpackWorldX(out.path.get(i).getPackedPosition()) - WorldPointUtil.unpackWorldX(out.path.get(i - 1).getPackedPosition());
			int dy = WorldPointUtil.unpackWorldY(out.path.get(i).getPackedPosition()) - WorldPointUtil.unpackWorldY(out.path.get(i - 1).getPackedPosition());
			out.tiles += Math.hypot(dx, dy);
			int h = moves.headingOf(dx, dy);
			if (h != prev)
			{
				out.legs++;
			}
			prev = h;
		}
		return out;
	}

	public static void main(String[] args) throws IOException
	{
		int warm = args.length > 1 ? Integer.parseInt(args[1]) : 3;
		map = new CollisionMap(SplitFlagMap.fromResources());
		config = new PathfinderConfig(map);
		StringBuilder json = new StringBuilder("[\n");
		String only = System.getProperty("only");
		for (Object[] r : Bench.ROUTES)
		{
			if (only != null && !((String) r[0]).contains(only))
			{
				continue;
			}
			int start = WorldPointUtil.packWorldPoint((int) r[1], (int) r[2], 0);
			int target = WorldPointUtil.packWorldPoint((int) r[3], (int) r[4], 0);
			for (double speed : Bench.SPEEDS)
			{
				SailingMoves moves = SailingMoves.forSpeed(speed);
				for (String boat : Bench.BOATS)
				{
					for (String v : VARIANTS)
					{
						// cold: empty session caches
						free = new Guides.Free[3];
						hpas.clear();
						Run cold = run(v, start, target, moves, boat);
						double[] ms = new double[warm];
						Run last = cold;
						for (int i = 0; i < warm; i++)
						{
							last = run(v, start, target, moves, boat);
							ms[i] = last.ms;
						}
						Arrays.sort(ms);
						double med = ms[warm / 2];
						System.out.printf("%-34s %-5s %.1f %-6s cold %7.1f warm %7.1f guide %6.1f gnodes %6d nodes %7d reached %-5s fb %-5s legs %3d tiles %6.0f%n",
							((String) r[0]).substring(0, Math.min(34, ((String) r[0]).length())), boat, speed, v, cold.ms, med,
							last.guideMs, last.guideNodes, last.nodes, last.reached, last.fallback, last.legs, last.tiles);
						json.append(String.format("{\"route\":\"%s\",\"boat\":\"%s\",\"speed\":%s,\"variant\":\"%s\",\"cold\":%.2f,\"warm\":%.2f,\"guide\":%.2f,\"gnodes\":%d,\"nodes\":%d,\"reached\":%s,\"fallback\":%s,\"legs\":%d,\"tiles\":%.1f},\n",
							r[0], boat, speed, v, cold.ms, med, last.guideMs, last.guideNodes, last.nodes, last.reached, last.fallback, last.legs, last.tiles));
					}
				}
			}
		}
		json.setLength(json.length() - 2);
		json.append("\n]\n");
		try (FileWriter w = new FileWriter(args[0]))
		{
			w.write(json.toString());
		}
	}
}
