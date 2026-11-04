package shortestpath.pathfinder.sailing;

import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import shortestpath.WorldPointUtil;
import shortestpath.pathfinder.CollisionMap;
import shortestpath.pathfinder.PathStep;
import shortestpath.pathfinder.PathfinderConfig;
import shortestpath.pathfinder.PathfinderResult;
import shortestpath.pathfinder.SplitFlagMap;

/**
 * Runs the real SailingPathfinder on the tooling's sailing-routes suite (plus a few open-water routes) for each boat
 * and speed, and reports time, nodes, legs, turning and length. Writes every path as JSON for drawing.
 * Usage: Bench <out.json> [warmup] [rounds]
 */
public class Bench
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
	static final String[] BOATS = {"none", "raft", "skiff", "sloop"};
	static final double[] SPEEDS = {1.5, 3.0};

	static BoatHull hull(String boat)
	{
		switch (boat)
		{
			case "raft":
				return BoatHull.fromBounds(0, 0, 128, 384, 0, 0);
			case "skiff":
				return BoatHull.fromBounds(0, 0, 256, 640, 0, 0);
			case "sloop":
				return BoatHull.fromBounds(0, -256, 384, 1280, 0, 0);
			default:
				return null;
		}
	}

	public static void main(String[] args) throws IOException
	{
		int warmup = args.length > 1 ? Integer.parseInt(args[1]) : 2;
		int rounds = args.length > 2 ? Integer.parseInt(args[2]) : 5;
		String only = System.getProperty("only");
		CollisionMap map = new CollisionMap(SplitFlagMap.fromResources());
		PathfinderConfig config = new PathfinderConfig(map);
		StringBuilder json = new StringBuilder("[\n");
		System.out.printf("%-45s %-6s %-4s %8s %8s %9s %6s %6s %9s %8s%n", "route", "boat", "spd", "medianMs", "nodes",
			"reached", "moves", "legs", "turnSteps", "tiles");
		double totalMs = 0;
		long totalNodes = 0;
		int totalLegs = 0;
		int totalTurnSteps = 0;
		for (Object[] r : ROUTES)
		{
			if (only != null && !((String) r[0]).contains(only))
			{
				continue;
			}
			int start = WorldPointUtil.packWorldPoint((int) r[1], (int) r[2], 0);
			int target = WorldPointUtil.packWorldPoint((int) r[3], (int) r[4], 0);
			for (double speed : SPEEDS)
			{
				SailingMoves moves = SailingMoves.forSpeed(speed);
				for (String boat : BOATS)
				{
					boolean unreachable = ((String) r[0]).startsWith("Open sea")
						|| ((String) r[0]).startsWith("Ruins") && (boat.equals("skiff") || boat.equals("sloop"));
					if (Boolean.getBoolean("reachableOnly") && unreachable || Boolean.getBoolean("unreachableOnly") && !unreachable)
					{
						continue;
					}
					double[] ms = new double[rounds];
					SailingPathfinder last = null;
					for (int i = 0; i < warmup + rounds; i++)
					{
						SailingPathfinder pf = new SailingPathfinder(config, start, Set.of(target), null, moves, hull(boat));
						pf.run();
						if (i >= warmup)
						{
							ms[i - warmup] = pf.getStats().getElapsedTimeNanos() / 1e6;
						}
						last = pf;
					}
					Arrays.sort(ms);
					double median = ms[ms.length / 2];
					PathfinderResult res = last.getResult();
					List<PathStep> path = res.getPathSteps();
					int legs = 0;
					int turnSteps = 0;
					int prevHeading = -1;
					double tiles = 0;
					for (int i = 1; i < path.size(); i++)
					{
						int dx = WorldPointUtil.unpackWorldX(path.get(i).getPackedPosition()) - WorldPointUtil.unpackWorldX(path.get(i - 1).getPackedPosition());
						int dy = WorldPointUtil.unpackWorldY(path.get(i).getPackedPosition()) - WorldPointUtil.unpackWorldY(path.get(i - 1).getPackedPosition());
						tiles += Math.hypot(dx, dy);
						int h = moves.headingOf(dx, dy);
						if (h != prevHeading)
						{
							legs++;
							if (prevHeading >= 0)
							{
								int d = Math.abs(h - prevHeading);
								turnSteps += Math.min(d, 16 - d);
							}
						}
						prevHeading = h;
					}
					totalMs += median;
					totalNodes += res.getNodesChecked();
					totalLegs += legs;
					totalTurnSteps += turnSteps;
					System.out.printf("%-45s %-6s %-4.1f %8.2f %8d %9s %6d %6d %9d %8.1f%n", r[0], boat, speed, median,
						res.getNodesChecked(), res.isReached(), path.size() - 1, legs, turnSteps, tiles);
					json.append(String.format("{\"route\":\"%s\",\"boat\":\"%s\",\"speed\":%s,\"reached\":%s,\"ms\":%.2f,\"nodes\":%d,\"legs\":%d,\"turnSteps\":%d,\"tiles\":%.1f,\"path\":[",
						r[0], boat, speed, res.isReached(), median, res.getNodesChecked(), legs, turnSteps, tiles));
					for (int i = 0; i < path.size(); i++)
					{
						int p = path.get(i).getPackedPosition();
						json.append(i == 0 ? "" : ",").append('[').append(WorldPointUtil.unpackWorldX(p)).append(',')
							.append(WorldPointUtil.unpackWorldY(p)).append(']');
					}
					json.append("]},\n");
				}
			}
		}
		System.out.printf("%nTOTAL medianMs=%.1f nodes=%d legs=%d turnSteps=%d%n", totalMs, totalNodes, totalLegs, totalTurnSteps);
		json.setLength(json.length() - 2);
		json.append("\n]\n");
		try (FileWriter w = new FileWriter(args[0]))
		{
			w.write(json.toString());
		}
	}
}
