package shortestpath.pathfinder.sailing;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import shortestpath.WorldPointUtil;
import shortestpath.pathfinder.BankVisitState;
import shortestpath.pathfinder.CollisionMap;
import shortestpath.pathfinder.NodeGraph;
import shortestpath.pathfinder.PathStep;
import shortestpath.pathfinder.PathfinderConfig;
import shortestpath.pathfinder.SplitFlagMap;

/**
 * The plugin's SailingMovesTest / BoatHullTest scenarios that run SailingPathfinder or SailingSearch, ported to run
 * without JUnit, Mockito or the RuneLite client, against the harness' stand-in PathfinderConfig. Plus checks of the
 * straightening pass. Prints PASS/FAIL per test.
 */
public class PortedTests
{
	static final int[] RAFT = {0, 0, 128, 384};
	static final int[] SLOOP = {0, -256, 384, 1280};
	static final int SOUTH = 0, WEST = 4, NORTH = 8, EAST = 12;
	static final int UNKAH_HARBOUR = WorldPointUtil.packWorldPoint(3143, 2847, 0);
	static final int TOP_OF_ELID_DELTA = WorldPointUtil.packWorldPoint(3273, 2738, 0);
	static final int OPEN_SEA_START = WorldPointUtil.packWorldPoint(2948, 3074, 0);

	static CollisionMap map;
	static PathfinderConfig config;
	static int failures = 0;
	static List<String> failed = new ArrayList<>();

	public static void main(String[] args)
	{
		map = new CollisionMap(SplitFlagMap.fromResources());
		config = new PathfinderConfig(map);
		config.cutoffMillis = 3000;
		run("testOpenSeaTakesTheDirectHeading", PortedTests::testOpenSeaTakesTheDirectHeading);
		run("testRouteAroundLandOnlyUsesBoatHeadings", PortedTests::testRouteAroundLandOnlyUsesBoatHeadings);
		run("testRouteGoesAroundObstacles", PortedTests::testRouteGoesAroundObstacles);
		run("testArrivesNextToATargetTheBoatCantStopOn", PortedTests::testArrivesNextToATargetTheBoatCantStopOn);
		run("testLinesDontCrossBlockedTiles", PortedTests::testLinesDontCrossBlockedTiles);
		run("testSloopRouteKeepsItsWholeHullClear", PortedTests::testSloopRouteKeepsItsWholeHullClear);
		run("testSloopEndsWithItsHullOverAnOpenSeaTarget", PortedTests::testSloopEndsWithItsHullOverAnOpenSeaTarget);
		run("testRaftGetsPastTheElidDeltaIslands", PortedTests::testRaftGetsPastTheElidDeltaIslands);
		run("testSloopCantGetPastTheElidDeltaIslands", PortedTests::testSloopCantGetPastTheElidDeltaIslands);
		run("testBoatSailsOutOfTilesItsHullSitsOn", PortedTests::testBoatSailsOutOfTilesItsHullSitsOn);
		run("testACostlierMoveStillQueuesWhenItWouldArrive", PortedTests::testACostlierMoveStillQueuesWhenItWouldArrive);
		run("testTheStartNodeFacesTheWayTheBoatDoes", PortedTests::testTheStartNodeFacesTheWayTheBoatDoes);
		run("testAStartTargetCountsOnlyOnTheBoatsHeading", PortedTests::testAStartTargetCountsOnlyOnTheBoatsHeading);
		run("testASailingSearchDoesNotArriveOnTheSpotBehindTheStern", PortedTests::testASailingSearchDoesNotArriveOnTheSpotBehindTheStern);
		run("testRaftSailsOutOfTheLumLagoon", PortedTests::testRaftSailsOutOfTheLumLagoon);
		run("allBenchRoutesKeepHullClearAndArrive", PortedTests::allBenchRoutesKeepHullClearAndArrive);
		run("testALandTargetIsProvenUnreachable", () -> {
			config.cutoffMillis = 18000;
			SailingPathfinder pf = new SailingPathfinder(config, OPEN_SEA_START, Set.of(WorldPointUtil.packWorldPoint(3222, 3218, 0)), null, SailingMoves.ESTIMATE);
			pf.run();
			check(!pf.getResult().isReached() && pf.getResult().getNodesChecked() < 1_000_000, "nodes " + pf.getResult().getNodesChecked());
			pf = new SailingPathfinder(config, UNKAH_HARBOUR, Set.of(TOP_OF_ELID_DELTA), null, SailingMoves.forSpeed(1.5), hull(SLOOP));
			pf.run();
			check(!pf.getResult().isReached() && pf.getResult().getNodesChecked() < 1_000_000, "elid nodes " + pf.getResult().getNodesChecked());
			config.cutoffMillis = 3000;
		});
		System.out.println(failures == 0 ? "ALL PASSED" : failures + " FAILED: " + failed);
	}

	interface T
	{
		void run() throws Exception;
	}

	static void run(String name, T t)
	{
		try
		{
			t.run();
			System.out.println("PASS " + name);
		}
		catch (Throwable e)
		{
			failures++;
			failed.add(name);
			System.out.println("FAIL " + name + ": " + e);
		}
	}

	static void check(boolean ok, String message)
	{
		if (!ok)
		{
			throw new AssertionError(message);
		}
	}

	static void testOpenSeaTakesTheDirectHeading()
	{
		List<PathStep> path = findPath(OPEN_SEA_START, WorldPointUtil.packWorldPoint(2963, 3109, 0), SailingMoves.ESTIMATE, null);
		check(path.size() == 6, "size " + path.size());
		for (int i = 1; i < path.size(); i++)
		{
			check("NNE".equals(SailingMoves.ESTIMATE.name(SailingMoves.ESTIMATE.indexOf(dx(path, i), dy(path, i)))), "move " + i);
		}
	}

	static void testRouteAroundLandOnlyUsesBoatHeadings()
	{
		List<PathStep> path = findPath(WorldPointUtil.packWorldPoint(3048, 3184, 0), WorldPointUtil.packWorldPoint(3069, 2983, 0),
			SailingMoves.ESTIMATE, null);
		for (int i = 1; i < path.size(); i++)
		{
			check(SailingMoves.ESTIMATE.headingOf(dx(path, i), dy(path, i)) != -1, "heading " + i);
			check(blockedOnLine(path, i) == null, "blocked on line " + i + " " + blockedOnLine(path, i));
		}
	}

	static void testRouteGoesAroundObstacles()
	{
		int start = WorldPointUtil.packWorldPoint(2705, 3044, 0);
		int target = WorldPointUtil.packWorldPoint(2705, 3057, 0);
		SailingMoves moves = SailingMoves.forSpeed(1.5);
		List<PathStep> path = findPath(start, target, moves, null);
		check(path.stream().anyMatch(step -> WorldPointUtil.unpackWorldX(step.getPackedPosition()) != 2705), "leaves line");
		for (int i = 1; i < path.size(); i++)
		{
			check(moves.headingOf(dx(path, i), dy(path, i)) != -1, "heading " + i);
			check(blockedOnLine(path, i) == null, "blocked " + i);
		}
	}

	static void testArrivesNextToATargetTheBoatCantStopOn()
	{
		int target = WorldPointUtil.packWorldPoint(2963, 3090, 0);
		List<PathStep> path = findPath(OPEN_SEA_START, target, SailingMoves.ESTIMATE, null);
		check(WorldPointUtil.distanceBetween(target, path.get(path.size() - 1).getPackedPosition()) == 1, "ends next to target");
		for (int i = 1; i < path.size(); i++)
		{
			check(SailingMoves.ESTIMATE.headingOf(dx(path, i), dy(path, i)) != -1, "heading " + i);
		}
	}

	static void testLinesDontCrossBlockedTiles()
	{
		check(map.isBlocked(2705, 3050, 0), "wreck blocked");
		check(SailingSearch.canSailLine(map, 2705, 3044, 0, 0, 5), "stops short");
		check(!SailingSearch.canSailLine(map, 2705, 3044, 0, 0, 13), "runs into");
		check(!SailingSearch.canSailLine(map, 2702, 3048, 0, 3, 3), "clips corner");
		check(SailingSearch.canSailLine(map, 2705, 3050, 0, 0, -3), "leaves wreck");
		check(!SailingSearch.canSailLine(map, 2705, 3050, 0, 0, 3), "stays in wreck");
	}

	static void testSloopRouteKeepsItsWholeHullClear()
	{
		SailingMoves moves = SailingMoves.forSpeed(3.0);
		int start = WorldPointUtil.packWorldPoint(2948, 3074, 0);
		int target = WorldPointUtil.packWorldPoint(3074, 2983, 0);
		List<PathStep> pointPath = findPath(start, target, moves, null);
		List<PathStep> sloopPath = findPath(start, target, moves, hull(SLOOP));
		check(hullHit(pointPath, moves, 1.5, 3, 7) != null, "point path should hit with a sloop");
		check(hullHit(sloopPath, moves, 1.5, 3, 7) == null, "sloop path hits: " + hullHit(sloopPath, moves, 1.5, 3, 7));
	}

	static void testSloopEndsWithItsHullOverAnOpenSeaTarget()
	{
		SailingMoves moves = SailingMoves.forSpeed(1.5);
		int target = WorldPointUtil.packWorldPoint(2963, 3109, 0);
		List<PathStep> path = findPath(OPEN_SEA_START, target, moves, hull(SLOOP));
		check(endsCovering(path, moves, hull(SLOOP), target), "ends covering");
	}

	static void testRaftGetsPastTheElidDeltaIslands()
	{
		SailingMoves moves = SailingMoves.forSpeed(1.5);
		List<PathStep> path = findPath(UNKAH_HARBOUR, TOP_OF_ELID_DELTA, moves, hull(RAFT));
		check(endsCovering(path, moves, hull(RAFT), TOP_OF_ELID_DELTA), "ends covering");
		check(hullHit(path, moves, 0.5, 1.5, 1.5) == null, "hull hit " + hullHit(path, moves, 0.5, 1.5, 1.5));
	}

	static void testSloopCantGetPastTheElidDeltaIslands()
	{
		SailingPathfinder pf = new SailingPathfinder(config, UNKAH_HARBOUR, Set.of(TOP_OF_ELID_DELTA), null,
			SailingMoves.forSpeed(1.5), hull(SLOOP));
		pf.run();
		check(!pf.getResult().isReached(), "should not reach");
	}

	static void testBoatSailsOutOfTilesItsHullSitsOn()
	{
		BoatHull raft = hull(RAFT);
		check(raft.canMove(map, 2705, 3050, 0, NORTH, 0, 3, true), "north");
		check(raft.canMove(map, 2705, 3050, 0, SOUTH, 0, -3, true), "south");
		check(!raft.canMove(map, 2705, 3050, 0, NORTH, 0, 3), "only first");
		check(!raft.canMove(map, 2705, 3050, 0, WEST, 0, 3, true), "west");
		findPath(WorldPointUtil.packWorldPoint(2705, 3050, 0), WorldPointUtil.packWorldPoint(2705, 3042, 0),
			SailingMoves.forSpeed(1.5), raft);
	}

	static void testACostlierMoveStillQueuesWhenItWouldArrive()
	{
		SailingMoves moves = SailingMoves.forSpeed(1.5);
		int target = WorldPointUtil.packWorldPoint(2706, 3049, 0);
		SailingSearch search = new SailingSearch(moves, hull(RAFT), new int[]{target}, new int[]{target});
		int tile = WorldPointUtil.packWorldPoint(2705, 3049, 0);
		int eastMove = moves.indexOf(3, 0);
		int northMove = moves.indexOf(0, 3);
		check(search.queueArrival(tile, eastMove, 2705, 3049, 0, BankVisitState.CARRIED), "east");
		check(!search.queueArrival(tile, eastMove, 2705, 3049, 0, BankVisitState.CARRIED), "once");
		check(!search.queueArrival(tile, northMove, 2705, 3049, 0, BankVisitState.CARRIED), "north");
		check(!new SailingSearch(moves, null, new int[]{target}, new int[]{target}).queueArrival(tile, eastMove, 2705, 3049, 0,
			BankVisitState.CARRIED), "no hull");
	}

	static void testTheStartNodeFacesTheWayTheBoatDoes()
	{
		SailingMoves moves = SailingMoves.ESTIMATE;
		NodeGraph graph = new NodeGraph(4);
		int start = graph.createStart(WorldPointUtil.packWorldPoint(2948, 3074, 0));
		int move = moves.indexOf(2, 0);
		int node = graph.createWeightedTile(WorldPointUtil.packWorldPoint(2950, 3074, 0), start, 2000, 0, BankVisitState.CARRIED, move);
		SailingSearch facingSouth = new SailingSearch(moves, null, new int[0], new int[0], SOUTH);
		check(facingSouth.arrivalHeading(graph, start) == SOUTH, "south");
		check(facingSouth.arrivalHeading(graph, node) == EAST, "east");
		check(new SailingSearch(moves, null, new int[0], new int[0]).arrivalHeading(graph, start) == WorldPointUtil.UNDEFINED, "unknown");
	}

	static void testAStartTargetCountsOnlyOnTheBoatsHeading()
	{
		int here = WorldPointUtil.packWorldPoint(2948, 3074, 0);
		int[] target = {WorldPointUtil.packWorldPoint(2948, 3079, 0)};
		SailingSearch search = new SailingSearch(SailingMoves.ESTIMATE, hull(SLOOP), target, target);
		check(search.arrivedTarget(here, SOUTH) == WorldPointUtil.UNDEFINED, "south");
		check(search.arrivedTarget(here, NORTH) == target[0], "north");
		check(search.arrivedTarget(here, WorldPointUtil.UNDEFINED) == target[0], "unknown");
	}

	static void testASailingSearchDoesNotArriveOnTheSpotBehindTheStern()
	{
		int start = WorldPointUtil.packWorldPoint(2948, 3074, 0);
		int target = WorldPointUtil.packWorldPoint(2948, 3079, 0);
		SailingPathfinder astern = new SailingPathfinder(config, start, Set.of(target), null, SailingMoves.forSpeed(1.5), hull(SLOOP), SOUTH);
		astern.run();
		check(!(astern.getResult().isReached() && astern.getPath().size() <= 1), "arrived on spot");
		check(astern.getResult().isReached(), "reached");
		check(astern.getPath().size() > 1, "sailed");
		SailingPathfinder facing = new SailingPathfinder(config, start, Set.of(target), null, SailingMoves.forSpeed(1.5), hull(SLOOP), NORTH);
		facing.run();
		check(facing.getResult().isReached() && facing.getPath().size() == 1, "on the spot");
		SailingPathfinder none = new SailingPathfinder(config, start, Set.of(target), null, SailingMoves.forSpeed(1.5), hull(SLOOP));
		none.run();
		check(none.getResult().isReached() && none.getPath().size() == 1, "unknown heading on spot");
	}

	static void testRaftSailsOutOfTheLumLagoon()
	{
		SailingMoves moves = SailingMoves.forSpeed(1.5);
		int west = WorldPointUtil.packWorldPoint(3196, 3125, 0);
		List<PathStep> path = findPath(WorldPointUtil.packWorldPoint(3229, 3124, 0), west, moves, hull(RAFT));
		check(endsCovering(path, moves, hull(RAFT), west), "ends covering");
		check(hullHit(path, moves, 0.5, 1.5, 1.5) == null, "hull hit");
	}

	// Every reachable bench route, every boat and speed: each move is a boat heading, no move crosses a blocked tile (no
	// hull) or runs the hull over one (independent check), and a hull route still ends covering its target
	static void allBenchRoutesKeepHullClearAndArrive()
	{
		double[][] dims = {{0.5, 1.5, 1.5}, {1, 2.5, 2.5}, {1.5, 3, 7}};
		String[] boats = {"raft", "skiff", "sloop"};
		for (Object[] r : Bench.ROUTES)
		{
			int start = WorldPointUtil.packWorldPoint((int) r[1], (int) r[2], 0);
			int target = WorldPointUtil.packWorldPoint((int) r[3], (int) r[4], 0);
			for (double speed : new double[]{1.5, 3.0})
			{
				SailingMoves moves = SailingMoves.forSpeed(speed);
				for (int b = -1; b < 3; b++)
				{
					BoatHull hull = b < 0 ? null : Bench.hull(boats[b]);
					SailingPathfinder pf = new SailingPathfinder(config, start, Set.of(target), null, moves, hull);
					pf.run();
					if (!pf.getResult().isReached())
					{
						continue;
					}
					List<PathStep> path = pf.getPath();
					String where = r[0] + " " + (b < 0 ? "none" : boats[b]) + " " + speed;
					for (int i = 1; i < path.size(); i++)
					{
						check(moves.headingOf(dx(path, i), dy(path, i)) != -1, where + " heading " + i);
						if (b < 0)
						{
							check(blockedOnLine(path, i) == null, where + " blocked on line " + i);
						}
					}
					if (b >= 0)
					{
						String hit = hullHit(path, moves, dims[b][0], dims[b][1], dims[b][2], Bench.hull(boats[b]));
						check(hit == null, where + " " + hit);
						check(path.size() < 2 || endsCovering(path, moves, Bench.hull(boats[b]), target), where + " ends covering");
					}
				}
			}
		}
	}

	static BoatHull hull(int[] bounds)
	{
		return BoatHull.fromBounds(bounds[0], bounds[1], bounds[2], bounds[3], 0, 0);
	}

	static List<PathStep> findPath(int start, int target, SailingMoves moves, BoatHull hull)
	{
		SailingPathfinder pf = new SailingPathfinder(config, start, Set.of(target), null, moves, hull);
		pf.run();
		check(pf.getResult().isReached(), "Target should be reachable");
		return pf.getPath();
	}

	static boolean endsCovering(List<PathStep> path, SailingMoves moves, BoatHull hull, int target)
	{
		int from = path.get(path.size() - 2).getPackedPosition();
		int end = path.get(path.size() - 1).getPackedPosition();
		int heading = moves.headingOf(WorldPointUtil.unpackWorldX(end) - WorldPointUtil.unpackWorldX(from),
			WorldPointUtil.unpackWorldY(end) - WorldPointUtil.unpackWorldY(from));
		return hull.covers(heading, WorldPointUtil.unpackWorldX(target) - WorldPointUtil.unpackWorldX(end),
			WorldPointUtil.unpackWorldY(target) - WorldPointUtil.unpackWorldY(end));
	}

	static String blockedOnLine(List<PathStep> path, int i)
	{
		int from = path.get(i - 1).getPackedPosition();
		int x = WorldPointUtil.unpackWorldX(from);
		int y = WorldPointUtil.unpackWorldY(from);
		int samples = (int) Math.ceil(Math.hypot(dx(path, i), dy(path, i)) * 20);
		for (int s = 1; s <= samples; s++)
		{
			int tileX = (int) Math.floor(x + dx(path, i) * (double) s / samples + 0.5 + 1e-6);
			int tileY = (int) Math.floor(y + dy(path, i) * (double) s / samples + 0.5 + 1e-7);
			if ((tileX != x || tileY != y) && map.isBlocked(tileX, tileY, 0))
			{
				return "(" + tileX + ", " + tileY + ")";
			}
		}
		return null;
	}

	static String hullHit(List<PathStep> path, SailingMoves moves, double halfWidth, double stern, double bow)
	{
		return hullHit(path, moves, halfWidth, stern, bow, null);
	}

	// berthed: the boat's hull, to let the first move off the tiles it already covers where the route starts
	static String hullHit(List<PathStep> path, SailingMoves moves, double halfWidth, double stern, double bow, BoatHull berthed)
	{
		for (int i = 1; i < path.size(); i++)
		{
			int from = path.get(i - 1).getPackedPosition();
			int to = path.get(i).getPackedPosition();
			int x = WorldPointUtil.unpackWorldX(from);
			int y = WorldPointUtil.unpackWorldY(from);
			int dx = WorldPointUtil.unpackWorldX(to) - x;
			int dy = WorldPointUtil.unpackWorldY(to) - y;
			double angle = moves.headingOf(dx, dy) * Math.PI / 8;
			double forwardX = -Math.sin(angle);
			double forwardY = -Math.cos(angle);
			double halfLength = (stern + bow) / 2;
			int samples = (int) Math.ceil(Math.hypot(dx, dy) * 4);
			for (int s = 0; s <= samples; s++)
			{
				double centreX = x + dx * (double) s / samples + forwardX * (bow - stern) / 2;
				double centreY = y + dy * (double) s / samples + forwardY * (bow - stern) / 2;
				for (int tileX = (int) centreX - 8; tileX <= (int) centreX + 8; tileX++)
				{
					for (int tileY = (int) centreY - 8; tileY <= (int) centreY + 8; tileY++)
					{
						double ex = centreX - tileX;
						double ey = centreY - tileY;
						boolean overlaps = Math.abs(ex) < 0.5 + halfLength * Math.abs(forwardX) + halfWidth * Math.abs(forwardY) - 1e-9
							&& Math.abs(ey) < 0.5 + halfLength * Math.abs(forwardY) + halfWidth * Math.abs(forwardX) - 1e-9
							&& Math.abs(ex * forwardX + ey * forwardY) < halfLength + 0.5 * (Math.abs(forwardX) + Math.abs(forwardY)) - 1e-9
							&& Math.abs(ey * forwardX - ex * forwardY) < halfWidth + 0.5 * (Math.abs(forwardX) + Math.abs(forwardY)) - 1e-9;
						if (overlaps && map.isBlocked(tileX, tileY, 0)
							&& !(i == 1 && berthed != null && berthed.covers(moves.headingOf(dx, dy), tileX - x, tileY - y)))
						{
							return "Move " + i + " from (" + x + ", " + y + ") runs the hull over blocked tile (" + tileX + ", " + tileY + ")";
						}
					}
				}
			}
		}
		return null;
	}

	static int dx(List<PathStep> path, int i)
	{
		return WorldPointUtil.unpackWorldX(path.get(i).getPackedPosition()) - WorldPointUtil.unpackWorldX(path.get(i - 1).getPackedPosition());
	}

	static int dy(List<PathStep> path, int i)
	{
		return WorldPointUtil.unpackWorldY(path.get(i).getPackedPosition()) - WorldPointUtil.unpackWorldY(path.get(i - 1).getPackedPosition());
	}
}
