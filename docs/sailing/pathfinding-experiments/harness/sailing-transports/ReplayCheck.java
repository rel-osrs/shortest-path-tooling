package shortestpath.pathfinder.sailing;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.runelite.api.Perspective;
import shortestpath.pathfinder.CollisionMap;
import shortestpath.pathfinder.SplitFlagMap;

/**
 * Sails each drawn route of an MpBench JSON file the way the game moves a boat (docs/sailing/mechanics.md in the
 * tooling repo): every tick the same quarter-tile step for the heading, and a change of heading one heading a tick,
 * moving along each heading in between. The player sets each new heading on the tick the drawn route turns. Reports
 * how far the boat strays from the drawn route, and the ticks its hull, checked at its real sub-tile, overlaps a tile
 * that blocks boats. Usage: ReplayCheck file.json
 */
public class ReplayCheck
{
	public static void main(String[] args) throws Exception
	{
		String json = new String(Files.readAllBytes(Paths.get(args[0])));
		CollisionMap map = new CollisionMap(SplitFlagMap.fromResources());
		Matcher row = Pattern.compile("\\{\"route\":\"(.*?)\",\"boat\":\"(\\w+)\",\"speed\":([\\d.]+),\"reached\":true,.*?\"path\":\\[(.*?)\\]\\}").matcher(json);
		int routes = 0, strayed = 0, hit = 0, plannedHit = 0;
		double worst = 0;
		List<String> lines = new ArrayList<>();
		while (row.find())
		{
			if (row.group(1).startsWith("Reversed")) continue;
			double speed = Double.parseDouble(row.group(3));
			SailingVessel vessel = SailingVessel.of(SailingVessel.Kind.valueOf(row.group(2).toUpperCase(Locale.ROOT)), (int) Math.round(speed * 128));
			List<int[]> points = new ArrayList<>();
			Matcher p = Pattern.compile("\\[(\\d+),(\\d+)\\]").matcher(row.group(4));
			while (p.find()) points.add(new int[] {Integer.parseInt(p.group(1)), Integer.parseInt(p.group(2))});
			double[] result = replay(map, vessel, points);
			routes++;
			worst = Math.max(worst, result[0]);
			if (result[0] >= 1) strayed++;
			if (result[2] > 0) hit++;
			if (result[5] > 0) plannedHit++;
			lines.add(String.format(Locale.ROOT, "%-42s %-5s %.1f: %3d turns, up to %5.2f tiles off the line (ends %5.2f from its end), hull on blocked tiles %3d ticks (drawn route itself: %3d) of %4d",
				row.group(1), row.group(2), speed, (int) result[3], result[0], result[1], (int) result[2], (int) result[5], (int) result[4]));
		}
		lines.forEach(System.out::println);
		System.out.printf(Locale.ROOT, "%d routes: %d go a tile or more off the drawn line (worst %.2f tiles); hull on blocked tiles: %d routes sailed for real, %d following the drawn route exactly%n",
			routes, strayed, worst, hit, plannedHit);
	}

	/** {largest stray, stray at the end (tiles), ticks overlapping blocked tiles, turns, ticks}. */
	static double[] replay(CollisionMap map, SailingVessel vessel, List<int[]> points)
	{
		// The game's step per tick for each heading, in quarter tiles (the formula SailingMoves uses)
		double speed = vessel.speed() / 128.0;
		int[] qx = new int[16], qy = new int[16];
		for (int h = 0; h < 16; h++)
		{
			qx[h] = quarter(-Perspective.SINE[h * 128] * speed / 512.0);
			qy[h] = quarter(-Perspective.COSINE[h * 128] * speed / 512.0);
		}
		// The drawn route as a heading per tick: each move is one heading held for its ticks
		SailingMoves moves = vessel.moves();
		Map<Long, Integer> moveOf = new HashMap<>();
		for (int m = 0; m < moves.size(); m++) moveOf.put(((long) moves.dx(m) << 32) ^ (moves.dy(m) & 0xffffffffL), m);
		List<Integer> planned = new ArrayList<>();
		for (int i = 1; i < points.size(); i++)
		{
			int dx = points.get(i)[0] - points.get(i - 1)[0], dy = points.get(i)[1] - points.get(i - 1)[1];
			Integer m = moveOf.get(((long) dx << 32) ^ (dy & 0xffffffffL));
			if (m == null) throw new IllegalStateException("not a move: " + dx + "," + dy);
			for (int t = 0; t < moves.ticks(m); t++) planned.add(moves.heading(m));
		}
		// Both start on the first tile's centre, sub-tile (2, 2), as the model has the boat
		long px = points.get(0)[0] * 4L + 2, py = points.get(0)[1] * 4L + 2, bx = px, by = py;
		int heading = planned.get(0), turns = 0, blocked = 0, plannedBlocked = 0;
		double stray = 0;
		Map<Integer, BoatHull> hulls = new HashMap<>();
		long[] lineX = new long[planned.size() + 1], lineY = new long[planned.size() + 1];
		lineX[0] = px;
		lineY[0] = py;
		for (int t = 0; t < planned.size(); t++)
		{
			lineX[t + 1] = lineX[t] + qx[planned.get(t)];
			lineY[t + 1] = lineY[t] + qy[planned.get(t)];
			if (blocked(map, vessel, hulls, lineX[t + 1], lineY[t + 1], planned.get(t))) plannedBlocked++;
		}
		for (int t = 0; t < planned.size(); t++)
		{
			int wanted = planned.get(t);
			if (t > 0 && wanted != planned.get(t - 1)) turns++;
			px += qx[wanted];
			py += qy[wanted];
			// The boat turns one heading a tick, the shorter way, and moves along the heading it then faces
			int diff = Math.floorMod(wanted - heading, 16);
			if (diff != 0) heading = Math.floorMod(heading + (diff <= 8 ? 1 : -1), 16);
			bx += qx[heading];
			by += qy[heading];
			// How far off the drawn line the boat is: the nearest of the line's segments round this tick
			double off = Double.MAX_VALUE;
			for (int j = Math.max(0, t - 40); j < Math.min(planned.size(), t + 40); j++)
				off = Math.min(off, segment(bx, by, lineX[j], lineY[j], lineX[j + 1], lineY[j + 1]));
			stray = Math.max(stray, off / 4);
			if (blocked(map, vessel, hulls, bx, by, heading)) blocked++;
		}
		return new double[] {stray, Math.hypot(bx - px, by - py) / 4, blocked, turns, planned.size(), plannedBlocked};
	}

	// Whether the hull where the boat really is, its tile and its sub-tile as a pivot from the tile's centre, facing
	// heading, overlaps a tile that blocks boats
	static boolean blocked(CollisionMap map, SailingVessel vessel, Map<Integer, BoatHull> hulls, long x, long y, int heading)
	{
		int tileX = (int) Math.floorDiv(x, 4), tileY = (int) Math.floorDiv(y, 4);
		int sub = (int) (Math.floorMod(x, 4) * 4 + Math.floorMod(y, 4));
		BoatHull hull = hulls.computeIfAbsent(sub, s -> vessel.hull((s / 4) * 32 - 64, (s % 4) * 32 - 64));
		return !hull.canMove(map, tileX, tileY, 0, heading, 0, 0);
	}

	// Distance from point (x, y) to segment (ax, ay)-(bx, by), in quarter tiles
	static double segment(long x, long y, long ax, long ay, long bx, long by)
	{
		double dx = bx - ax, dy = by - ay, len = dx * dx + dy * dy;
		double t = len == 0 ? 0 : Math.max(0, Math.min(1, ((x - ax) * dx + (y - ay) * dy) / len));
		return Math.hypot(x - (ax + t * dx), y - (ay + t * dy));
	}

	// SailingMoves.quarterTiles
	static int quarter(double localUnits)
	{
		double local = Math.signum(localUnits) * Math.round(Math.abs(localUnits));
		return (int) (Math.signum(local) * Math.round(Math.abs(local) / 32.0));
	}
}
