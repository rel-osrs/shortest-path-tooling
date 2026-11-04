package shortestpath.pathfinder.sailing;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import shortestpath.WorldPointUtil;
import shortestpath.pathfinder.*;

/** Search-time turn cost: legs, zigzags, distance, search time and nodes, with and without the smoothing pass. */
public class TurnCost
{
	public static void main(String[] args)
	{
		CollisionMap map = new CollisionMap(SplitFlagMap.fromResources());
		PathfinderConfig config = new PathfinderConfig(map);
		Object[][] cfgs = {{"tie-break only (1)", 1, false}, {"per turn 375", 375, false}, {"per turn 750", 750, false},
			{"per turn 1500", 1500, false}, {"per turn 3000", 3000, false}, {"per 22.5deg 250", 250, true}, {"per 22.5deg 500", 500, true},
			{"per 22.5deg 1000", 1000, true}};
		System.out.printf("%-20s %-6s %6s %6s %6s %8s %9s %9s %9s%n", "search turn cost", "smooth", "legs", "zigzag", "1-move", "tiles", "nodes", "ms total", "ms max");
		for (Object[] c : cfgs)
		{
			for (boolean smooth : new boolean[]{false, true})
			{
				SailingSearch.SAILING_COST_PER_TURN = (int) c[1];
				SailingSearch.TURN_STEPS = (boolean) c[2];
				SailingPathfinder.STRAIGHTEN = smooth;
				SailingCourse.REORDER = false;
				SailingCourse.PASSES = 1;
				SailingCourse.ATTEMPTS = 1;
				Ablation.Config m = new Ablation.Config("", 0, null, null);
				long nodes = 0;
				double total = 0, max = 0;
				for (Object[] r : Bench.ROUTES)
				{
					int start = WorldPointUtil.packWorldPoint((int) r[1], (int) r[2], 0);
					int target = WorldPointUtil.packWorldPoint((int) r[3], (int) r[4], 0);
					for (double speed : Bench.SPEEDS)
					{
						SailingMoves moves = SailingMoves.forSpeed(speed);
						for (String boat : Bench.BOATS)
						{
							if (((String) r[0]).startsWith("Open sea") || ((String) r[0]).startsWith("Ruins") && (boat.equals("skiff") || boat.equals("sloop")))
							{
								continue;
							}
							double[] ms = new double[3];
							SailingPathfinder pf = null;
							for (int i = 0; i < 4; i++)
							{
								pf = new SailingPathfinder(config, start, Set.of(target), null, moves, Bench.hull(boat));
								pf.run();
								if (i > 0)
								{
									ms[i - 1] = pf.getStats().getElapsedTimeNanos() / 1e6;
								}
							}
							Arrays.sort(ms);
							total += ms[1];
							max = Math.max(max, ms[1]);
							nodes += pf.getResult().getNodesChecked();
							List<PathStep> path = pf.getResult().getPathSteps();
							int[] mv = new int[path.size() - 1];
							for (int i = 1; i < path.size(); i++)
							{
								mv[i - 1] = moves.indexOf(WorldPointUtil.unpackWorldX(path.get(i).getPackedPosition()) - WorldPointUtil.unpackWorldX(path.get(i - 1).getPackedPosition()),
									WorldPointUtil.unpackWorldY(path.get(i).getPackedPosition()) - WorldPointUtil.unpackWorldY(path.get(i - 1).getPackedPosition()));
							}
							Ablation.measure(m, moves, mv);
						}
					}
				}
				System.out.printf("%-20s %-6s %6d %6d %6d %8.0f %9d %9.0f %9.0f%n", c[0], smooth, m.legs, m.zig, m.single, m.tiles, nodes, total, max);
			}
		}
	}
}
